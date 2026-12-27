package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestion;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestionBatch;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/**
 * 习题集原题提取协作者：负责答案对照区识别与配对、连续片段窗口选取、配图抽取/视觉裁剪兜底及并发原题提取。
 */
final class QuestionExtractHelper {

    private static final int EXTRACT_SEGMENT_CAP = 120;
    private static final int EXTRACT_FORWARD_ANSWER_SCAN_LIMIT = 40;
    private static final int EXTRACT_ANSWER_MAX_SEGMENTS = 6;
    private static final int MAP_REDUCE_MIN_QUESTIONS = 20;
    private static final int MAP_REDUCE_MIN_SEGMENTS = 6;
    private static final Pattern DENSE_ANSWER_PATTERN =
            Pattern.compile("(?:^|\\s)\\d{1,3}[.、．]\\s*[A-D√×对错]{1,4}(?=\\s|$)");
    private static final Pattern NEW_EXAM_PAPER_PATTERN =
            Pattern.compile("20\\d{2}\\s*年.*(?:真题|试题|试卷)");

    private final AiConfigService aiConfigService;
    private final AiChatService aiChatService;
    private final Executor questionBatchExecutor;
    private final QuestionImageService questionImageService;

    QuestionExtractHelper(
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            Executor questionBatchExecutor,
            QuestionImageService questionImageService
    ) {
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.questionBatchExecutor = questionBatchExecutor != null ? questionBatchExecutor : Runnable::run;
        this.questionImageService = questionImageService;
    }

    /**
     * 汇总参考答案对照区：支持「单独答案资料」、「所选范围紧随其后的答案页（合订本）」以及「主资料文末集中答案区」。
     */
    List<MaterialSegment> resolveAnswerKeySegments(
            Long userId,
            List<MaterialSegment> allMaterialSegments,
            List<MaterialSegment> scopedPool,
            Long answerMaterialId,
            BiFunction<Long, Long, List<MaterialSegment>> externalSegmentLoader,
            Function<List<MaterialSegment>, List<MaterialSegment>> segmentSorter
    ) {
        List<MaterialSegment> collected = new ArrayList<>();
        int charBudget = 6000;
        int usedChars = 0;

        if (answerMaterialId != null) {
            List<MaterialSegment> externalSegments = externalSegmentLoader.apply(userId, answerMaterialId);
            if (externalSegments == null || externalSegments.isEmpty()) {
                throw new BusinessException("所选参考答案资料尚未解析或无文本内容");
            }
            for (MaterialSegment seg : segmentSorter.apply(externalSegments)) {
                if (seg == null || !StringUtils.hasText(seg.getContentText())) continue;
                int len = seg.getContentText().length();
                if (!collected.isEmpty() && usedChars + len > charBudget) break;
                collected.add(seg);
                usedChars += len;
            }
            return List.copyOf(collected);
        }

        List<MaterialSegment> orderedAll = segmentSorter.apply(allMaterialSegments);
        Set<Long> scopedIds = new HashSet<>();
        for (MaterialSegment s : scopedPool) {
            if (s != null && s.getId() != null) scopedIds.add(s.getId());
        }

        // 合订本/多年真题卷通常每套题后紧跟答案页：优先从所选范围末尾向后扫描。
        List<MaterialSegment> forwardMatches = collectForwardAnswerSegments(orderedAll, scopedIds, charBudget);
        if (!forwardMatches.isEmpty()) {
            return List.copyOf(forwardMatches);
        }

        List<MaterialSegment> tailCandidates = new ArrayList<>();
        int scanFloor = Math.max(0, orderedAll.size() - 25);
        for (int i = orderedAll.size() - 1; i >= scanFloor && tailCandidates.size() < 4; i--) {
            MaterialSegment seg = orderedAll.get(i);
            if (seg == null || !StringUtils.hasText(seg.getContentText())) continue;
            if (looksLikeAnswerKeySegment(seg)) {
                tailCandidates.add(seg);
            }
        }
        if (!tailCandidates.isEmpty()) {
            for (MaterialSegment seg : segmentSorter.apply(tailCandidates)) {
                if (seg.getId() != null && scopedIds.contains(seg.getId()) && scopedPool.size() <= 8) {
                    continue;
                }
                int len = seg.getContentText().length();
                if (!collected.isEmpty() && usedChars + len > charBudget) break;
                collected.add(seg);
                usedChars += len;
            }
        }
        return List.copyOf(collected);
    }

