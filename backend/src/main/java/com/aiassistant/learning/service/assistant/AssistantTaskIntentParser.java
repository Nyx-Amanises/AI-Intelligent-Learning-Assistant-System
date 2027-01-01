package com.aiassistant.learning.service.assistant;

import static com.aiassistant.learning.service.assistant.AssistantIntentText.containsAny;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.fallbackOptions;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonBlank;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonNull;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.normalize;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.resolveModelName;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 把本轮任务参数应用到新任务或待确认的配置。
 *
 * <p>统一规划已经提供语义结果时，只使用其明确字段。旧版计划和离线场景保留文本解析。</p>
 */
@Component
public class AssistantTaskIntentParser {

    /** 单次出题数量上限。 */
    static final int QUESTION_LIMIT = 50;
    private static final Pattern TEMPERATURE_PATTERN = Pattern.compile(
            "(?i)(?:温度|temperature)\\s*(?:改为|改成|设为|[:：=])?\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final List<String> SUMMARY_KEYWORDS = List.of("生成总结", "生成ai总结", "帮我总结", "总结一下", "做个总结", "提纲", "大纲", "考点", "考试重点");
    private static final List<String> QUESTION_KEYWORDS = List.of("生成题", "生成练习题", "出题", "来一套题", "生成题集", "单选题", "多选题", "多项选择题", "判断题", "简答题");
    private static final List<Pattern> SUMMARY_INTENT_PATTERNS = List.of(
            Pattern.compile("(?:生成|做|整理|输出|写|给我|来一份|再来一份|重新生成).{0,8}(?:总结|提纲|大纲|考点|考试重点)"),
            Pattern.compile("(?:总结|提纲|大纲|考点|考试重点).{0,6}(?:给我|生成|输出|整理|写一份|来一份|再来一份|重新生成)"),
            Pattern.compile("(?:帮我总结一下|帮我做个总结|总结成提纲|做成提纲)")
    );
    /** 识别出题意图的正则。 */
    private static final List<Pattern> QUESTION_INTENT_PATTERNS = List.of(
            Pattern.compile("(?:生成|出|来|给我|做|整理|再来).{0,8}(?:题|题目|练习题|题集|试题|卷子)"),
            Pattern.compile("(?:单选题|单选|多选题|多选|多项选择题|多项选择|选择题|判断题|判断|简答题|简答)\\s*[0-9一二两三四五六七八九十百]+\\s*(?:道|个)?"),
            Pattern.compile("[0-9一二两三四五六七八九十百]+\\s*(?:道|个)?\\s*(?:单选题|单选|多选题|多选|多项选择题|多项选择|选择题|判断题|判断|简答题|简答)")
    );

    private final AssistantMaterialIntentParser materials = new AssistantMaterialIntentParser();
    private final AssistantBrowseIntentParser browse = new AssistantBrowseIntentParser(materials);
    private final AssistantQuestionConfigParser questions = new AssistantQuestionConfigParser();

    /**
     * 判断用户是否像是在请求生成总结。
     */
    public boolean looksLikeSummaryRequest(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return matchesAny(userMessage.trim(), SUMMARY_INTENT_PATTERNS);
    }

    /**
     * 判断用户是否像是在请求生成题目。
     */
    public boolean looksLikeQuestionRequest(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return matchesAny(userMessage.trim(), QUESTION_INTENT_PATTERNS);
    }

    /**
     * 从用户消息中解析请求的任务类型。
     */
    public List<String> resolveRequestedTaskTypes(String userMessage) {
        return resolveRequestedTaskTypes(userMessage, null);
    }

    /**
     * 结合结构化意图和规则解析请求的任务类型。
     */
    public List<String> resolveRequestedTaskTypes(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null
                && structuredIntent.getRequestedTaskTypes() != null
                && !structuredIntent.getRequestedTaskTypes().isEmpty()) {
            return structuredIntent.getRequestedTaskTypes().stream()
                    .filter(StringUtils::hasText)
                    .map(value -> value.trim().toUpperCase(Locale.ROOT))
                    .filter(value -> "SUMMARY".equals(value) || "QUESTION_GENERATE".equals(value))
                    .distinct()
                    .toList();
        }
        if (semantic(structuredIntent) || !StringUtils.hasText(userMessage)) {
            return List.of();
        }
        String affirmative = fallbackOptions(userMessage, structuredIntent);
        boolean summaryIntent = looksLikeSummaryRequest(affirmative);
        boolean questionIntent = looksLikeQuestionRequest(affirmative);
        if (!summaryIntent && !questionIntent) {
            return List.of();
        }
        if (summaryIntent && questionIntent) {
            int summaryIndex = earliestIndex(userMessage, SUMMARY_KEYWORDS);
            int questionIndex = earliestIndex(userMessage, QUESTION_KEYWORDS);
            if (summaryIndex >= 0 && (questionIndex < 0 || summaryIndex <= questionIndex)) {
                return List.of("SUMMARY", "QUESTION_GENERATE");
            }
            return List.of("QUESTION_GENERATE", "SUMMARY");
        }
        return summaryIntent ? List.of("SUMMARY") : List.of("QUESTION_GENERATE");
    }

