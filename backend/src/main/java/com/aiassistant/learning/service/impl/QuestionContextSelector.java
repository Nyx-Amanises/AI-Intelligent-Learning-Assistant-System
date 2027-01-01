package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.QuestionKnowledgeScope;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/** 在已校验的资料范围内选择出题依据，按知识点补充证据，或按原文位置、相关性和近期使用情况抽样。 */
final class QuestionContextSelector {

    /** 语义检索的基础召回数量，题量较大时随上下文片段上限提高。 */
    private static final int QUESTION_RETRIEVAL_LIMIT = 14;
    /** 语义检索失败时，兜底最多选取的片段数。 */
    private static final int QUESTION_FALLBACK_SEGMENT_LIMIT = 14;
    /** 大题量（>20 道）出题时最多召回/选取的片段数。 */
    private static final int QUESTION_LARGE_SEGMENT_LIMIT = 24;
    /** 大题量 Map-Reduce 模式下最多保留的上下文片段数。 */
    private static final int QUESTION_MAP_REDUCE_SEGMENT_LIMIT = 20;
    /** 发送给单次大模型的上下文最大字符数，避免提示词过长。 */
    private static final int QUESTION_MAX_CONTEXT_CHARS = 12000;
    /** 大题量（>20 道）或 Map-Reduce 模式下的总上下文最大字符数。 */
    private static final int QUESTION_MAP_REDUCE_MAX_CONTEXT_CHARS = 22000;
    /** 触发知识点混合检索增强的资料最小分段数。 */
    private static final int HYBRID_SCOPE_MIN_SEGMENTS = 20;
    /** 历史出题片段去重回溯的最近题集数。 */
    private static final int RECENT_HISTORY_SET_LIMIT = 10;
    private static final Pattern SIGNAL_SEPARATORS =
            Pattern.compile("[\\s\\p{Punct}，。！？；：、“”‘’（）()【】《》<>·—…-]+");
    /** 能代表“高价值出题内容”的关键词。 */
    private static final List<String> QUESTION_PRIORITY_TERMS = List.of(
            "核心", "重点", "考点", "关键", "总结", "概念", "原理", "定义", "流程", "步骤", "区别", "对比",
            "结构", "架构", "特性", "特点", "作用", "用途", "应用场景", "最佳实践", "易错", "注意事项",
            "命令", "配置", "参数", "生命周期", "依赖关系", "安全", "性能", "优化"
    ).stream().map(QuestionContextSelector::normalizeSignalText).toList();
    /** 低价值片段关键词，这类内容通常不适合拿来出题。 */
    private static final List<String> QUESTION_LOW_SIGNAL_TERMS = List.of(
            "参考文档", "参考链接", "参考资料", "附录", "模板", "目录", "索引", "版权", "鸣谢",
            "官方网址", "官网", "github", "http", "https", "www", "mdpress"
    ).stream().map(QuestionContextSelector::normalizeSignalText).toList();
    /** 结构化表达关键词，通常说明片段适合作为题目考点。 */
    private static final List<String> QUESTION_STRUCTURE_TERMS = List.of(
            "包括", "分为", "特点", "优点", "缺点", "作用", "用途", "步骤", "流程",
            "分类", "原则", "区别", "对比", "注意", "实践", "命令", "配置", "参数"
    ).stream().map(QuestionContextSelector::normalizeSignalText).toList();

    private final RetrievalService retrievalService;
    private final QuestionSetMapper questionSetMapper;
    private final ObjectMapper objectMapper;

    QuestionContextSelector(
            RetrievalService retrievalService,
            QuestionSetMapper questionSetMapper,
            ObjectMapper objectMapper
    ) {
        this.retrievalService = retrievalService;
        this.questionSetMapper = questionSetMapper;
        this.objectMapper = objectMapper;
    }

    List<MaterialSegment> select(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> scopedPool,
            int questionCount,
            List<String> chapterTitles,
            List<String> knowledgePoints,
            boolean mockMode
    ) {
        return knowledgePoints.isEmpty()
                ? selectByRelevance(userId, material, scopedPool, questionCount, chapterTitles)
                : selectByKnowledgePoint(userId, material, scopedPool, knowledgePoints, questionCount, mockMode);
    }

