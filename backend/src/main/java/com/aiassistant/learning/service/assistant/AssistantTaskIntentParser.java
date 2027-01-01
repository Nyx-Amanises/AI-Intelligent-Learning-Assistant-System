package com.aiassistant.learning.service.assistant;

import java.util.ArrayList;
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
    /** 从用户消息中提取模型名。 */
    private static final Pattern MODEL_PATTERN = Pattern.compile(
            "(?:用|使用|模型(?:名称)?|model)\\s*(?:改为|改成|换成|设为|[:：=])?\\s*([A-Za-z0-9][A-Za-z0-9._:/-]*)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TEMPERATURE_PATTERN = Pattern.compile(
            "(?i)(?:温度|temperature)\\s*(?:改为|改成|设为|[:：=])?\\s*(-?\\d+(?:\\.\\d+)?)");
    /** 识别总题量的常见表达。 */
    private static final List<Pattern> TOTAL_QUESTION_PATTERNS = List.of(
            Pattern.compile("(?:共|总共|一共|合计|总计)\\s*([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?(?:\\s*(?:题|题目|练习题|试题|题集))?"),
            Pattern.compile("(?:来|给我|出|生成|做)\\s*([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?\\s*(?:题|题目|练习题|试题|题集)"),
            Pattern.compile("([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?\\s*(?:题|题目|练习题|试题|题集)")
    );
    /** 识别“来 10 道”这类命令式题量表达。 */
    private static final Pattern COMMAND_TOTAL_QUESTION_PATTERN = Pattern.compile(
            "(?:来|给我|出|生成|做)\\s*([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)"
    );
    /** 识别难度等级。 */
    private static final Pattern DIFFICULTY_PATTERN = Pattern.compile("难度\\s*(?:改为|改成|设为|[:：=])?\\s*([1-5])(?!\\d)");
    /** 只解析明确的知识点范围语法，不从普通问题或资料标题推断。 */
    private static final Pattern KNOWLEDGE_SCOPE_PATTERN = Pattern.compile(
            "(?:围绕|针对|按|关于)\\s*([^。！？\\n]{1,240}?)\\s*(?:这些|这几个|的)?知识点(?=\\s*(?:出|生成|练习)|\\s*[,，。;；！!？?]|$)"
    );
    private static final Pattern KNOWLEDGE_LABEL_PATTERN = Pattern.compile(
            "知识点\\s*[:：]\\s*(.+?)(?=[。！？\\n]|[,，;；]\\s*(?:出|生成|共|总|单选|多选|判断|简答|难度)|$)"
    );
    /** 识别《资料标题》这种书名号里的标题。 */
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
    private static final List<String> DEFAULT_CHOICE_KEYWORDS = List.of("默认", "都行", "你定", "按默认", "默认就行", "都可以");
    private static final List<String> MATERIAL_BROWSE_KEYWORDS = List.of(
            "有哪些资料", "有什么资料", "哪些资料", "资料列表", "我的资料", "当前资料", "目前资料", "所有资料", "全部资料", "先列一下资料",
            "上传的资料", "已上传资料", "上传了的资料", "全部学习资料"
    );
    private static final List<String> SUMMARY_KEYWORDS = List.of("生成总结", "生成ai总结", "帮我总结", "总结一下", "做个总结", "提纲", "大纲", "考点", "考试重点");
    private static final List<String> QUESTION_KEYWORDS = List.of("生成题", "生成练习题", "出题", "来一套题", "生成题集", "单选题", "多选题", "多项选择题", "判断题", "简答题");
    private static final List<String> TASK_LIST_KEYWORDS = List.of(
            "任务列表", "全部任务", "所有任务", "最近任务", "最新任务", "任务记录", "有哪些任务", "什么任务", "失败任务", "处理中任务", "等待中的任务"
    );
    private static final List<String> QUESTION_SET_LIST_KEYWORDS = List.of(
            "题集列表", "全部题集", "所有题集", "最近题集", "最新题集", "有哪些题集", "什么题集", "题单列表", "练习题集"
    );
    private static final List<String> CHAPTER_KEYWORDS = List.of(
            "章节", "目录", "大纲", "章", "节", "知识目录", "章节目录", "章节结构"
    );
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
        return intent != null && Boolean.TRUE.equals(intent.getSemanticPlan());
    }

    /** 离线时只读肯定的配置片段。被否定的类型、数量和默认配置不应重新混入。 */
    private String fallbackOptions(String message, AssistantStructuredIntent intent) {
        if (semantic(intent) || !StringUtils.hasText(message)) return "";
        StringBuilder options = new StringBuilder();
        for (String part : message.split("[，,。；;！!\\n]|(?<!模型|温度)(?=改成|改为|换成)")) {
            if (!containsAny(part, "不要", "不用", "不想", "不是", "不出", "别出", "别用", "别选", "别给", "别做", "别生成", "取消")) {
                options.append(part).append('，');
            }
        }
        return options.toString();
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

    private QuestionChanges questionChanges(String message, AssistantStructuredIntent intent) {
        String text = fallbackOptions(message, intent);
        AssistantStructuredIntent fields = intent == null ? AssistantStructuredIntent.empty() : intent;
        return new QuestionChanges(
                firstNonNull(fields.getQuestionCount(), extractTotalQuestionCount(text)),
                firstNonNull(fields.getSingleCount(), extractSingleCount(text)),
                firstNonNull(fields.getMultipleCount(), extractTypedCount(text, "多选题", "多选", "多项选择题", "多项选择")),
                firstNonNull(fields.getJudgeCount(), extractTypedCount(text, "判断题", "判断")),
                firstNonNull(fields.getShortAnswerCount(), extractTypedCount(text, "简答题", "简答")),
                firstNonBlank(fields.getExclusiveQuestionType(), detectExclusiveQuestionType(text)),
                firstNonNull(fields.getDifficultyLevel(), detectDifficultyLevel(text)),
                resolveKnowledgePoints(semantic(intent) ? "" : message, intent),
                firstNonBlank(fields.getQuestionModelName(), resolveModelName(text, null)),
                firstNonNull(fields.getDefaultChoice(), isDefaultChoice(text)));
    }

    private record QuestionChanges(Integer total, Integer single, Integer multiple, Integer judge, Integer shortAnswer,
                                   String exclusive, Integer difficulty, List<String> points, String model,
                                   boolean defaultChoice) {
        boolean hasDistribution() {
            return single != null || multiple != null || judge != null || shortAnswer != null || exclusive != null;
        }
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
        QuestionChanges changes = questionChanges(userMessage, structuredIntent);
        Integer requestedTotal = changes.total();
        Integer requestedSingle = changes.single();
        Integer requestedMultiple = changes.multiple();
        Integer requestedJudge = changes.judge();
        Integer requestedShortAnswer = changes.shortAnswer();
        String exclusiveQuestionType = changes.exclusive();

        boolean singleSpecified = requestedSingle != null;
        boolean multipleSpecified = requestedMultiple != null;
        boolean judgeSpecified = requestedJudge != null;
        boolean shortAnswerSpecified = requestedShortAnswer != null;
        boolean explicitDistribution = changes.hasDistribution();
        boolean explicitQuestionCount = requestedTotal != null;

        int questionCount = explicitQuestionCount ? Math.max(1, requestedTotal) : 5;
        int singleCount;
        int multipleCount;
        int judgeCount;
        int shortAnswerCount;

        if (!explicitDistribution) {
            int[] defaults = distributeByWeights(questionCount, new int[]{3, 0, 1, 1});
            singleCount = defaults[0];
            multipleCount = defaults[1];
            judgeCount = defaults[2];
            shortAnswerCount = defaults[3];
        } else if (exclusiveQuestionType != null && !singleSpecified && !multipleSpecified && !judgeSpecified && !shortAnswerSpecified) {
            int[] exclusiveDistribution = buildExclusiveQuestionTypeDistribution(questionCount, exclusiveQuestionType);
            singleCount = exclusiveDistribution[0];
            multipleCount = exclusiveDistribution[1];
            judgeCount = exclusiveDistribution[2];
            shortAnswerCount = exclusiveDistribution[3];
        } else {
            singleCount = requestedSingle == null ? 0 : Math.max(0, requestedSingle);
            multipleCount = requestedMultiple == null ? 0 : Math.max(0, requestedMultiple);
            judgeCount = requestedJudge == null ? 0 : Math.max(0, requestedJudge);
            shortAnswerCount = requestedShortAnswer == null ? 0 : Math.max(0, requestedShortAnswer);
            int currentTotal = singleCount + multipleCount + judgeCount + shortAnswerCount;
            if (explicitQuestionCount && requestedTotal > currentTotal) {
                int[] remainder = distributeMissingQuestionTypes(
                        requestedTotal - currentTotal,
                        singleSpecified,
                        multipleSpecified,
                        judgeSpecified,
                        shortAnswerSpecified
                );
                singleCount += remainder[0];
                multipleCount += remainder[1];
                judgeCount += remainder[2];
                shortAnswerCount += remainder[3];
            }
            questionCount = Math.max(currentTotal, explicitQuestionCount ? requestedTotal : currentTotal);
            if (singleCount + multipleCount + judgeCount + shortAnswerCount <= 0) {
                int[] defaults = distributeByWeights(questionCount, new int[]{3, 0, 1, 1});
                singleCount = defaults[0];
                multipleCount = defaults[1];
                judgeCount = defaults[2];
                shortAnswerCount = defaults[3];
            }
        }

        String adjustmentNote = null;
        if (questionCount > QUESTION_LIMIT) {
            int[] scaled = distributeByWeights(QUESTION_LIMIT, new int[]{singleCount, multipleCount, judgeCount, shortAnswerCount});
            singleCount = scaled[0];
            multipleCount = scaled[1];
            judgeCount = scaled[2];
            shortAnswerCount = scaled[3];
            questionCount = QUESTION_LIMIT;
            adjustmentNote = "系统当前单次最多支持 50 道题，预览已按上限调整。";
        }

        boolean requiresQuestionTypeConfirmation = !changes.defaultChoice() && !explicitDistribution;
        return new QuestionTaskOptions(
                firstNonBlank(changes.model(), fallbackModelName),
                questionCount,
                singleCount,
                multipleCount,
                judgeCount,
                shortAnswerCount,
                firstNonNull(changes.difficulty(), 3),
                changes.points(),
                adjustmentNote,
                requiresQuestionTypeConfirmation,
                explicitQuestionCount,
                explicitDistribution
        );
    }

    public static boolean declinesMaterialSearch(String message) {
        if (!StringUtils.hasText(message)) return false;
        // 阅读器选文也可能包含指令，用户的问题在引文之前。
        String request = message.split("引用原文[：:]", 2)[0];
        return NO_MATERIAL_SEARCH.matcher(request.replaceAll("\\s+", "")).find();
    }

    /** 仅针对单章概览。具体概念、对比多个章节、查看目录仍由各自的工具处理。 */
    public static Integer chapterOverviewNumber(String message) {
        if (!StringUtils.hasText(message) || message.contains("引用原文")) return null;
        Matcher overview = CHAPTER_OVERVIEW.matcher(message);
        if (!overview.find()) return null;
        Matcher references = CHAPTER_REF_PATTERN.matcher(message);
        if (references.find() && references.find()) return null;
        return chapterNumber(overview.group(1));
    }

    public static Integer chapterNumber(String value) {
        return StringUtils.hasText(value) && value.matches("[0-9一二两三四五六七八九十百零]{1,6}") ? parseFlexibleInt(value) : null;
    }

    /** 从用户消息中提取资料查询关键词。 */
    public String extractMaterialQueryText(String userMessage) {
        return extractMaterialQueryText(userMessage, null);
    }

    /**
     * 结合结构化意图提取资料查询关键词。
     */
    public String extractMaterialQueryText(String userMessage, AssistantStructuredIntent structuredIntent) {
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
     * 判断是否像是在查看资料列表。
     */
    public boolean looksLikeMaterialBrowseRequest(String userMessage) {
        return looksLikeMaterialBrowseRequest(userMessage, null);
    }

    /**
     * 结合结构化意图判断是否查看资料列表。
     */
    public boolean looksLikeMaterialBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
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
        boolean allMaterials = containsAny(
                text,
                "全部资料", "所有资料", "目前资料", "当前资料", "资料列表", "已上传资料", "上传的资料", "上传了的资料", "全部学习资料"
        );

        String resolved = extractMaterialQueryText(userMessage);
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
     * 判断是否像是在查看任务列表。
     */
    public boolean looksLikeTaskListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getTaskList())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, TASK_LIST_KEYWORDS.toArray(String[]::new))
                || (containsAny(text, "任务")
                && containsAny(text, "列表", "全部", "所有", "最近", "最新", "有哪些", "什么", "失败", "处理中", "等待"));
    }

    /**
     * 解析任务列表过滤条件。
     */
    public TaskBrowseOptions parseTaskBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new TaskBrowseOptions(structuredIntent.getTaskTypeFilter(), structuredIntent.getTaskStatusFilter(),
                    containsAny(text, "最近", "最新", "刚刚", "当前"));
        }
        String taskTypeFilter = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getTaskTypeFilter(),
                detectTaskTypeFilter(text)
        );
        String taskStatusFilter = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getTaskStatusFilter(),
                detectTaskStatusFilter(text)
        );
        boolean latestOnly = containsAny(text, "最近", "最新", "刚刚", "当前");
        return new TaskBrowseOptions(taskTypeFilter, taskStatusFilter, latestOnly);
    }

    /**
     * 判断是否像是在查看题集列表。
     */
    public boolean looksLikeQuestionSetListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getQuestionSetList())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, QUESTION_SET_LIST_KEYWORDS.toArray(String[]::new))
                || (containsAny(text, "题集", "题单")
                && containsAny(text, "列表", "全部", "所有", "最近", "最新", "有哪些", "什么", "查看"));
    }

    /**
     * 解析题集列表过滤条件。
     */
    public QuestionSetBrowseOptions parseQuestionSetBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new QuestionSetBrowseOptions(structuredIntent.getQuestionSetKeyword(), structuredIntent.getQuestionSetStatus(),
                    structuredIntent.getQuestionSetDifficultyLevel(), Boolean.TRUE.equals(structuredIntent.getCurrentMaterialOnly()));
        }
        String keyword = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getQuestionSetKeyword(),
                extractQuestionSetKeyword(text)
        );
        String status = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getQuestionSetStatus(),
                detectQuestionSetStatus(text)
        );
        Integer difficultyLevel = firstNonNull(
                structuredIntent == null ? null : structuredIntent.getQuestionSetDifficultyLevel(),
                detectDifficultyLevelFromQuestionSetRequest(text)
        );
        boolean currentMaterialOnly = containsAny(text, "当前资料", "这份资料", "该资料", "这个资料", "本资料");
        return new QuestionSetBrowseOptions(keyword, status, difficultyLevel, currentMaterialOnly);
    }

    /**
     * 判断是否像是在查看资料章节或目录。
     */
    public boolean looksLikeChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getChapterBrowse())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, "有哪些章节", "章节有哪些", "章节目录", "课程目录", "知识目录", "大纲", "目录")
                || (containsAny(text, CHAPTER_KEYWORDS.toArray(String[]::new))
                && containsAny(text, "查看", "列出", "看看", "哪些", "有什么", "目录", "结构", "内容"));
    }

    /**
     * 解析章节浏览参数。
     */
    public ChapterBrowseOptions parseChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new ChapterBrowseOptions(structuredIntent.getChapterKeyword(), !StringUtils.hasText(structuredIntent.getChapterKeyword()));
        }
        String keyword = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getChapterKeyword(),
                extractChapterKeyword(text)
        );
        boolean outlineOnly = !StringUtils.hasText(keyword)
                || containsAny(text, "全部章节", "所有章节", "章节目录", "目录", "大纲", "有哪些章节");
        return new ChapterBrowseOptions(keyword, outlineOnly);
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
        if (candidates == null || candidates.isEmpty()) return null;
        Long selected = structuredIntent == null ? null : structuredIntent.getSelectedMaterialId();
        if (selected != null) {
            // 编号必须来自当前会话的候选，非法编号也不能回退到另一份资料。
            return selected > 0 && candidates.stream().anyMatch(item -> item != null && selected.equals(item.getId()))
                    ? selected : null;
        }
        String query = cleanMaterialQueryText(structuredIntent == null ? null : structuredIntent.getMaterialQuery());
        if (StringUtils.hasText(query)) {
            List<AssistantMaterialCandidate> matches = candidates.stream()
                    .filter(candidate -> matchesCandidateSelection(candidate, normalize(query), query))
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
        if (pendingTask == null) {
            return new QuestionConfigResolution(false, null, "当前没有待补充的出题配置。");
        }
        String text = userMessage == null ? "" : userMessage.trim();
        if (!StringUtils.hasText(text)) {
            return new QuestionConfigResolution(false, null, buildQuestionConfigPrompt(pendingTask));
        }
        QuestionChanges changes = questionChanges(text, structuredIntent);
        AssistantPlannedTask task = copyQuestionTask(pendingTask);
        boolean complete = !Boolean.TRUE.equals(pendingTask.getRequiresQuestionTypeConfirmation());
        if (changes.difficulty() != null && (changes.difficulty() < 1 || changes.difficulty() > 5)) {
            return new QuestionConfigResolution(false, task, "请把出题难度设为 1 到 5 的整数。");
        }
        if (changes.points() != null) task.setKnowledgePoints(changes.points());
        if (changes.difficulty() != null) task.setDifficultyLevel(changes.difficulty());
        if (changes.model() != null) task.setModelName(changes.model());

        if (changes.total() == null && !changes.hasDistribution()) {
            boolean edited = changes.points() != null || changes.difficulty() != null || changes.model() != null;
            if (changes.defaultChoice() || (complete && edited)) {
                task.setRequiresQuestionTypeConfirmation(false);
                return new QuestionConfigResolution(true, task, null);
            }
            return new QuestionConfigResolution(false, task, buildQuestionConfigPrompt(task));
        }

        Integer[] requested = {changes.single(), changes.multiple(), changes.judge(), changes.shortAnswer()};
        int[] previous = {firstNonNull(task.getSingleCount(), 0), firstNonNull(task.getMultipleCount(), 0),
                firstNonNull(task.getJudgeCount(), 0), firstNonNull(task.getShortAnswerCount(), 0)};
        int[] counts = new int[4];
        int total = firstNonNull(changes.total(), task.getQuestionCount(), 5);
        int specifiedTotal = 0;
        for (Integer value : requested) {
            if (value == null) continue;
            if (value < 0 || value > QUESTION_LIMIT) {
                return new QuestionConfigResolution(false, task, "题型数量超出允许范围，请重新设置。");
            }
            specifiedTotal += value;
        }
        if (changes.exclusive() != null) {
            if (changes.total() == null && specifiedTotal > 0) total = specifiedTotal;
            counts = buildExclusiveQuestionTypeDistribution(total, changes.exclusive());
            for (int i = 0; i < counts.length; i++) {
                if (requested[i] != null && requested[i] != counts[i]) return inconsistentDistribution(task);
            }
        } else if (changes.total() == null) {
            // 已生成预览时，未提到的题型保留原数量；首次补题型时明确给出的组合就是全量。
            for (int i = 0; i < counts.length; i++) {
                counts[i] = firstNonNull(requested[i], complete && semantic(structuredIntent) ? previous[i] : 0);
            }
            total = java.util.Arrays.stream(counts).sum();
        } else {
            if (specifiedTotal > total) return inconsistentDistribution(task);
            int[] weights = complete ? previous : new int[]{3, 0, 1, 1};
            for (int i = 0; i < counts.length; i++) {
                if (requested[i] != null) weights[i] = 0;
            }
            if (total > specifiedTotal && java.util.Arrays.stream(weights).sum() == 0) {
                return inconsistentDistribution(task);
            }
            int[] remainder = distributeByWeights(total - specifiedTotal, weights);
            for (int i = 0; i < counts.length; i++) counts[i] = firstNonNull(requested[i], remainder[i]);
        }
        if (total < 1 || total > QUESTION_LIMIT) {
            return new QuestionConfigResolution(false, task,
                    "各题型合计 %d 道，每次可出 1 到 %d 道题，请调整题量。".formatted(total, QUESTION_LIMIT));
        }
        task.setQuestionCount(total);
        task.setSingleCount(counts[0]);
        task.setMultipleCount(counts[1]);
        task.setJudgeCount(counts[2]);
        task.setShortAnswerCount(counts[3]);
        task.setAdjustmentNote(null);
        task.setRequiresQuestionTypeConfirmation(false);
        return new QuestionConfigResolution(true, task, null);
    }

    private QuestionConfigResolution inconsistentDistribution(AssistantPlannedTask task) {
        return new QuestionConfigResolution(false, task, "题型数量与总题数或指定题型不一致，请确认每种题型的数量。");
    }

    /**
     * 判断用户是否表达“默认就行”。
     */
    public boolean isDefaultChoice(String userMessage) {
        return containsAny(userMessage, DEFAULT_CHOICE_KEYWORDS.toArray(String[]::new));
    }

    /**
     * 判断是否像是在回复出题配置。
     */
    public boolean looksLikeQuestionConfigReply(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return isDefaultChoice(text)
                || extractTotalQuestionCount(text) != null
                || extractSingleCount(text) != null
                || extractTypedCount(text, "多选题", "多选", "多项选择题", "多项选择") != null
                || extractTypedCount(text, "判断题", "判断") != null
                || extractTypedCount(text, "简答题", "简答") != null
                || detectExclusiveQuestionType(text) != null
                || hasExplicitKnowledgePointScope(text, null)
                || containsAny(text, "题型", "题量", "数量");
    }

    /**
     * 判断消息是否来自阅读界面的划词引用提问（已附带选文正文与出处）。
     */
    public boolean isReadingSelectionQuestion(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return text.contains("引用原文：") || text.contains("引用原文:") || text.startsWith("请解释下面选文");
    }

    /**
     * 判断用户是否在质疑资料定位结果。
     */
    public boolean looksLikeMaterialAmbiguityChallenge(String userMessage) {
        if (!StringUtils.hasText(userMessage) || isReadingSelectionQuestion(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        boolean mentionsMaterial = StringUtils.hasText(extractMaterialQueryText(text))
                || containsAny(text, "资料", "定位", "id", "#", "哪一份", "哪份");
        boolean hasChallengeSignal = containsAny(
                text,
                "怎么定位", "定位到", "定位错", "定位不对", "哪一份", "哪份",
                "没说", "没选", "没指定", "选错", "找错",
                "不是这份", "不是那份", "不是这个", "资料不对"
        );
        return mentionsMaterial && hasChallengeSignal;
    }

    /**
     * 构造出题配置追问文案。
     */
    public String buildQuestionConfigPrompt(AssistantPlannedTask questionTask) {
        if (questionTask == null) {
            return "出题参数还不够完整。你可以直接说例如“单选 3、多选 3、判断 2、简答 2”，或者回复“默认”。";
        }
        String scopeText = questionTask.getKnowledgePoints() == null || questionTask.getKnowledgePoints().isEmpty()
                ? "" : "出题知识点：" + String.join("、", questionTask.getKnowledgePoints()) + "。";
        return scopeText + "题型数量我还需要你确认一下。你可以直接说例如“单选 3、多选 3、判断 2、简答 2”，"
                + "或者回复“默认”，我就按单选 %s、多选 %s、判断 %s、简答 %s 来出。".formatted(
                questionTask.getSingleCount(),
                questionTask.getMultipleCount() == null ? 0 : questionTask.getMultipleCount(),
                questionTask.getJudgeCount(),
                questionTask.getShortAnswerCount()
        );
    }

    private AssistantPlannedTask copyQuestionTask(AssistantPlannedTask source) {
        return AssistantPlannedTask.builder()
                .taskType(source.getTaskType())
                .modelName(source.getModelName())
                .questionCount(source.getQuestionCount())
                .singleCount(source.getSingleCount())
                .multipleCount(source.getMultipleCount())
                .judgeCount(source.getJudgeCount())
                .shortAnswerCount(source.getShortAnswerCount())
                .difficultyLevel(source.getDifficultyLevel())
                .knowledgePoints(source.getKnowledgePoints() == null ? null : new ArrayList<>(source.getKnowledgePoints()))
                .adjustmentNote(source.getAdjustmentNote())
                .requiresQuestionTypeConfirmation(source.getRequiresQuestionTypeConfirmation())
                .build();
    }

    private String detectExclusiveQuestionType(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (!containsAny(text, "全部", "全都", "都", "全出", "只出", "只要")) {
            return null;
        }
        if (containsAny(text, "多选题", "多选", "多项选择题", "多项选择")) {
            return "MULTIPLE";
        }
        if (containsAny(text, "单选题", "单选", "选择题")) {
            return "SINGLE";
        }
        if (containsAny(text, "判断题", "判断")) {
            return "JUDGE";
        }
        if (containsAny(text, "简答题", "简答")) {
            return "SHORT_ANSWER";
        }
        return null;
    }

    private int[] buildExclusiveQuestionTypeDistribution(int total, String exclusiveQuestionType) {
        int normalizedTotal = Math.max(1, total);
        return switch (exclusiveQuestionType) {
            case "MULTIPLE" -> new int[]{0, normalizedTotal, 0, 0};
            case "JUDGE" -> new int[]{0, 0, normalizedTotal, 0};
            case "SHORT_ANSWER" -> new int[]{0, 0, 0, normalizedTotal};
            default -> new int[]{normalizedTotal, 0, 0, 0};
        };
    }

    private String detectTaskTypeFilter(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "embedding", "向量", "向量化")) {
            return "EMBEDDING";
        }
        if (containsAny(text, "评分", "判分", "简答题评分")) {
            return "PRACTICE_REVIEW";
        }
        if (containsAny(text, "总结", "ai总结")) {
            return "SUMMARY";
        }
        if (containsAny(text, "出题", "题集", "生成题")) {
            return "QUESTION_GENERATE";
        }
        return null;
    }

    private String detectTaskStatusFilter(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "等待", "排队", "待执行")) {
            return "PENDING";
        }
        if (containsAny(text, "执行中", "处理中", "运行中")) {
            return "RUNNING";
        }
        if (containsAny(text, "已完成", "完成", "成功")) {
            return "SUCCESS";
        }
        if (containsAny(text, "失败", "报错", "错误")) {
            return "FAILED";
        }
        if (containsAny(text, "取消")) {
            return "CANCELLED";
        }
        return null;
    }

    private String detectQuestionSetStatus(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "已发布", "发布的", "可用", "可练习")) {
            return "PUBLISHED";
        }
        return null;
    }

    private Integer detectDifficultyLevelFromQuestionSetRequest(String text) {
        return detectDifficultyLevel(text);
    }

    private String extractQuestionSetKeyword(String text) {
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

    private String extractChapterKeyword(String text) {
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

    private String resolveModelName(String text, String fallbackModelName) {
        if (StringUtils.hasText(text)) {
            Matcher matcher = MODEL_PATTERN.matcher(text);
            if (matcher.find()) {
                return matcher.group(1).trim();
            }
        }
        return StringUtils.hasText(fallbackModelName) ? fallbackModelName.trim() : null;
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

    private Integer detectDifficultyLevel(String text) {
        if (StringUtils.hasText(text)) {
            Matcher matcher = DIFFICULTY_PATTERN.matcher(text);
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        }
        if (containsAny(text, "高难度", "很难", "困难", "拔高")) {
            return 5;
        }
        if (containsAny(text, "偏难", "难一点", "稍难")) {
            return 4;
        }
        if (containsAny(text, "中等", "适中")) {
            return 3;
        }
        if (containsAny(text, "偏简单", "简单一点")) {
            return 2;
        }
        if (containsAny(text, "基础", "简单", "入门")) {
            return 1;
        }
        return null;
    }

    private Integer extractTotalQuestionCount(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        for (Pattern pattern : TOTAL_QUESTION_PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                return parseFlexibleInt(matcher.group(1));
            }
        }
        Matcher commandMatcher = COMMAND_TOTAL_QUESTION_PATTERN.matcher(text);
        if (commandMatcher.find()) {
            return parseFlexibleInt(commandMatcher.group(1));
        }
        return null;
    }

    private Integer extractTypedCount(String text, String... aliases) {
        if (!StringUtils.hasText(text) || aliases == null || aliases.length == 0) {
            return null;
        }
        for (String alias : aliases) {
            Pattern leadingPattern = Pattern.compile(Pattern.quote(alias) + "\\s*([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?");
            Matcher leadingMatcher = leadingPattern.matcher(text);
            if (leadingMatcher.find()) {
                return parseFlexibleInt(leadingMatcher.group(1));
            }

            Pattern trailingPattern = Pattern.compile("([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?\\s*" + Pattern.quote(alias));
            Matcher trailingMatcher = trailingPattern.matcher(text);
            if (trailingMatcher.find()) {
                return parseFlexibleInt(trailingMatcher.group(1));
            }
        }
        return null;
    }

    private Integer extractSingleCount(String text) {
        // “多项选择题”含“选择题”，先移除多选别名，避免同一个数字同时计入两种题型。
        String singleText = text == null ? "" : text.replaceAll("多项选择题|多项选择|多选题|多选", "_MULTIPLE_");
        return extractTypedCount(singleText, "单选题", "单选", "选择题");
    }

    private List<String> resolveKnowledgePoints(String text, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && structuredIntent.getKnowledgePoints() != null) {
            return new ArrayList<>(structuredIntent.getKnowledgePoints());
        }
        if (!StringUtils.hasText(text)) return null;
        if (text.matches("(?s).*(?:(?:改为|改成|切换到|切换为)(?:按)?(?:整份|全部|全篇)资料|不限知识点|全部知识点).*")) {
            return List.of();
        }
        Matcher labelMatcher = KNOWLEDGE_LABEL_PATTERN.matcher(text);
        Matcher scopeMatcher = KNOWLEDGE_SCOPE_PATTERN.matcher(text);
        String scope = labelMatcher.find() ? labelMatcher.group(1) : scopeMatcher.find() ? scopeMatcher.group(1) : null;
        if (scope == null) return null;
        return java.util.Arrays.stream(scope.split("[、,，;；]|\\s+和\\s+"))
                .map(value -> value.strip().replaceAll("^[\\\"“‘《]+|[\\\"”’》]+$", "").strip())
                .distinct()
                .toList();
    }

    public boolean hasExplicitKnowledgePointScope(String text, AssistantStructuredIntent structuredIntent) {
        return resolveKnowledgePoints(text, structuredIntent) != null;
    }

    private static Integer parseFlexibleInt(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String normalized = rawValue.trim();
        if (normalized.chars().allMatch(Character::isDigit)) {
            try {
                return Integer.parseInt(normalized);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return parseChineseNumber(normalized);
    }

    private static Integer parseChineseNumber(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String normalized = rawValue.replace("两", "二").replace("零", "");
        if ("十".equals(normalized)) {
            return 10;
        }
        int total = 0;
        int hundredIndex = normalized.indexOf('百');
        if (hundredIndex >= 0) {
            String hundredText = normalized.substring(0, hundredIndex);
            total += resolveChineseDigit(hundredText) * 100;
            normalized = normalized.substring(hundredIndex + 1);
        }
        int tenIndex = normalized.indexOf('十');
        if (tenIndex >= 0) {
            String tenText = normalized.substring(0, tenIndex);
            total += (StringUtils.hasText(tenText) ? resolveChineseDigit(tenText) : 1) * 10;
            normalized = normalized.substring(tenIndex + 1);
        }
        if (StringUtils.hasText(normalized)) {
            total += resolveChineseDigit(normalized);
        }
        return total > 0 ? total : null;
    }

    private static int resolveChineseDigit(String digitText) {
        return switch (digitText) {
            case "一" -> 1;
            case "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            case "七" -> 7;
            case "八" -> 8;
            case "九" -> 9;
            default -> 0;
        };
    }

    private int[] distributeMissingQuestionTypes(
            int total,
            boolean singleSpecified,
            boolean multipleSpecified,
            boolean judgeSpecified,
            boolean shortAnswerSpecified
    ) {
        return distributeByWeights(total, new int[]{
                singleSpecified ? 0 : 3,
                // 只有多选题尚未指定时，将剩余题量分配给它，保留其余显式数量。
                !multipleSpecified && singleSpecified && judgeSpecified && shortAnswerSpecified ? 1 : 0,
                judgeSpecified ? 0 : 1,
                shortAnswerSpecified ? 0 : 1
        });
    }

    private int[] distributeByWeights(int total, int[] weights) {
        int[] results = new int[weights.length];
        if (total <= 0) {
            return results;
        }
        int weightSum = 0;
        for (int weight : weights) {
            weightSum += Math.max(0, weight);
        }
        if (weightSum <= 0) {
            results[0] = total;
            return results;
        }

        double[] remainders = new double[weights.length];
        int allocated = 0;
        for (int index = 0; index < weights.length; index++) {
            if (weights[index] <= 0) {
                continue;
            }
            double raw = (double) total * weights[index] / weightSum;
            results[index] = (int) Math.floor(raw);
            remainders[index] = raw - results[index];
            allocated += results[index];
        }

        int remaining = total - allocated;
        while (remaining > 0) {
            int bestIndex = pickRemainderIndex(remainders, weights);
            results[bestIndex] += 1;
            remainders[bestIndex] = 0;
            remaining--;
        }
        return results;
    }

    private int pickRemainderIndex(double[] remainders, int[] weights) {
        int bestIndex = 0;
        double bestRemainder = Double.NEGATIVE_INFINITY;
        for (int index = 0; index < remainders.length; index++) {
            if (weights[index] <= 0) {
                continue;
            }
            if (remainders[index] > bestRemainder) {
                bestRemainder = remainders[index];
                bestIndex = index;
            }
        }
        return bestIndex;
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
        return StringUtils.hasText(cleaned) ? cleaned : null;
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
        Matcher explicitIdMatcher = Pattern.compile("(?:#|id\\s*(?:为|是|=)?\\s*)(\\d+)", Pattern.CASE_INSENSITIVE)
                .matcher(userMessage);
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

    private String firstNonBlank(String... values) {
        if (values == null || values.length == 0) {
            return null;
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        if (values == null || values.length == 0) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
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

    private String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private boolean containsAny(String text, String... keywords) {
        if (!StringUtils.hasText(text) || keywords == null || keywords.length == 0) {
            return false;
        }
        String normalized = normalize(text);
        for (String keyword : keywords) {
            if (StringUtils.hasText(keyword) && normalized.contains(normalize(keyword))) {
                return true;
            }
        }
        return false;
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