    /**
     * 解析总结任务参数。
     */
    public SummaryTaskOptions parseSummaryRequest(String userMessage, String fallbackModelName) {
        return parseSummaryRequest(userMessage, fallbackModelName, null);
    }

    /**
     * 结合结构化意图解析总结任务参数。
     */
    public SummaryTaskOptions parseSummaryRequest(
            String userMessage,
            String fallbackModelName,
            AssistantStructuredIntent structuredIntent
    ) {
        SummaryTaskOptions changes = summaryChanges(userMessage, structuredIntent);
        return new SummaryTaskOptions(
                firstNonBlank(changes.modelName(), fallbackModelName),
                firstNonBlank(changes.summaryType(), "STANDARD"),
                firstNonNull(changes.saveAsNote(), true),
                firstNonNull(changes.temperature(), 0.7)
        );
    }

    static boolean semantic(AssistantStructuredIntent intent) {
        return AssistantIntentText.semantic(intent);
    }

    /** null 表示未说，保留旧值。仅新建任务时才补默认值。 */
    SummaryTaskOptions summaryChanges(String message, AssistantStructuredIntent intent) {
        String text = fallbackOptions(message, intent);
        String type = intent == null ? null : intent.getSummaryType();
        Boolean save = intent == null ? null : intent.getSaveAsNote();
        String model = intent == null ? null : intent.getTaskModelName();
        Double temperature = intent == null ? null : intent.getTemperature();
        if (type == null) type = detectSummaryType(text);
        if (save == null && !semantic(intent)) {
            if (containsAny(message, "不保存", "不要保存", "先别保存", "仅生成", "只生成", "不存笔记", "不要存笔记")) {
                save = false;
            } else if (containsAny(text, "保存到笔记", "保存笔记", "存笔记")) {
                save = true;
            }
        }
        Matcher matcher = TEMPERATURE_PATTERN.matcher(text);
        if (temperature == null && matcher.find()) temperature = Double.valueOf(matcher.group(1));
        return new SummaryTaskOptions(firstNonBlank(model, resolveModelName(text, null)), type, save, temperature);
    }

    /**
     * 解析出题任务参数。
     */
    public QuestionTaskOptions parseQuestionRequest(String userMessage, String fallbackModelName) {
        return parseQuestionRequest(userMessage, fallbackModelName, null);
    }

    /**
     * 结合结构化意图解析出题任务参数，包括题量、题型分布、难度和是否需要确认。
     */
    public QuestionTaskOptions parseQuestionRequest(
            String userMessage,
            String fallbackModelName,
            AssistantStructuredIntent structuredIntent
    ) {
        return questions.parseQuestionRequest(userMessage, fallbackModelName, structuredIntent);
    }

