package com.aiassistant.learning.service.assistant;

import static com.aiassistant.learning.service.assistant.AssistantIntentText.KNOWLEDGE_LABEL_PATTERN;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.KNOWLEDGE_SCOPE_PATTERN;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.containsAny;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.isDefaultChoice;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.normalize;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.parseFlexibleInt;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.semantic;

import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.MaterialBrowseOptions;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/** 提取资料标题与章节引用，解析列表筛选、候选选择及阅读器选文。 */
final class AssistantMaterialIntentParser {
    private static final Pattern TITLE_BRACKET_PATTERN = Pattern.compile("《([^》]{2,80})》");
    /** 识别引号里的资料标题。 */
    private static final Pattern TITLE_QUOTE_PATTERN = Pattern.compile("[“\"「]([^”\"」]{2,80})[”\"」]");
    private static final Pattern PREFIX_MATERIAL_PATTERN = Pattern.compile(
            "([A-Za-z0-9一-龥][A-Za-z0-9一-龥 ._+#-]{0,40})开头的资料",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CONTEXT_TASK_MATERIAL_PATTERN = Pattern.compile(
            "(?:根据|基于|依据|依照)\\s*([^，。！？,]{2,100}?)(?=(?:这份|该|这个)?(?:资料|文档|教材|笔记)?\\s*(?:出|生成|做|来|总结|讲|解释|告诉|整理|学习|复习))",
            Pattern.CASE_INSENSITIVE
    );
    // “用”也引出表达方式。仅在资料限定词或明确任务动词前把它当作资料来源。
    private static final Pattern USE_MATERIAL_PATTERN = Pattern.compile(
            "(?:使用|用)\\s*([^，。！？,]{2,100}?)(?=(?:这份|该|这个)?(?:资料|文档|教材|笔记)|\\s*(?:出题|出一套|生成|做题|总结))"
    );
    private static final Pattern NON_TITLE = Pattern.compile(
            "(?:当前|目前|本书|这本书?|该书|这篇|这篇文章|这份|本篇|当前(?:的)?(?:这本)?书|当前文档|当前文件|当前附件|"
                    + "第[0-9一二两三四五六七八九十百]+[章节篇]|[0-9一二两三四五六七八九十百几]+(?:句(?:话)?|段话?|字|个字|句话以内))"
    );
    private static final Pattern NO_MATERIAL_SEARCH = Pattern.compile(
            "(?:不要|不需要|不用|无需|不必|别)(?:再|去|帮我)?(?:搜索|搜|查找|查|检索|查询|参考|使用|用|翻阅)(?:任何|我的|个人|当前|相关)?(?:资料|教材|文档|附件|文件|知识库)"
                    + "|(?:直接|只)?(?:用|凭|根据|基于)你(?:自己|已有|自身)?的(?:已有|通用|自身)?知识(?:来)?(?:回答|解释|作答)"
                    + "|(?:不要|不需要|不用|无需|不必|别)(?:再|去)?(?:搜索|检索|查找)(?=$|[，。,！!；;：:？?])"
    );

    private static final Pattern MATERIAL_PATTERN = Pattern.compile(
            "(?:把|将|针对|关于|对|根据|基于|用|使用|依据|依照)\\s*([^，。！？,]{2,80}?)(?:这份|该|这个)?资料"
    );
    private static final Pattern MATERIAL_BROWSE_PATTERN = Pattern.compile(
            "(?:帮我查找|帮我查询|帮我查看|帮我搜索|查找|查询|查看|搜索|找|查|搜|筛|看看|列出|展示|返回|给我看|帮我找|帮我查|帮我搜)\\s*(?:一下|一波|下)?\\s*([^，。！？,.]{1,48}?)(?:相关|有关|方面)?(?:的)?资料"
    );
    private static final Pattern MATERIAL_BROWSE_QUESTION_PATTERN = Pattern.compile(
            "(?:有哪些|有什么|哪些|什么)\\s*([^，。！？,.]{1,48}?)(?:相关|有关|方面)?(?:的)?资料"
    );
    private static final Pattern LEADING_MATERIAL_NOISE_PATTERN = Pattern.compile(
            "^(?:(?:请|请你|麻烦|麻烦你|帮我|帮忙|给我|让我|我想|我想要|我想让你|我想请你|想让你|想请你|想要|我要|先|再|先帮我|再帮我|先给我|再给我|先把|再把|把|将|针对|关于|根据|基于|依据|依照|用|使用)\\s*)+",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TRAILING_MATERIAL_NOISE_PATTERN = Pattern.compile(
            "(?:(?:这份|该|这个|那份|这套|那套|资料|文档|教材|笔记|内容)|开头的?)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ORDINAL_SELECTION_PATTERN = Pattern.compile(
            "第?\\s*([0-9一二两三四五六七八九十]+)\\s*(?:个|条|份)?"
    );
    private static final Pattern CHAPTER_REF_PATTERN = Pattern.compile("(第\\s*[0-9一二两三四五六七八九十百]+\\s*[章节篇部分])");
    private static final Pattern CHAPTER_OVERVIEW = Pattern.compile(
            "第\\s*([0-9一二两三四五六七八九十百零]{1,6})\\s*章\\s*(?:的)?(?:主要|大概|大致|都)?"
                    + "(?:(?:讲|说|介绍|讨论)(?:了|的是|的)?(?:什么|哪些内容|哪些知识点)|(?:主要|核心|重点)?内容(?:是什么|有哪些|概要|概述|简介)|概述|概要|主旨)");
    private static final Pattern EXPLICIT_CANDIDATE_ID = Pattern.compile("(?:#|id\\s*(?:为|是|=)?\\s*)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final List<String> MATERIAL_BROWSE_KEYWORDS = List.of(
            "有哪些资料", "有什么资料", "哪些资料", "资料列表", "我的资料", "当前资料", "目前资料", "所有资料", "全部资料", "先列一下资料",
            "上传的资料", "已上传资料", "上传了的资料", "全部学习资料"
    );

    static boolean declinesMaterialSearch(String message) {
        if (!StringUtils.hasText(message)) return false;
        // 阅读器选文也可能包含指令，用户的问题在引文之前。
        String request = message.split("引用原文[：:]", 2)[0];
        return NO_MATERIAL_SEARCH.matcher(request.replaceAll("\\s+", "")).find();
    }

    /** 仅针对单章概览。具体概念、对比多个章节、查看目录仍由各自的工具处理。 */
    static Integer chapterOverviewNumber(String message) {
        if (!StringUtils.hasText(message) || message.contains("引用原文")) return null;
        Matcher overview = CHAPTER_OVERVIEW.matcher(message);
        if (!overview.find()) return null;
        Matcher references = CHAPTER_REF_PATTERN.matcher(message);
        if (references.find() && references.find()) return null;
        return chapterNumber(overview.group(1));
    }

    static Integer chapterNumber(String value) {
        return StringUtils.hasText(value) && value.matches("[0-9一二两三四五六七八九十百零]{1,6}") ? parseFlexibleInt(value) : null;
    }

    /**
     * 结合结构化意图提取资料查询关键词。
     */
    String extractMaterialQueryText(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getExcludeMaterials())) return null;
        String planned = structuredIntent == null ? null : cleanMaterialQueryText(structuredIntent.getMaterialQuery());
        if (semantic(structuredIntent) || !StringUtils.hasText(userMessage)) {
            return planned;
        }
        String text = KNOWLEDGE_SCOPE_PATTERN.matcher(userMessage.trim()).replaceAll("");
        text = KNOWLEDGE_LABEL_PATTERN.matcher(text).replaceAll("");
        Matcher bracketMatcher = TITLE_BRACKET_PATTERN.matcher(text);
        if (bracketMatcher.find()) {
            return cleanMaterialQueryText(bracketMatcher.group(1));
        }
        Matcher quoteMatcher = TITLE_QUOTE_PATTERN.matcher(text);
        if (quoteMatcher.find() && (containsAny(text, "资料", "教材", "文档", "笔记", "根据", "基于", "出题", "总结")
                || CHAPTER_REF_PATTERN.matcher(text.substring(quoteMatcher.end()).replaceFirst("^\\s*的?\\s*", "")).lookingAt())) {
            return cleanMaterialQueryText(quoteMatcher.group(1));
        }
        if (StringUtils.hasText(planned)) {
            return planned;
        }
        Matcher prefixMatcher = PREFIX_MATERIAL_PATTERN.matcher(text);
        if (prefixMatcher.find()) {
            return cleanMaterialQueryText(prefixMatcher.group(1));
        }
        Matcher contextTaskMatcher = CONTEXT_TASK_MATERIAL_PATTERN.matcher(text);
        if (contextTaskMatcher.find()) {
            return cleanMaterialQueryText(contextTaskMatcher.group(1));
        }
        Matcher useMatcher = USE_MATERIAL_PATTERN.matcher(text);
        if (useMatcher.find()) {
            return cleanMaterialQueryText(useMatcher.group(1));
        }
        Matcher materialMatcher = MATERIAL_PATTERN.matcher(text);
        if (materialMatcher.find()) {
            return cleanMaterialQueryText(materialMatcher.group(1));
        }
        return null;
    }

