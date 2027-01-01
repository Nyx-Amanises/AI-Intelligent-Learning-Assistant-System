package com.aiassistant.learning.service.assistant;

import static com.aiassistant.learning.service.assistant.AssistantIntentText.KNOWLEDGE_LABEL_PATTERN;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.KNOWLEDGE_SCOPE_PATTERN;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.containsAny;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.detectDifficultyLevel;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.fallbackOptions;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonBlank;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonNull;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.isDefaultChoice;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.parseFlexibleInt;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.resolveModelName;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.semantic;
import static com.aiassistant.learning.service.assistant.AssistantQuestionDistribution.buildExclusiveQuestionTypeDistribution;
import static com.aiassistant.learning.service.assistant.AssistantQuestionDistribution.defaultWeights;
import static com.aiassistant.learning.service.assistant.AssistantQuestionDistribution.distributeByWeights;
import static com.aiassistant.learning.service.assistant.AssistantQuestionDistribution.distributeMissingQuestionTypes;
import static com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.QUESTION_LIMIT;

import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.QuestionConfigResolution;
import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.QuestionTaskOptions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/** 初次出题和待确认任务的修改共用字段提取，未明确提供的配置仅在新建时补默认值。 */
final class AssistantQuestionConfigParser {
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
    private static final List<Pattern> SINGLE_COUNTS = countPatterns("单选题", "单选", "选择题");
    private static final List<Pattern> MULTIPLE_COUNTS = countPatterns("多选题", "多选", "多项选择题", "多项选择");
    private static final List<Pattern> JUDGE_COUNTS = countPatterns("判断题", "判断");
    private static final List<Pattern> SHORT_ANSWER_COUNTS = countPatterns("简答题", "简答");
    private static final Pattern MULTIPLE_ALIAS = Pattern.compile("多项选择题|多项选择|多选题|多选");