    /**
     * 为指定知识点选择证据片段：先做精确/标题/频次与目录降权筛选，长资料再叠加 BM25+向量混合检索补充语义依据。
     */
    private List<MaterialSegment> selectByKnowledgePoint(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> scopedPool,
            List<String> knowledgePoints,
            int questionCount,
            boolean mockMode
    ) {
        int maxPerPoint = (!mockMode && scopedPool.size() > QUESTION_FALLBACK_SEGMENT_LIMIT) ? 2 : 1;
        List<MaterialSegment> exactSelected = new ArrayList<>(
                QuestionKnowledgeScope.selectSegments(scopedPool, knowledgePoints, maxPerPoint));
        if (mockMode || scopedPool.size() <= HYBRID_SCOPE_MIN_SEGMENTS) {
            return List.copyOf(exactSelected);
        }

        Map<Long, MaterialSegment> allowedById = new HashMap<>();
        for (MaterialSegment segment : scopedPool) {
            if (segment != null && segment.getId() != null) {
                allowedById.put(segment.getId(), segment);
            }
        }
        Set<Long> selectedIds = new HashSet<>();
        for (MaterialSegment segment : exactSelected) {
            if (segment.getId() != null) {
                selectedIds.add(segment.getId());
            }
        }

        int charBudget = maxContextChars(questionCount);
        int currentChars = exactSelected.stream()
                .mapToInt(seg -> seg.getContentText() == null ? 0 : seg.getContentText().length())
                .sum();

        for (String point : knowledgePoints) {
            if (currentChars >= charBudget) {
                break;
            }
            try {
                RetrievalService.RetrievalResult result = retrievalService.retrieve(
                        userId, material.getId(), point, 4, RetrievalService.STRATEGY_HYBRID_RRF);
                List<RetrievedSegment> matches = result == null ? null : result.segments();
                if (matches == null) {
                    continue;
                }
                for (RetrievedSegment hit : matches) {
                    if (hit == null || hit.segmentId() == null || selectedIds.contains(hit.segmentId())) {
                        continue;
                    }
                    MaterialSegment allowed = allowedById.get(hit.segmentId());
                    if (allowed == null || !StringUtils.hasText(allowed.getContentText())) {
                        continue;
                    }
                    if (computeQuestionContextScore(allowed) < 0D) {
                        continue;
                    }
                    MaterialSegment copy = new MaterialSegment();
                    copy.setId(allowed.getId());
                    copy.setMaterialId(allowed.getMaterialId());
                    copy.setSegmentNo(allowed.getSegmentNo());
                    copy.setPageNo(allowed.getPageNo());
                    copy.setSectionTitle(allowed.getSectionTitle());
                    copy.setKeywords(point);
                    copy.setContentText(allowed.getContentText());
                    exactSelected.add(copy);
                    selectedIds.add(allowed.getId());
                    currentChars += copy.getContentText().length();
                    break; // 每个知识点最多补充一个片段。
                }
            } catch (Exception ignored) {
                // 混合检索不可用时保留精确匹配证据，不阻断出题。
            }
        }
        return List.copyOf(exactSelected);
    }

    /**
     * 为出题任务选择上下文片段。
     * 长资料采用「全书/范围分层分桶抽样 + 历史出题片段降权 + 语义检索融合」，兼顾覆盖范围和减少重复。
     */
    private List<MaterialSegment> selectByRelevance(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> scopedSegments,
            int questionCount,
            List<String> chapterTitles
    ) {
        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        Map<Long, Integer> recentUsage = scopedSegments.size() > segmentLimit
                ? loadRecentlyUsedSegmentCounts(userId, material.getId())
                : Map.of();

        Map<Long, Double> semanticScoreById = new HashMap<>();
        List<RetrievedSegment> retrievedSegments = List.of();
        try {
            retrievedSegments = retrievalService.retrieveMaterialSegments(
                    userId,
                    material.getId(),
                    buildQuestionRetrievalQuery(material, chapterTitles),
                    Math.max(QUESTION_RETRIEVAL_LIMIT, segmentLimit)
            );
            if (retrievedSegments != null) {
                for (RetrievedSegment retrieved : retrievedSegments) {
                    if (retrieved != null && retrieved.segmentId() != null && retrieved.score() != null) {
                        semanticScoreById.put(retrieved.segmentId(), retrieved.score());
                    }
                }
            }
        } catch (Exception ignored) {
            retrievedSegments = List.of();
        }

        // 长资料/多段范围：直接在目标分段池上按全书顺序分桶抽样，兼顾语义分、结构价值分与历史去重。
        if (scopedSegments.size() > segmentLimit) {
            return selectStratifiedQuestionContextSegments(
                    scopedSegments, semanticScoreById, recentUsage, questionCount);
        }

        if (retrievedSegments == null || retrievedSegments.isEmpty()) {
            return buildFallbackQuestionContextSegments(scopedSegments, questionCount);
        }

        Set<Long> allowedIds = new HashSet<>();
        for (MaterialSegment seg : scopedSegments) {
            if (seg != null && seg.getId() != null) {
                allowedIds.add(seg.getId());
            }
        }
        List<RetrievedSegment> filteredRetrieved = retrievedSegments.stream()
                .filter(hit -> hit != null && (hit.segmentId() == null || allowedIds.isEmpty() || allowedIds.contains(hit.segmentId())))
                .toList();
        if (filteredRetrieved.isEmpty()) {
            return buildFallbackQuestionContextSegments(scopedSegments, questionCount);
        }
        return selectQuestionContextFromRetrievedSegments(filteredRetrieved, questionCount);
    }