    /**
     * 结合结构化意图判断是否查看资料列表。
     */
    boolean looksLikeMaterialBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getMaterialBrowse())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        if (containsAny(text, "这份资料", "该资料", "这个资料", "资料详情", "资料内容")) {
            return false;
        }
        if (containsAny(text, MATERIAL_BROWSE_KEYWORDS.toArray(String[]::new))) {
            return true;
        }
        return containsAny(text, "找资料", "查资料", "搜资料", "列资料", "看资料", "筛资料")
                || MATERIAL_BROWSE_PATTERN.matcher(text).find()
                || MATERIAL_BROWSE_QUESTION_PATTERN.matcher(text).find()
                || containsAny(text, "embedding 资料", "Embedding 资料", "向量资料", "已生成embedding", "已做embedding", "已向量化");
    }

    /**
     * 结合结构化意图解析资料列表浏览参数。
     */
    MaterialBrowseOptions parseMaterialBrowseRequest(
            String userMessage,
            AssistantStructuredIntent structuredIntent
    ) {
        if (semantic(structuredIntent) || (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getMaterialBrowse()))) {
            return new MaterialBrowseOptions(
                    normalizeBlank(structuredIntent.getMaterialQuery()),
                    Boolean.TRUE.equals(structuredIntent.getEmbeddingReadyOnly()),
                    isAllMaterialsQuery(userMessage)
            );
        }
        if (!StringUtils.hasText(userMessage)) {
            return new MaterialBrowseOptions(null, false, false);
        }
        String text = userMessage.trim();
        boolean embeddingReadyOnly = containsAny(
                text,
                "embedding", "向量", "已生成embedding", "已经生成embedding", "已做embedding", "做过embedding",
                "已向量化", "已生成向量", "向量化完成"
        );
        boolean allMaterials = isAllMaterialsQuery(text);

        String resolved = extractMaterialQueryText(userMessage, null);
        if (StringUtils.hasText(resolved)) {
            return new MaterialBrowseOptions(cleanBrowseKeywordByIntent(resolved, embeddingReadyOnly, allMaterials), embeddingReadyOnly, allMaterials);
        }

        Matcher matcher = MATERIAL_BROWSE_PATTERN.matcher(text);
        if (matcher.find()) {
            String keyword = cleanMaterialBrowseKeyword(matcher.group(1));
            return new MaterialBrowseOptions(cleanBrowseKeywordByIntent(keyword, embeddingReadyOnly, allMaterials), embeddingReadyOnly, allMaterials);
        }
        matcher = MATERIAL_BROWSE_QUESTION_PATTERN.matcher(text);
        if (matcher.find()) {
            String keyword = cleanMaterialBrowseKeyword(matcher.group(1));
            return new MaterialBrowseOptions(cleanBrowseKeywordByIntent(keyword, embeddingReadyOnly, allMaterials), embeddingReadyOnly, allMaterials);
        }
        return new MaterialBrowseOptions(null, embeddingReadyOnly, allMaterials);
    }

    /**
     * 结合结构化意图解析候选资料选择。
     */
    Long resolveMaterialCandidateSelection(
            String userMessage,
            List<AssistantMaterialCandidate> candidates,
            AssistantStructuredIntent structuredIntent
    ) {
        if (candidates == null || candidates.isEmpty()) return null;
        Long selected = structuredIntent == null ? null : structuredIntent.getSelectedMaterialId();
        if (selected != null) {
            // 编号必须来自当前会话的候选，非法编号也不能回退到另一份资料。
            return selected > 0 && candidates.stream().anyMatch(item -> item != null && selected.equals(item.getId()))
                    ? selected : null;
        }
        String query = cleanMaterialQueryText(structuredIntent == null ? null : structuredIntent.getMaterialQuery());
        if (StringUtils.hasText(query)) {
            String normalizedQuery = normalize(query);
            List<AssistantMaterialCandidate> matches = candidates.stream()
                    .filter(candidate -> matchesCandidateSelection(candidate, normalizedQuery, query))
                    .toList();
            if (matches.size() == 1) return matches.get(0).getId();
        }
        if (candidates.size() == 1 && structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getDefaultChoice())) {
            return candidates.get(0).getId();
        }
        if (!StringUtils.hasText(userMessage)) return null;
        String text = userMessage.trim();
        // 纯序号和显式 ID 是界面支持的确定输入，不能把长句中的章节号、题量或被否定的数字当作序号。
        if (semantic(structuredIntent) && !text.matches("(?i)(?:(?:#|id\\s*[:：=]?)\\s*\\d+|第?\\s*[0-9一二两三四五六七八九十]+\\s*(?:个|条|份)?)")) {
            return null;
        }
        String normalized = normalize(text);
        if (candidates.size() == 1 && !semantic(structuredIntent)
                && (isDefaultChoice(text) || containsAny(normalized, "就这个", "这个", "它"))) {
            return candidates.get(0).getId();
        }
        Long explicitId = extractExplicitCandidateId(text, candidates.size());
        if (explicitId != null) {
            return candidates.stream().anyMatch(candidate -> explicitId.equals(candidate.getId())) ? explicitId : null;
        }
        Matcher matcher = ORDINAL_SELECTION_PATTERN.matcher(text);
        if (matcher.matches()) {
            Integer selectedIndex = parseFlexibleInt(matcher.group(1));
            return selectedIndex != null && selectedIndex >= 1 && selectedIndex <= candidates.size()
                    ? candidates.get(selectedIndex - 1).getId() : null;
        }
        if (semantic(structuredIntent)) return null;
        String cleanedMessage = cleanMaterialQueryText(text);
        List<AssistantMaterialCandidate> matchedCandidates = candidates.stream()
                .filter(candidate -> matchesCandidateSelection(candidate, normalized, cleanedMessage))
                .toList();
        return matchedCandidates.size() == 1 ? matchedCandidates.get(0).getId() : null;
    }

    /**
     * 判断消息是否来自阅读界面的划词引用提问（已附带选文正文与出处）。
     */
    boolean isReadingSelectionQuestion(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return text.contains("引用原文：") || text.contains("引用原文:") || text.startsWith("请解释下面选文");
    }

    /**
     * 判断用户是否在质疑资料定位结果。
     */
    boolean looksLikeMaterialAmbiguityChallenge(String userMessage) {
        if (!StringUtils.hasText(userMessage) || isReadingSelectionQuestion(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        boolean mentionsMaterial = StringUtils.hasText(extractMaterialQueryText(text, null))
                || containsAny(text, "资料", "定位", "id", "#", "哪一份", "哪份");
        boolean hasChallengeSignal = containsAny(
                text,
                "怎么定位", "定位到", "定位错", "定位不对", "哪一份", "哪份",
                "没说", "没选", "没指定", "选错", "找错",
                "不是这份", "不是那份", "不是这个", "资料不对"
        );
        return mentionsMaterial && hasChallengeSignal;
    }

    String extractQuestionSetKeyword(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        Matcher materialMatcher = MATERIAL_PATTERN.matcher(text);
        if (materialMatcher.find()) {
            return cleanMaterialQueryText(materialMatcher.group(1));
        }
        Matcher quoteMatcher = TITLE_QUOTE_PATTERN.matcher(text);
        if (quoteMatcher.find()) {
            return cleanMaterialQueryText(quoteMatcher.group(1));
        }
        Matcher bracketMatcher = TITLE_BRACKET_PATTERN.matcher(text);
        if (bracketMatcher.find()) {
            return cleanMaterialQueryText(bracketMatcher.group(1));
        }
        return null;
    }

    String extractChapterKeyword(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        Matcher matcher = CHAPTER_REF_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).replaceAll("\\s+", "");
        }
        if (containsAny(text, "目录", "大纲", "有哪些章节", "全部章节", "所有章节")) {
            return null;
        }
        Matcher quoteMatcher = TITLE_QUOTE_PATTERN.matcher(text);
        if (quoteMatcher.find()) {
            return quoteMatcher.group(1).trim();
        }
        return null;
    }

    private String cleanMaterialQueryText(String rawText) {
        if (!StringUtils.hasText(rawText)) {
            return null;
        }
        String cleaned = rawText.trim();
        String previous;
        do {
            previous = cleaned;
            cleaned = cleaned
                    .replace("《", "")
                    .replace("》", "")
                    .replace("\"", "")
                    .replace("“", "")
                    .replace("”", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            cleaned = LEADING_MATERIAL_NOISE_PATTERN.matcher(cleaned).replaceFirst("").trim();
            cleaned = TRAILING_MATERIAL_NOISE_PATTERN.matcher(cleaned).replaceFirst("").trim();
            cleaned = cleaned
                    .replaceAll("(?:开头的?|相关的?|那份|这份|这套|那套)$", "")
                    .replaceAll("[的\\s]+$", "")
                    .trim();
        } while (StringUtils.hasText(cleaned) && !cleaned.equals(previous));
        if (!StringUtils.hasText(cleaned) || cleaned.length() < 2
                || NON_TITLE.matcher(cleaned.replace(" ", "")).matches()) {
            return null;
        }
        return cleaned;
    }

    private String cleanMaterialBrowseKeyword(String rawText) {
        if (!StringUtils.hasText(rawText)) {
            return null;
        }
        String cleaned = cleanMaterialQueryText(rawText);
        if (!StringUtils.hasText(cleaned)) {
            cleaned = rawText.trim().replaceAll("\\s+", " ");
        }
        cleaned = cleaned
                .replaceAll("^(目前|当前|现在|现有|我当前|我现在|有哪些|有什么|哪些|什么|全部|所有)+", "")
                .replaceAll("(目前|当前|现在|现有|有哪些|有什么|哪些|什么|全部|所有)+$", "")
                .replaceAll("^[的\\s]+", "")
                .replaceAll("[的\\s]+$", "")
                .trim();
        if (!StringUtils.hasText(cleaned)
                || containsAny(cleaned, "目前", "当前", "现在", "有哪些", "有什么", "哪些", "什么", "全部", "所有")) {
            return null;
        }
        return cleaned;
    }

    private Long extractExplicitCandidateId(String userMessage, int candidateSize) {
        if (!StringUtils.hasText(userMessage)) {
            return null;
        }
        Matcher explicitIdMatcher = EXPLICIT_CANDIDATE_ID.matcher(userMessage);
        if (explicitIdMatcher.find()) {
            return AssistantToolSupport.readPracticeId(explicitIdMatcher.group(1));
        }

        String trimmed = userMessage.trim();
        if (!trimmed.matches("^\\d+$")) {
            return null;
        }
        long numericValue = AssistantToolSupport.readPracticeId(trimmed);
        return numericValue == 0 || numericValue > candidateSize ? numericValue : null;
    }

    private boolean matchesCandidateSelection(
            AssistantMaterialCandidate candidate,
            String normalizedMessage,
            String cleanedMessage
    ) {
        if (candidate == null) {
            return false;
        }
        String normalizedTitle = normalize(candidate.getTitle());
        if (StringUtils.hasText(normalizedMessage) && normalizedTitle.contains(normalizedMessage)) {
            return true;
        }
        if (StringUtils.hasText(cleanedMessage) && normalizedTitle.contains(normalize(cleanedMessage))) {
            return true;
        }
        if (candidate.getId() != null && StringUtils.hasText(normalizedMessage)) {
            String candidateIdToken = "#" + candidate.getId();
            if (normalize(candidateIdToken).equals(normalizedMessage)
                    || normalize(candidateIdToken).contains(normalizedMessage)
                    || normalizedMessage.contains(normalize(candidateIdToken))) {
                return true;
            }
            String combined = normalize((candidate.getTitle() == null ? "" : candidate.getTitle()) + " #" + candidate.getId());
            if (combined.contains(normalizedMessage) || normalizedMessage.contains(combined)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAllMaterialsQuery(String userMessage) {
        return containsAny(userMessage, "全部资料", "所有资料", "目前资料", "当前资料", "资料列表", "已上传资料", "上传的资料", "上传了的资料", "全部学习资料");
    }

    private String normalizeBlank(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String cleanBrowseKeywordByIntent(String keyword, boolean embeddingReadyOnly, boolean allMaterials) {
        if (!StringUtils.hasText(keyword)) {
            return null;
        }
        String cleaned = keyword.trim()
                .replaceAll("^(已上传|上传了|上传的|已经上传|已生成|已经生成|做过|已做)+", "")
                .replaceAll("(embedding|Embedding|向量化?|资料列表)+$", "")
                .replaceAll("^[的\\s]+", "")
                .replaceAll("[的\\s]+$", "")
                .trim();
        if (!StringUtils.hasText(cleaned)) {
            return null;
        }
        if (allMaterials && containsAny(cleaned, "全部", "所有", "目前", "当前")) {
            return null;
        }
        if (embeddingReadyOnly && containsAny(cleaned, "embedding", "向量", "已生成", "已经生成", "已做", "做过")) {
            return null;
        }
        return cleaned;
    }
}