    private QuestionChanges questionChanges(String message, AssistantStructuredIntent intent) {
        String text = fallbackOptions(message, intent);
        AssistantStructuredIntent fields = intent == null ? AssistantStructuredIntent.empty() : intent;
        return new QuestionChanges(
                firstNonNull(fields.getQuestionCount(), extractTotalQuestionCount(text)),
                firstNonNull(fields.getSingleCount(), extractSingleCount(text)),
                firstNonNull(fields.getMultipleCount(), extractTypedCount(text, MULTIPLE_COUNTS)),
                firstNonNull(fields.getJudgeCount(), extractTypedCount(text, JUDGE_COUNTS)),
                firstNonNull(fields.getShortAnswerCount(), extractTypedCount(text, SHORT_ANSWER_COUNTS)),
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
     * 结合结构化意图解析出题任务参数，包括题量、题型分布、难度和是否需要确认。
     */
    QuestionTaskOptions parseQuestionRequest(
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
        int[] counts;
        if (!explicitDistribution) {
            counts = distributeByWeights(questionCount, defaultWeights());
        } else if (exclusiveQuestionType != null && !singleSpecified && !multipleSpecified && !judgeSpecified && !shortAnswerSpecified) {
            counts = buildExclusiveQuestionTypeDistribution(questionCount, exclusiveQuestionType);
        } else {
            counts = new int[]{
                    requestedSingle == null ? 0 : Math.max(0, requestedSingle),
                    requestedMultiple == null ? 0 : Math.max(0, requestedMultiple),
                    requestedJudge == null ? 0 : Math.max(0, requestedJudge),
                    requestedShortAnswer == null ? 0 : Math.max(0, requestedShortAnswer)
            };
            int currentTotal = Arrays.stream(counts).sum();
            if (explicitQuestionCount && requestedTotal > currentTotal) {
                int[] remainder = distributeMissingQuestionTypes(
                        requestedTotal - currentTotal,
                        singleSpecified,
                        multipleSpecified,
                        judgeSpecified,
                        shortAnswerSpecified
                );
                for (int i = 0; i < counts.length; i++) counts[i] += remainder[i];
            }
            questionCount = explicitQuestionCount ? Math.max(currentTotal, requestedTotal) : currentTotal;
            if (Arrays.stream(counts).sum() <= 0) {
                counts = distributeByWeights(questionCount, defaultWeights());
            }
        }

        String adjustmentNote = null;
        if (questionCount > QUESTION_LIMIT) {
            counts = distributeByWeights(QUESTION_LIMIT, counts);
            questionCount = QUESTION_LIMIT;
            adjustmentNote = "系统当前单次最多支持 50 道题，预览已按上限调整。";
        }

        boolean requiresQuestionTypeConfirmation = !changes.defaultChoice() && !explicitDistribution;
        return new QuestionTaskOptions(
                firstNonBlank(changes.model(), fallbackModelName),
                questionCount,
                counts[0],
                counts[1],
                counts[2],
                counts[3],
                firstNonNull(changes.difficulty(), 3),
                changes.points(),
                adjustmentNote,
                requiresQuestionTypeConfirmation,
                explicitQuestionCount,
                explicitDistribution
        );
    }

    /**
     * 结合结构化意图解析出题配置回复。
     */
    QuestionConfigResolution resolveQuestionConfigReply(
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
            total = Arrays.stream(counts).sum();
        } else {
            if (specifiedTotal > total) return inconsistentDistribution(task);
            int[] weights = complete ? previous : defaultWeights();
            for (int i = 0; i < counts.length; i++) {
                if (requested[i] != null) weights[i] = 0;
            }
            if (total > specifiedTotal && Arrays.stream(weights).sum() == 0) {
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
     * 判断是否像是在回复出题配置。
     */
    boolean looksLikeQuestionConfigReply(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return isDefaultChoice(text)
                || extractTotalQuestionCount(text) != null
                || extractSingleCount(text) != null
                || extractTypedCount(text, MULTIPLE_COUNTS) != null
                || extractTypedCount(text, JUDGE_COUNTS) != null
                || extractTypedCount(text, SHORT_ANSWER_COUNTS) != null
                || detectExclusiveQuestionType(text) != null
                || hasExplicitKnowledgePointScope(text, null)
                || containsAny(text, "题型", "题量", "数量");
    }

    /**
     * 构造出题配置追问文案。
     */
    String buildQuestionConfigPrompt(AssistantPlannedTask questionTask) {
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

    private static List<Pattern> countPatterns(String... aliases) {
        // 保持别名优先级，每个别名先匹配“单选 3 道”，再匹配“3 道单选”。
        List<Pattern> patterns = new ArrayList<>();
        for (String alias : aliases) {
            patterns.add(Pattern.compile(Pattern.quote(alias) + "\\s*([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?"));
            patterns.add(Pattern.compile("([0-9一二两三四五六七八九十百]+)\\s*(?:道|个)?\\s*" + Pattern.quote(alias)));
        }
        return List.copyOf(patterns);
    }

    private Integer extractTypedCount(String text, List<Pattern> patterns) {
        if (!StringUtils.hasText(text)) return null;
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) return parseFlexibleInt(matcher.group(1));
        }
        return null;
    }

    private Integer extractSingleCount(String text) {
        // “多项选择题”含“选择题”，先移除多选别名，避免同一个数字同时计入两种题型。
        String singleText = text == null ? "" : MULTIPLE_ALIAS.matcher(text).replaceAll("_MULTIPLE_");
        return extractTypedCount(singleText, SINGLE_COUNTS);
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
        return Arrays.stream(scope.split("[、,，;；]|\\s+和\\s+"))
                .map(value -> value.strip().replaceAll("^[\\\"“‘《]+|[\\\"”’》]+$", "").strip())
                .distinct()
                .toList();
    }

    boolean hasExplicitKnowledgePointScope(String text, AssistantStructuredIntent structuredIntent) {
        return resolveKnowledgePoints(text, structuredIntent) != null;
    }
}