    /**
     * 读取用户在该资料下最近若干次已发布题集用过的片段频次，供重复出题降权。
     */
    private Map<Long, Integer> loadRecentlyUsedSegmentCounts(Long userId, Long materialId) {
        try {
            List<QuestionSet> recentSets = questionSetMapper.selectList(new LambdaQueryWrapper<QuestionSet>()
                    .select(QuestionSet::getSourceSegmentsJson)
                    .eq(QuestionSet::getUserId, userId)
                    .eq(QuestionSet::getMaterialId, materialId)
                    .eq(QuestionSet::getStatus, "PUBLISHED")
                    .orderByDesc(QuestionSet::getId)
                    .last("limit " + RECENT_HISTORY_SET_LIMIT));
            if (recentSets == null || recentSets.isEmpty()) {
                return Map.of();
            }
            Map<Long, Integer> counts = new HashMap<>();
            for (QuestionSet set : recentSets) {
                List<RetrievedSegmentVO> sources = QuestionSetSources.decode(objectMapper, set.getSourceSegmentsJson());
                for (RetrievedSegmentVO source : sources) {
                    if (source != null && source.getSegmentId() != null) {
                        counts.merge(source.getSegmentId(), 1, Integer::sum);
                    }
                }
            }
            return counts;
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    /**
     * 全书分层分桶抽样：将目标分段池按原文顺序均匀切分为多个区段，每区段轮转挑选高分且未在近期出过题的片段。
     */
    private List<MaterialSegment> selectStratifiedQuestionContextSegments(
            List<MaterialSegment> scopedSegments,
            Map<Long, Double> semanticScoreById,
            Map<Long, Integer> recentUsage,
            int questionCount
    ) {
        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        List<MaterialSegment> validSegments = scopedSegments.stream()
                .filter(seg -> seg != null && StringUtils.hasText(seg.getContentText()))
                .toList();
        if (validSegments.isEmpty()) {
            return List.of();
        }

        int bucketCount = Math.min(segmentLimit, Math.max(4, Math.min(8, validSegments.size() / 4)));
        List<List<QuestionContextCandidate>> buckets = new ArrayList<>(bucketCount);
        for (int b = 0; b < bucketCount; b++) {
            int from = (int) Math.floor((double) b * validSegments.size() / bucketCount);
            int to = (int) Math.floor((double) (b + 1) * validSegments.size() / bucketCount);
            List<QuestionContextCandidate> bucketCandidates = new ArrayList<>();
            for (int idx = from; idx < to; idx++) {
                MaterialSegment seg = validSegments.get(idx);
                double semScore = seg.getId() == null ? 0D : semanticScoreById.getOrDefault(seg.getId(), 0D);
                int usedCount = seg.getId() == null ? 0 : recentUsage.getOrDefault(seg.getId(), 0);
                double historyPenalty = Math.min(0.75D, usedCount * 0.32D);
                double rankScore = semScore * 0.65D + computeQuestionContextScore(seg) - historyPenalty;
                bucketCandidates.add(new QuestionContextCandidate(seg, rankScore, idx));
            }
            bucketCandidates.sort(Comparator.comparingDouble(QuestionContextCandidate::rankScore).reversed()
                    .thenComparingInt(QuestionContextCandidate::originalIndex));
            buckets.add(bucketCandidates);
        }

        List<MaterialSegment> selected = new ArrayList<>();
        pickFromBucketsRoundRobin(selected, buckets, segmentLimit, true);
        pickFromBucketsRoundRobin(selected, buckets, segmentLimit, false);
        if (selected.isEmpty()) {
            selected.add(validSegments.get(0));
        }
        return trimQuestionContextSegments(sortByPosition(selected), questionCount);
    }

    private void pickFromBucketsRoundRobin(
            List<MaterialSegment> selected,
            List<List<QuestionContextCandidate>> buckets,
            int segmentLimit,
            boolean strict
    ) {
        boolean progressed = true;
        int[] pointers = new int[buckets.size()];
        while (selected.size() < segmentLimit && progressed) {
            progressed = false;
            for (int b = 0; b < buckets.size() && selected.size() < segmentLimit; b++) {
                List<QuestionContextCandidate> bucket = buckets.get(b);
                while (pointers[b] < bucket.size()) {
                    MaterialSegment candidate = bucket.get(pointers[b]++).segment();
                    if (!isQuestionContextDuplicate(candidate, selected, strict)) {
                        selected.add(candidate);
                        progressed = true;
                        break;
                    }
                }
            }
        }
    }

    /**
     * 构造语义检索查询词（仅保留主题与概念锚点，移除题量/题型/难度等控制指令噪音）。
     */
    private String buildQuestionRetrievalQuery(StudyMaterial material, List<String> chapterTitles) {
        StringBuilder query = new StringBuilder();
        if (material != null && StringUtils.hasText(material.getTitle())) {
            query.append(material.getTitle().trim()).append(' ');
        }
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            query.append(String.join(" ", chapterTitles)).append(' ');
        }
        query.append("核心概念 关键原理 重要定义 流程步骤 对比区别 典型应用 易错点");
        return query.toString().trim();
    }

    /**
     * 语义检索失败时，根据启发式分数从全部片段里选上下文。
     */
    private List<MaterialSegment> buildFallbackQuestionContextSegments(List<MaterialSegment> allSegments, int questionCount) {
        if (allSegments == null || allSegments.isEmpty()) {
            return List.of();
        }

        List<QuestionContextCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < allSegments.size(); index++) {
            MaterialSegment segment = allSegments.get(index);
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            candidates.add(new QuestionContextCandidate(segment, computeQuestionContextScore(segment), index));
        }
        if (candidates.isEmpty()) {
            return List.of();
        }
        return selectPriorityQuestionContextSegments(candidates, questionCount);
    }