    private List<MaterialSegment> collectForwardAnswerSegments(
            List<MaterialSegment> orderedAll,
            Set<Long> scopedIds,
            int charBudget
    ) {
        if (orderedAll.isEmpty() || scopedIds.isEmpty()) {
            return List.of();
        }
        int lastScopedIndex = -1;
        for (int i = 0; i < orderedAll.size(); i++) {
            MaterialSegment seg = orderedAll.get(i);
            if (seg != null && seg.getId() != null && scopedIds.contains(seg.getId())) {
                lastScopedIndex = i;
            }
        }
        if (lastScopedIndex < 0 || lastScopedIndex >= orderedAll.size() - 1) {
            return List.of();
        }
        int scanCeiling = Math.min(orderedAll.size(), lastScopedIndex + 1 + EXTRACT_FORWARD_ANSWER_SCAN_LIMIT);
        List<MaterialSegment> collected = new ArrayList<>();
        int usedChars = 0;
        boolean started = false;
        for (int i = lastScopedIndex + 1; i < scanCeiling && collected.size() < EXTRACT_ANSWER_MAX_SEGMENTS; i++) {
            MaterialSegment seg = orderedAll.get(i);
            if (seg == null || !StringUtils.hasText(seg.getContentText())) continue;
            if (!started) {
                if (looksLikeNewExamPaperHeader(seg)) {
                    break;
                }
                if (looksLikeAnswerKeySegment(seg)) {
                    started = true;
                } else {
                    continue;
                }
            } else if (looksLikeNewExamPaperHeader(seg)) {
                break;
            }
            int len = seg.getContentText().length();
            if (!collected.isEmpty() && usedChars + len > charBudget) break;
            collected.add(seg);
            usedChars += len;
        }
        return collected;
    }

    private boolean looksLikeNewExamPaperHeader(MaterialSegment seg) {
        String title = seg.getSectionTitle() == null ? "" : seg.getSectionTitle();
        String text = seg.getContentText() == null ? "" : seg.getContentText();
        String head = title + "\n" + text.substring(0, Math.min(120, text.length()));
        if (head.contains("答案") || head.contains("解析") || head.contains("解答")) {
            return false;
        }
        return NEW_EXAM_PAPER_PATTERN.matcher(head).find();
    }

    private boolean looksLikeAnswerKeySegment(MaterialSegment seg) {
        String title = seg.getSectionTitle() == null ? "" : seg.getSectionTitle().toLowerCase(Locale.ROOT);
        String text = seg.getContentText() == null ? "" : seg.getContentText();
        if (title.contains("参考答案") || title.contains("答案与解析") || title.contains("习题解答")
                || title.contains("answer key") || title.contains("solutions")
                || title.endsWith("答案") || title.contains("答案解析")) {
            return true;
        }
        if (text.contains("参考答案") || text.contains("【答案】") || text.contains("答案与解析")
                || text.contains("Answer Key")) {
            return true;
        }
        Matcher matcher = DENSE_ANSWER_PATTERN.matcher(text);
        int hits = 0;
        while (matcher.find()) {
            hits++;
            if (hits >= 4) return true;
        }
        return false;
    }