    public static boolean declinesMaterialSearch(String message) {
        return AssistantMaterialIntentParser.declinesMaterialSearch(message);
    }

    /** 仅针对单章概览。具体概念、对比多个章节、查看目录仍由各自的工具处理。 */
    public static Integer chapterOverviewNumber(String message) {
        return AssistantMaterialIntentParser.chapterOverviewNumber(message);
    }

    public static Integer chapterNumber(String value) {
        return AssistantMaterialIntentParser.chapterNumber(value);
    }

    /** 从用户消息中提取资料查询关键词。 */
    public String extractMaterialQueryText(String userMessage) {
        return extractMaterialQueryText(userMessage, null);
    }

    /**
     * 结合结构化意图提取资料查询关键词。
     */
    public String extractMaterialQueryText(String userMessage, AssistantStructuredIntent structuredIntent) {
        return materials.extractMaterialQueryText(userMessage, structuredIntent);
    }

    /**
     * 判断是否像是在查看资料列表。
     */
    public boolean looksLikeMaterialBrowseRequest(String userMessage) {
        return looksLikeMaterialBrowseRequest(userMessage, null);
    }

    /**
     * 结合结构化意图判断是否查看资料列表。
     */
    public boolean looksLikeMaterialBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return materials.looksLikeMaterialBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 从资料列表请求中提取关键词。
     */
    public String extractMaterialBrowseKeyword(String userMessage) {
        return parseMaterialBrowseRequest(userMessage, null).keyword();
    }

    /**
     * 解析资料列表浏览参数。
     */
    public MaterialBrowseOptions parseMaterialBrowseRequest(String userMessage) {
        return parseMaterialBrowseRequest(userMessage, null);
    }

    /**
     * 结合结构化意图解析资料列表浏览参数。
     */
    public MaterialBrowseOptions parseMaterialBrowseRequest(
            String userMessage,
            AssistantStructuredIntent structuredIntent
    ) {
        return materials.parseMaterialBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 判断是否像是在查看任务列表。
     */
    public boolean looksLikeTaskListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.looksLikeTaskListRequest(userMessage, structuredIntent);
    }