    /**
     * 控制上下文片段数量和总长度，防止模型输入过长。
     */
    private List<MaterialSegment> trimQuestionContextSegments(List<MaterialSegment> segments, int questionCount) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }

        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        int maxContextChars = maxContextChars(questionCount);
        List<MaterialSegment> trimmed = new ArrayList<>();
        int totalChars = 0;
        for (MaterialSegment segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            int segmentChars = segment.getContentText().length();
            if (!trimmed.isEmpty()
                    && (trimmed.size() >= segmentLimit || totalChars + segmentChars > maxContextChars)) {
                break;
            }
            trimmed.add(segment);
            totalChars += segmentChars;
        }
        return trimmed.isEmpty() ? segments.stream().limit(Math.min(segmentLimit, segments.size())).toList() : trimmed;
    }

    /**
     * 将向量检索结果转换成候选片段并重新排序。
     */
    private List<MaterialSegment> selectQuestionContextFromRetrievedSegments(
            List<RetrievedSegment> retrievedSegments,
            int questionCount
    ) {
        List<QuestionContextCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < retrievedSegments.size(); index++) {
            RetrievedSegment retrievedSegment = retrievedSegments.get(index);
            MaterialSegment segment = toContextSegment(retrievedSegment);
            double semanticScore = retrievedSegment.score() == null ? 0D : retrievedSegment.score();
            double rankScore = semanticScore * 0.82D + computeQuestionContextScore(segment);
            candidates.add(new QuestionContextCandidate(segment, rankScore, index));
        }
        return selectPriorityQuestionContextSegments(candidates, questionCount);
    }

    /**
     * 从候选片段中优先选择高分、非重复、非相邻的内容。
     */
    private List<MaterialSegment> selectPriorityQuestionContextSegments(
            List<QuestionContextCandidate> candidates,
            int questionCount
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        List<QuestionContextCandidate> sortedCandidates = candidates.stream()
                .sorted(Comparator.comparingDouble(QuestionContextCandidate::rankScore).reversed()
                        .thenComparingInt(QuestionContextCandidate::originalIndex))
                .toList();

        List<MaterialSegment> selected = new ArrayList<>();
        appendQuestionContextCandidates(selected, sortedCandidates, segmentLimit, true);
        appendQuestionContextCandidates(selected, sortedCandidates, segmentLimit, false);
        if (selected.isEmpty()) {
            selected.add(sortedCandidates.get(0).segment());
        }
        return trimQuestionContextSegments(sortByPosition(selected), questionCount);
    }

    /**
     * 追加候选片段；strict=true 时会更严格地避免同章节重复。
     */
    private void appendQuestionContextCandidates(
            List<MaterialSegment> selected,
            List<QuestionContextCandidate> sortedCandidates,
            int segmentLimit,
            boolean strict
    ) {
        for (QuestionContextCandidate candidate : sortedCandidates) {
            if (selected.size() >= segmentLimit) {
                return;
            }
            MaterialSegment segment = candidate.segment();
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            if (isQuestionContextDuplicate(segment, selected, strict)) {
                continue;
            }
            selected.add(segment);
        }
    }

    private int maxContextChars(int questionCount) {
        return questionCount >= QuestionBatches.MAP_REDUCE_MIN_QUESTIONS
                ? QUESTION_MAP_REDUCE_MAX_CONTEXT_CHARS : QUESTION_MAX_CONTEXT_CHARS;
    }

    /**
     * 根据题目数量推导上下文片段上限。
     */
    private int resolveQuestionContextSegmentLimit(int questionCount) {
        if (questionCount > QuestionBatches.MAX_QUESTIONS_PER_BATCH) {
            return Math.min(QUESTION_LARGE_SEGMENT_LIMIT, Math.max(16, questionCount));
        }
        if (questionCount >= QuestionBatches.MAP_REDUCE_MIN_QUESTIONS) {
            return Math.min(QUESTION_MAP_REDUCE_SEGMENT_LIMIT, Math.max(12, questionCount * 2));
        }
        return Math.max(6, Math.min(QUESTION_FALLBACK_SEGMENT_LIMIT, Math.max(8, questionCount * 3)));
    }

    /**
     * 计算片段适合出题的分数。
     */
    private double computeQuestionContextScore(MaterialSegment segment) {
        if (segment == null) {
            return 0D;
        }

        String title = trimToNull(segment.getSectionTitle());
        String content = trimToNull(segment.getContentText());
        String normalizedTitle = normalizeSignalText(title);
        String normalizedContent = normalizeSignalText(content);
        if (!StringUtils.hasText(normalizedContent)) {
            return Double.NEGATIVE_INFINITY;
        }

        double score = 0.22D;
        score += scoreSignalHits(normalizedTitle, QUESTION_PRIORITY_TERMS, 0.18D, 0.92D);
        score += scoreSignalHits(normalizedContent, QUESTION_PRIORITY_TERMS, 0.08D, 0.76D);
        score += computeQuestionStructureScore(content, normalizedContent);

        int contentLength = normalizedContent.length();
        if (contentLength >= 80 && contentLength <= 900) {
            score += 0.14D;
        } else if (contentLength >= 40 && contentLength <= 1400) {
            score += 0.08D;
        } else if (contentLength < 40) {
            score -= 0.18D;
        } else if (contentLength > 1800) {
            score -= 0.10D;
        }

        score -= scoreSignalHits(normalizedTitle, QUESTION_LOW_SIGNAL_TERMS, 0.26D, 1.0D);
        score -= scoreSignalHits(normalizedContent, QUESTION_LOW_SIGNAL_TERMS, 0.10D, 0.64D);
        if (looksLikeDenseReference(content)) {
            score -= 0.22D;
        }
        return score;
    }

    /**
     * 统计文本中命中关键词的得分。
     */
    private double scoreSignalHits(String normalizedText, List<String> signals, double hitWeight, double maxScore) {
        if (!StringUtils.hasText(normalizedText) || signals == null || signals.isEmpty()) {
            return 0D;
        }
        double score = 0D;
        for (String signal : signals) {
            if (!signal.isEmpty() && normalizedText.contains(signal)) {
                score += hitWeight;
                if (score >= maxScore) {
                    return maxScore;
                }
            }
        }
        return Math.min(score, maxScore);
    }

    /**
     * 根据列表、冒号和结构词判断片段是否具有清晰结构。
     */
    private double computeQuestionStructureScore(String content, String normalizedContent) {
        if (!StringUtils.hasText(content)) {
            return 0D;
        }
        double score = scoreSignalHits(normalizedContent, QUESTION_STRUCTURE_TERMS, 0.05D, 0.28D);
        int listMarkerHits = 0;
        for (String marker : List.of("1.", "2.", "3.", "4.", "一、", "二、", "三、", "①", "②", "③", "◦", "•", "- ")) {
            if (content.contains(marker)) {
                listMarkerHits++;
            }
        }
        if (listMarkerHits >= 2) {
            score += 0.10D;
        } else if (listMarkerHits == 1) {
            score += 0.04D;
        }
        if (content.contains("：") || content.contains(":")) {
            score += 0.04D;
        }
        return Math.min(score, 0.42D);
    }

    /**
     * 判断片段是否像参考链接堆积内容。
     */
    private boolean looksLikeDenseReference(String content) {
        if (!StringUtils.hasText(content)) {
            return false;
        }
        String normalized = content.toLowerCase(Locale.ROOT);
        int urlHits = 0;
        for (String token : List.of("http://", "https://", "www.", "github.com", "docs.", "built with mdpress")) {
            if (normalized.contains(token)) {
                urlHits++;
            }
        }
        return urlHits >= 2;
    }

    /**
     * 判断候选片段是否和已选片段重复。
     */
    private boolean isQuestionContextDuplicate(MaterialSegment candidate, List<MaterialSegment> selected, boolean strict) {
        String candidateKey = buildSegmentKey(candidate);
        String candidateSectionKey = normalizeSignalText(candidate.getSectionTitle());
        for (MaterialSegment existing : selected) {
            if (buildSegmentKey(existing).equals(candidateKey)) {
                return true;
            }
            if (isAdjacentQuestionSegment(candidate, existing)) {
                return true;
            }
            if (strict
                    && StringUtils.hasText(candidateSectionKey)
                    && candidateSectionKey.equals(normalizeSignalText(existing.getSectionTitle()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断两个片段是否相邻，避免上下文被连续片段占满。
     */
    private boolean isAdjacentQuestionSegment(MaterialSegment left, MaterialSegment right) {
        if (left == null || right == null) {
            return false;
        }
        if (left.getSegmentNo() == null || right.getSegmentNo() == null) {
            return false;
        }
        if (left.getPageNo() != null && right.getPageNo() != null && !left.getPageNo().equals(right.getPageNo())) {
            return false;
        }
        return Math.abs(left.getSegmentNo() - right.getSegmentNo()) <= 1;
    }

    /**
     * 构造片段去重用的 key。
     */
    private String buildSegmentKey(MaterialSegment segment) {
        if (segment == null) {
            return "";
        }
        if (segment.getId() != null) {
            return "id:" + segment.getId();
        }
        return (segment.getPageNo() == null ? "-" : segment.getPageNo())
                + "#"
                + (segment.getSegmentNo() == null ? "-" : segment.getSegmentNo())
                + "#"
                + normalizeSignalText(trimForComparison(segment.getContentText(), 48));
    }

    /**
     * 按页码和片段序号排序，保证展示顺序符合资料原文。
     */
    static List<MaterialSegment> sortByPosition(List<MaterialSegment> segments) {
        return segments.stream()
                .sorted(Comparator
                        .comparingInt((MaterialSegment segment) -> segment.getPageNo() == null ? Integer.MAX_VALUE : segment.getPageNo())
                        .thenComparingInt(segment -> segment.getSegmentNo() == null ? Integer.MAX_VALUE : segment.getSegmentNo()))
                .toList();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 截取一小段文本用于比较。
     */
    private String trimForComparison(String text, int maxLength) {
        String normalized = trimToNull(text);
        if (!StringUtils.hasText(normalized)) {
            return "";
        }
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 将文本转成适合关键词匹配的形式。
     */
    static String normalizeSignalText(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return SIGNAL_SEPARATORS.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    /**
     * 将检索片段转换成资料片段对象。
     */
    private MaterialSegment toContextSegment(RetrievedSegment segment) {
        MaterialSegment materialSegment = new MaterialSegment();
        materialSegment.setId(segment.segmentId());
        materialSegment.setSegmentNo(segment.segmentNo());
        materialSegment.setPageNo(segment.pageNo());
        materialSegment.setSectionTitle(segment.sectionTitle());
        materialSegment.setContentText(segment.contentText());
        materialSegment.setKeywords(segment.keywords());
        return materialSegment;
    }

    /**
     * 出题上下文候选片段。
     */
    private record QuestionContextCandidate(
            MaterialSegment segment,
            double rankScore,
            int originalIndex
    ) {
    }
}