    /** 原题提取模式：按原文顺序保留完整连续片段，以字符预算为主避免短题分段过早截断后续页。 */
    List<MaterialSegment> resolveExtractContextSegments(
            List<MaterialSegment> scopedPool,
            int targetCount,
            Function<List<MaterialSegment>, List<MaterialSegment>> segmentSorter
    ) {
        if (scopedPool == null || scopedPool.isEmpty()) {
            return List.of();
        }
        int segmentCap = Math.max(EXTRACT_SEGMENT_CAP, targetCount * 3);
        int charBudget = targetCount >= MAP_REDUCE_MIN_QUESTIONS ? 32000 : 16000;
        List<MaterialSegment> ordered = segmentSorter.apply(scopedPool);
        List<MaterialSegment> selected = new ArrayList<>();
        int totalChars = 0;
        for (MaterialSegment segment : ordered) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            int len = segment.getContentText().length();
            if (!selected.isEmpty() && (selected.size() >= segmentCap || totalChars + len > charBudget)) {
                break;
            }
            selected.add(segment);
            totalChars += len;
        }
        return selected.isEmpty() ? List.of(ordered.get(0)) : segmentSorter.apply(selected);
    }

    /** 原题提取模式的 AI/Mock 调用，支持大题量分块并发提取与配图兜底。 */
    GeneratedQuestionBatch callExtractAiOrMock(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<MaterialSegment> answerKeySegments,
            QuestionPlan questionPlan,
            int difficultyLevel,
            String modelName,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles,
            ExtractCallbacks callbacks
    ) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return new GeneratedQuestionBatch(
                    QuestionMockGenerator.buildMockQuestions(material, segments, questionPlan, difficultyLevel),
                    GenerationModes.MOCK);
        }

        int targetCount = questionPlan.totalCount();
        Map<Integer, List<QuestionImageService.QuestionImageAsset>> pageImages = extractEmbeddedImagesForSegments(
                userId, material, segments);
        String systemPrompt = buildExtractSystemPrompt();
        List<ExtractedQuestionEntry> rawExtracted;
        if (targetCount >= 12 && segments.size() >= MAP_REDUCE_MIN_SEGMENTS) {
            int batchCount = Math.min(4, Math.max(2, (int) Math.ceil(targetCount / 10.0D)));
            batchCount = Math.min(batchCount, Math.max(2, segments.size() / 2));
            List<List<MaterialSegment>> segmentBatches = callbacks.partitionSegments(segments, batchCount);
            int[] quotas = callbacks.distributeCount(targetCount, segmentBatches.size(), 0);
            String inheritedScene = AiUsageContext.currentSceneOrDefault(AiUsageContext.SCENE_QUIZ_GENERATE);
            Long inheritedUserId = UserContext.getCurrentUserId() != null ? UserContext.getCurrentUserId() : userId;

            List<CompletableFuture<List<ExtractedQuestionEntry>>> futures = new ArrayList<>(segmentBatches.size());
            for (int i = 0; i < segmentBatches.size(); i++) {
                List<MaterialSegment> subSegments = segmentBatches.get(i);
                int subQuota = Math.max(1, quotas[i]);
                futures.add(CompletableFuture.supplyAsync(() -> {
                    Long previousUser = UserContext.getCurrentUserId();
                    UserContext.setCurrentUserId(inheritedUserId);
                    try {
                        return AiUsageContext.callWithScene(inheritedScene, () -> {
                            String userPrompt = buildExtractUserPrompt(
                                    material, subSegments, answerKeySegments, subQuota,
                                    startPage, endPage, chapterTitles, pageImages);
                            String content = aiChatService.chat(systemPrompt, userPrompt, modelName, 0.2);
                            return callbacks.parseExtractedQuestions(content, subQuota, false);
                        });
                    } finally {
                        if (previousUser == null) UserContext.clear();
                        else UserContext.setCurrentUserId(previousUser);
                    }
                }, questionBatchExecutor));
            }
            rawExtracted = new ArrayList<>();
            Set<String> seenStems = new HashSet<>();
            try {
                CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                for (CompletableFuture<List<ExtractedQuestionEntry>> future : futures) {
                    for (ExtractedQuestionEntry entry : future.join()) {
                        String stemKey = callbacks.normalizeSignalText(entry.question().stemText());
                        if (StringUtils.hasText(stemKey) && seenStems.add(stemKey)) {
                            rawExtracted.add(entry);
                            if (rawExtracted.size() >= targetCount) break;
                        }
                    }
                    if (rawExtracted.size() >= targetCount) break;
                }
            } catch (CompletionException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof BusinessException businessException) throw businessException;
                if (cause instanceof RuntimeException runtimeException) throw runtimeException;
                throw new BusinessException(500, "并发提取习题失败，请重试");
            }
            if (rawExtracted.isEmpty()) {
                throw new BusinessException("未能从所选范围提取出有效习题，请确认所选页码包含题目正文后重试");
            }
        } else {
            String userPrompt = buildExtractUserPrompt(
                    material, segments, answerKeySegments, targetCount, startPage, endPage, chapterTitles, pageImages);
            String content = aiChatService.chat(systemPrompt, userPrompt, modelName, 0.2);
            rawExtracted = callbacks.parseExtractedQuestions(content, targetCount, true);
        }

        List<GeneratedQuestion> finalQuestions = attachFallbackDiagramsIfNeeded(
                userId, material, segments, rawExtracted, modelName, callbacks);
        return new GeneratedQuestionBatch(finalQuestions, GenerationModes.LIVE);
    }

    String buildExtractSystemPrompt() {
        return """
                你是一个精准的中文习题结构化提取助手。
                你会收到一份 PDF 习题集/试卷的文本摘录（可能附带已抽取的 [可用配图] Markdown 链接），请从中忠实提取原题并转换为标准 JSON，不要输出 Markdown 代码块，不要输出任何额外解释。
                提取原则：
                1. 忠实保留原题的题干、选项、公式（可用 LaTeX 如 $x^2$ 表示）与数值，不要擅自编造资料中不存在的题目；stemText 不要保留开头的原题题号（如“23. ”）。
                2. 题型自动映射：单选题 -> SINGLE，多选题/不定项 -> MULTIPLE，判断题 -> JUDGE，填空题/计算题/证明题/简答题 -> SHORT_ANSWER。
                3. 若摘录中已包含原卷答案与解析，严格以原卷为准；若原卷未附答案，请准确求解补全 correctAnswer 与 answerAnalysis，并在解析末尾注明“（参考答案由 AI 补全）”。
                4. 如果某道题题干依赖同页的 [可用配图]（如出现“如图/下图/图1”），请直接把对应的 Markdown 图片 `![配图说明](/api/question-images/...)` 换行附加在 `stemText` 中；不要捏造不存在的图片链接。
                5. 请在每道题中记录其所在页码 `pageNo`（取自摘录中的 `[第 X 页]`，无页码可省略）。
                6. 忽略目录、封面、页眉页脚、纯提示文字与残缺不完整的半截题目。
                7. 返回格式必须是：
                {
                  "title": "题集标题",
                  "questions": [
                    {
                      "questionType": "SINGLE",
                      "pageNo": 3,
                      "stemText": "原题题干（如有配图可换行附带 ![配图](/api/question-images/xxx.png)）",
                      "optionA": "选项A",
                      "optionB": "选项B",
                      "optionC": "选项C",
                      "optionD": "选项D",
                      "correctAnswer": "A",
                      "answerAnalysis": "答案解析",
                      "knowledgePoint": "所属知识点",
                      "score": 5
                    }
                  ]
                }
                SINGLE 必须提供 optionA 到 optionD，correctAnswer 用 A/B/C/D。
                MULTIPLE 必须提供 optionA 到 optionD，至少两个正确选项，correctAnswer 用逗号分隔字母如 A,C。
                JUDGE 必须提供 optionA=正确、optionB=错误，correctAnswer 用 正确 或 错误。
                SHORT_ANSWER 不要提供 optionC/optionD，correctAnswer 填完整参考答案。
                """;
    }

    String buildExtractUserPrompt(
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<MaterialSegment> answerKeySegments,
            int maxCount,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles,
            Map<Integer, List<QuestionImageService.QuestionImageAsset>> pageImages
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("请从以下习题集原文中按原卷顺序提取最多 ").append(maxCount).append(" 道完整原题。").append(System.lineSeparator());
        builder.append("如果原文包含的完整题目少于 ").append(maxCount).append(" 道，请只提取真实存在的原题，不要凑数编造。").append(System.lineSeparator());
        if (startPage != null || endPage != null) {
            builder.append("提取页码范围: 第 ").append(startPage == null ? 1 : startPage).append(" 页至第 ")
                    .append(endPage == null ? "末" : endPage).append(" 页").append(System.lineSeparator());
        }
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            builder.append("提取章节范围: ").append(String.join("、", chapterTitles)).append(System.lineSeparator());
        }
        builder.append("习题集名称: ").append(material.getTitle()).append(System.lineSeparator());
        if (pageImages != null && pageImages.containsKey(0) && !pageImages.get(0).isEmpty()) {
            builder.append("文档可用配图: ");
            for (QuestionImageService.QuestionImageAsset img : pageImages.get(0)) {
                builder.append("![").append(img.label()).append("](").append(img.url()).append(") ");
            }
            builder.append(System.lineSeparator());
        }
        builder.append("习题集原文摘录: ").append(System.lineSeparator());
        Set<Integer> emittedImagePages = new HashSet<>();
        for (MaterialSegment segment : segments) {
            builder.append("[片段#").append(segment.getSegmentNo() == null ? "--" : segment.getSegmentNo()).append("]");
            if (segment.getPageNo() != null) {
                builder.append("[第 ").append(segment.getPageNo()).append(" 页]");
            }
            if (StringUtils.hasText(segment.getSectionTitle())) {
                builder.append("[").append(segment.getSectionTitle().trim()).append("]");
            }
            builder.append(" ").append(segment.getContentText()).append(System.lineSeparator());
            if (segment.getPageNo() != null && pageImages != null
                    && emittedImagePages.add(segment.getPageNo())) {
                List<QuestionImageService.QuestionImageAsset> imgs = pageImages.get(segment.getPageNo());
                if (imgs != null && !imgs.isEmpty()) {
                    builder.append("[第 ").append(segment.getPageNo()).append(" 页可用配图]: ");
                    for (QuestionImageService.QuestionImageAsset img : imgs) {
                        builder.append("![").append(img.label()).append("](").append(img.url()).append(") ");
                    }
                    builder.append(System.lineSeparator());
                }
            }
        }
        if (answerKeySegments != null && !answerKeySegments.isEmpty()) {
            builder.append(System.lineSeparator())
                    .append("【参考答案与解析对照区】（请严格按题号将上述题目与以下参考答案逐题配对，优先采用对照区答案与解析）：")
                    .append(System.lineSeparator());
            for (MaterialSegment answerSeg : answerKeySegments) {
                if (answerSeg.getPageNo() != null) {
                    builder.append("[答案第 ").append(answerSeg.getPageNo()).append(" 页] ");
                }
                builder.append(answerSeg.getContentText()).append(System.lineSeparator());
            }
        }
        return builder.toString();
    }

    private Map<Integer, List<QuestionImageService.QuestionImageAsset>> extractEmbeddedImagesForSegments(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments
    ) {
        if (questionImageService == null || segments == null || segments.isEmpty()) {
            return Map.of();
        }
        Set<Integer> pages = new HashSet<>();
        for (MaterialSegment segment : segments) {
            if (segment != null && segment.getPageNo() != null && segment.getPageNo() > 0) {
                pages.add(segment.getPageNo());
            }
        }
        return questionImageService.extractEmbeddedImages(userId, material, pages);
    }

    private List<GeneratedQuestion> attachFallbackDiagramsIfNeeded(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<ExtractedQuestionEntry> entries,
            String modelName,
            ExtractCallbacks callbacks
    ) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        if (questionImageService == null) {
            return entries.stream().map(ExtractedQuestionEntry::question).toList();
        }
        Map<Integer, QuestionImageService.QuestionImageAsset> pageCache = new HashMap<>();
        Integer fallbackDefaultPage = segments.stream()
                .map(MaterialSegment::getPageNo)
                .filter(p -> p != null && p > 0)
                .findFirst()
                .orElse(null);

        List<GeneratedQuestion> result = new ArrayList<>(entries.size());
        int resolvedCount = 0;
        for (ExtractedQuestionEntry entry : entries) {
            GeneratedQuestion q = entry.question();
            String stem = q.stemText();
            if (resolvedCount < 6 && needsDiagramFallback(stem)) {
                Integer targetPage = entry.pageNo() != null && entry.pageNo() > 0
                        ? entry.pageNo()
                        : inferQuestionPageNo(stem, segments, fallbackDefaultPage, callbacks);
                if (targetPage != null && targetPage > 0) {
                    QuestionImageService.QuestionImageAsset asset = questionImageService
                            .resolveFallbackDiagramForQuestion(userId, material, targetPage, stem, modelName, pageCache);
                    if (asset != null && StringUtils.hasText(asset.url())) {
                        String enrichedStem = stem + "\n\n![" + asset.label() + "](" + asset.url() + ")";
                        q = new GeneratedQuestion(
                                q.questionType(), enrichedStem, q.optionA(), q.optionB(), q.optionC(), q.optionD(),
                                q.correctAnswer(), q.answerAnalysis(), q.knowledgePoint(), q.score());
                        resolvedCount++;
                    }
                }
            }
            result.add(q);
        }
        return result;
    }

    private static boolean needsDiagramFallback(String stemText) {
        if (!StringUtils.hasText(stemText) || stemText.contains("![")) {
            return false;
        }
        return stemText.matches("(?s).*(?:如图|下图|见图|右图|左图|上图|图中|图示|示意图|电路图|波形图|流程图|图\\s*[0-9一二三四五六七八九十]).*");
    }

    private static Integer inferQuestionPageNo(
            String stemText,
            List<MaterialSegment> segments,
            Integer defaultPage,
            ExtractCallbacks callbacks
    ) {
        String normalizedStem = callbacks.normalizeSignalText(stemText);
        if (StringUtils.hasText(normalizedStem)) {
            String probe = normalizedStem.length() > 14 ? normalizedStem.substring(0, 14) : normalizedStem;
            for (MaterialSegment segment : segments) {
                if (segment == null || segment.getPageNo() == null) continue;
                if (callbacks.normalizeSignalText(segment.getContentText()).contains(probe)) {
                    return segment.getPageNo();
                }
            }
        }
        return defaultPage;
    }

    record ExtractedQuestionEntry(GeneratedQuestion question, Integer pageNo) {
    }

    interface ExtractCallbacks {
        List<List<MaterialSegment>> partitionSegments(List<MaterialSegment> items, int parts);
        int[] distributeCount(int total, int buckets, int offset);
        List<ExtractedQuestionEntry> parseExtractedQuestions(String content, int maxCount, boolean requireNonEmpty);
        String normalizeSignalText(String text);
    }
}