    /**
     * 解析任务列表过滤条件。
     */
    public TaskBrowseOptions parseTaskBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.parseTaskBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 判断是否像是在查看题集列表。
     */
    public boolean looksLikeQuestionSetListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.looksLikeQuestionSetListRequest(userMessage, structuredIntent);
    }

    /**
     * 解析题集列表过滤条件。
     */
    public QuestionSetBrowseOptions parseQuestionSetBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.parseQuestionSetBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 判断是否像是在查看资料章节或目录。
     */
    public boolean looksLikeChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.looksLikeChapterBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 解析章节浏览参数。
     */
    public ChapterBrowseOptions parseChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        return browse.parseChapterBrowseRequest(userMessage, structuredIntent);
    }

    /**
     * 从用户回复中解析候选资料选择。
     */
    public Long resolveMaterialCandidateSelection(String userMessage, List<AssistantMaterialCandidate> candidates) {
        return resolveMaterialCandidateSelection(userMessage, candidates, null);
    }

    /**
     * 结合结构化意图解析候选资料选择。
     */
    public Long resolveMaterialCandidateSelection(
            String userMessage,
            List<AssistantMaterialCandidate> candidates,
            AssistantStructuredIntent structuredIntent
    ) {
        return materials.resolveMaterialCandidateSelection(userMessage, candidates, structuredIntent);
    }

    /**
     * 解析用户对出题配置追问的回复。
     */
    public QuestionConfigResolution resolveQuestionConfigReply(String userMessage, AssistantPlannedTask pendingTask) {
        return resolveQuestionConfigReply(userMessage, pendingTask, null);
    }

    /**
     * 结合结构化意图解析出题配置回复。
     */
    public QuestionConfigResolution resolveQuestionConfigReply(
            String userMessage,
            AssistantPlannedTask pendingTask,
            AssistantStructuredIntent structuredIntent
    ) {
        return questions.resolveQuestionConfigReply(userMessage, pendingTask, structuredIntent);
    }

    /**
     * 判断用户是否表达“默认就行”。
     */
    public boolean isDefaultChoice(String userMessage) {
        return AssistantIntentText.isDefaultChoice(userMessage);
    }

    /**
     * 判断是否像是在回复出题配置。
     */
    public boolean looksLikeQuestionConfigReply(String userMessage) {
        return questions.looksLikeQuestionConfigReply(userMessage);
    }

    /**
     * 判断消息是否来自阅读界面的划词引用提问（已附带选文正文与出处）。
     */
    public boolean isReadingSelectionQuestion(String userMessage) {
        return materials.isReadingSelectionQuestion(userMessage);
    }

    /**
     * 判断用户是否在质疑资料定位结果。
     */
    public boolean looksLikeMaterialAmbiguityChallenge(String userMessage) {
        return materials.looksLikeMaterialAmbiguityChallenge(userMessage);
    }

    /**
     * 构造出题配置追问文案。
     */
    public String buildQuestionConfigPrompt(AssistantPlannedTask questionTask) {
        return questions.buildQuestionConfigPrompt(questionTask);
    }

    public boolean hasExplicitKnowledgePointScope(String text, AssistantStructuredIntent structuredIntent) {
        return questions.hasExplicitKnowledgePointScope(text, structuredIntent);
    }

    private boolean matchesAny(String text, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    private int earliestIndex(String text, List<String> keywords) {
        String normalized = normalize(text);
        return keywords.stream()
                .map(keyword -> normalized.indexOf(normalize(keyword)))
                .filter(index -> index >= 0)
                .min(Comparator.naturalOrder())
                .orElse(-1);
    }

    private String detectSummaryType(String text) {
        if (containsAny(text, "提纲", "大纲", "outline", "结构化梳理")) {
            return "OUTLINE";
        }
        if (containsAny(text, "考点", "考试重点", "期末重点", "复习重点")) {
            return "EXAM";
        }
        return containsAny(text, "标准总结", "标准摘要", "standard") ? "STANDARD" : null;
    }

    /**
     * 总结任务解析结果。
     */
    public record SummaryTaskOptions(
            String modelName,
            String summaryType,
            Boolean saveAsNote,
            Double temperature
    ) {
    }

    /**
     * 出题任务解析结果。
     */
    public record QuestionTaskOptions(
            String modelName,
            Integer questionCount,
            Integer singleCount,
            Integer multipleCount,
            Integer judgeCount,
            Integer shortAnswerCount,
            Integer difficultyLevel,
            List<String> knowledgePoints,
            String adjustmentNote,
            boolean requiresQuestionTypeConfirmation,
            boolean explicitQuestionCount,
            boolean explicitDistribution
    ) {
    }

    /**
     * 出题配置追问解析结果。
     */
    public record QuestionConfigResolution(
            boolean resolved,
            AssistantPlannedTask task,
            String promptText
    ) {
    }

    /**
     * 资料浏览参数。
     */
    public record MaterialBrowseOptions(
            String keyword,
            boolean embeddingReadyOnly,
            boolean allMaterials
    ) {
    }

    /**
     * 任务浏览参数。
     */
    public record TaskBrowseOptions(
            String taskTypeFilter,
            String taskStatusFilter,
            boolean latestOnly
    ) {
    }

    /**
     * 题集浏览参数。
     */
    public record QuestionSetBrowseOptions(
            String keyword,
            String status,
            Integer difficultyLevel,
            boolean currentMaterialOnly
    ) {
    }

    /**
     * 章节浏览参数。
     */
    public record ChapterBrowseOptions(
            String keyword,
            boolean outlineOnly
    ) {
    }
}
