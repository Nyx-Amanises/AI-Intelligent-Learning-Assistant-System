package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 工具执行支撑：把大模型规划 / 规则规划转换成具体的工具调用并执行。
 *
 * <p>包含三部分能力：</p>
 * <ul>
 *   <li>把规划器给出的工具参数合并进结构化意图；</li>
 *   <li>根据交互模式生成规则工具计划并执行；</li>
 *   <li>执行规划器返回的工具调用列表（跳过由工作流自己管理的任务型工具）。</li>
 * </ul>
 */
@Component
public class AssistantToolExecutionSupport {

    /** 用户询问任务状态时的关键词。 */
    private static final List<String> TASK_STATUS_KEYWORDS = List.of("任务", "进度", "执行到哪", "状态");
    /** 用户询问题集详情时的关键词。 */
    private static final List<String> QUESTION_SET_KEYWORDS = List.of("题集", "这套题", "题目分布", "题型");
    private static final ObjectMapper STEP_MAPPER = new ObjectMapper();

    private final AssistantToolRegistry toolRegistry;
    private final AssistantModelPolicy modelPolicy;

    public AssistantToolExecutionSupport(AssistantToolRegistry toolRegistry, AssistantModelPolicy modelPolicy) {
        this.toolRegistry = toolRegistry;
        this.modelPolicy = modelPolicy;
    }

    /**
     * 将工具规划器给出的参数合并到结构化意图中。
     */
    public AssistantStructuredIntent mergePlanIntoStructuredIntent(
            AssistantStructuredIntent structuredIntent,
            AssistantToolPlan toolPlan
    ) {
        AssistantStructuredIntent effectiveIntent = structuredIntent == null
                ? AssistantStructuredIntent.empty()
                : structuredIntent;
        if (toolPlan == null || !toolPlan.hasUsablePlan()) {
            return effectiveIntent;
        }
        if (!StringUtils.hasText(effectiveIntent.getInteractionMode()) && StringUtils.hasText(toolPlan.getInteractionMode())) {
            effectiveIntent.setInteractionMode(toolPlan.getInteractionMode());
        }
        if (!StringUtils.hasText(effectiveIntent.getUnsupportedFeature()) && StringUtils.hasText(toolPlan.getUnsupportedFeature())) {
            effectiveIntent.setUnsupportedFeature(toolPlan.getUnsupportedFeature());
        }
        for (AssistantToolPlan.ToolCall toolCall : toolPlan.getToolCalls()) {
            mergeToolCallArguments(effectiveIntent, toolCall);
        }
        return effectiveIntent;
    }

    /**
     * 根据交互模式生成规则工具计划。
     */
    public List<PlannedTool> planTools(
            AssistantSession session,
            String userMessage,
            AssistantInteractionMode interactionMode
    ) {
        LinkedHashSet<String> toolNames = new LinkedHashSet<>();
        List<PlannedTool> plan = new ArrayList<>();
        String normalizedMessage = userMessage == null ? "" : userMessage.trim();

        if (interactionMode == AssistantInteractionMode.MATERIAL_BROWSE) {
            addPlan(plan, toolNames, "material.list", "查找个人资料库中的学习资料");
            // 只要用户不是限定“只看我的资料库”，同时搜索「找资料」公共资源库，帮用户发现更多教材与讲义。
            if (!normalizedMessage.contains("我的资料库") && !normalizedMessage.contains("个人资料库")) {
                addPlan(plan, toolNames, "study_resource.recommend", "同步检索「找资料」公共资源库中的教材与讲义");
            }
        }
        if (interactionMode == AssistantInteractionMode.TASK_BROWSE) {
            if (AssistantToolSupport.resolveTaskId(session, normalizedMessage) != null
                    && AssistantToolSupport.containsAnyIgnoreCase(normalizedMessage, TASK_STATUS_KEYWORDS)) {
                addPlan(plan, toolNames, "task.get_status", "用户正在询问任务进度");
            } else {
                addPlan(plan, toolNames, "task.list", "用户想查看任务列表或按状态筛选任务");
            }
        }
        if (interactionMode == AssistantInteractionMode.QUESTION_SET_BROWSE) {
            addPlan(plan, toolNames, "question_set.list", "用户想查看题集列表或题集筛选结果");
        }
        if (interactionMode == AssistantInteractionMode.CHAPTER_BROWSE) {
            addPlan(plan, toolNames, "material.chapter_outline", "用户想查看资料章节、目录或某一章的位置");
        }
        if (interactionMode == AssistantInteractionMode.PRACTICE_QA) {
            addPlan(plan, toolNames, "practice.detail", "当前会话绑定了练习记录");
        }
        if (interactionMode == AssistantInteractionMode.PRACTICE_BROWSE) {
            addPlan(plan, toolNames, "practice.list", "查询自己的练习记录");
        }
        if (interactionMode == AssistantInteractionMode.NOTE_ACTION) {
            addPlan(plan, toolNames, "note.personal", "检索个人笔记或将 AI 讲解写入笔记");
        }
        if (interactionMode == AssistantInteractionMode.WRONG_QUESTION_ANALYSIS) {
            addPlan(plan, toolNames, "wrong_question.analyze", "分析错题本高频错因并推荐配套课程资源");
        }
        if (interactionMode == AssistantInteractionMode.RESOURCE_RECOMMEND) {
            addPlan(plan, toolNames, "study_resource.recommend", "按薄弱知识点或主题推荐「找资料」公共资源库教材与章节");
            addPlan(plan, toolNames, "material.list", "同步核对个人资料库中已有的相关资料");
        }
        if (interactionMode == AssistantInteractionMode.RESOURCE_ACTION) {
            addPlan(plan, toolNames, "study_resource.action", "对「找资料」公共资源执行安全导入或收藏操作");
        }
        if (interactionMode == AssistantInteractionMode.CHECKIN_ACTION) {
            addPlan(plan, toolNames, "study_checkin.manage", "查询学习打卡记录或完成今日学习打卡");
        }
        if (interactionMode == AssistantInteractionMode.ANALYTICS_OVERVIEW) {
            addPlan(plan, toolNames, "learning_analytics.overview", "汇总近 7 天学习统计与薄弱知识点掌握度");
        }
        if (interactionMode == AssistantInteractionMode.APP_NAVIGATE) {
            addPlan(plan, toolNames, "app.navigate", "生成直达系统页面的安全快捷导航卡片");
        }
        if (interactionMode != AssistantInteractionMode.QUESTION_SET_BROWSE
                && AssistantToolSupport.resolveQuestionSetId(session) != null
                && AssistantToolSupport.containsAnyIgnoreCase(normalizedMessage, QUESTION_SET_KEYWORDS)) {
            addPlan(plan, toolNames, "question_set.detail", "当前会话绑定了题集");
        }
        if (AssistantToolSupport.resolveMaterialId(session) != null
                && AssistantToolSupport.containsAnyIgnoreCase(normalizedMessage, AssistantInteractionModeResolver.MATERIAL_DETAIL_KEYWORDS)) {
            addPlan(plan, toolNames, "material.detail", "用户更像在问当前资料基本信息");
        }
        return plan.stream().limit(4).toList();
    }

    /**
     * 执行规则生成的工具计划。
     */
    public List<AssistantTool.ToolExecutionResult> executeTools(
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            List<PlannedTool> plan
    ) {
        return executeTools(userId, session, userMessage, modelName, structuredIntent, plan, null, 1);
    }

    /**
     * 执行规则生成的工具计划，并向外实时推送步骤事件。
     */
    public List<AssistantTool.ToolExecutionResult> executeTools(
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            List<PlannedTool> plan,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            int round
    ) {
        List<AssistantTool.ToolExecutionResult> executions = new ArrayList<>();
        AssistantTool.ToolContext toolContext = new AssistantTool.ToolContext(
                userId,
                session,
                userMessage,
                modelName,
                structuredIntent
        );
        int index = 0;
        for (PlannedTool plannedTool : plan) {
            AssistantTool tool = toolRegistry.findTool(plannedTool.toolName());
            if (tool == null || !tool.supports(toolContext)) {
                continue;
            }
            index++;
            String stepId = "r" + round + "-" + plannedTool.toolName() + "-" + index;
            executions.add(executeResolvedTool(tool, plannedTool.toolName(), toolContext, stepListener, round, stepId));
        }
        return executions;
    }

    /**
     * 执行大模型规划器返回的工具计划。
     */
    public AssistantWorkflowResolution executePlannerToolPlan(
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            AssistantToolPlan toolPlan,
            AssistantInteractionMode interactionMode
    ) {
        return executePlannerToolPlan(userId, session, userMessage, modelName, structuredIntent, toolPlan,
                interactionMode, null, 1);
    }

    /**
     * 执行大模型规划器返回的工具计划，并向外实时推送步骤事件。
     */
    public AssistantWorkflowResolution executePlannerToolPlan(
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            AssistantToolPlan toolPlan,
            AssistantInteractionMode interactionMode,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            int round
    ) {
        if (toolPlan == null || toolPlan.getToolCalls() == null || toolPlan.getToolCalls().isEmpty()) {
            return AssistantWorkflowResolution.notHandled();
        }
        List<AssistantTool.ToolExecutionResult> executions = new ArrayList<>();
        List<Map<String, Object>> planSnapshot = new ArrayList<>();
        int index = 0;
        for (AssistantToolPlan.ToolCall toolCall : toolPlan.getToolCalls()) {
            if (toolCall == null || !StringUtils.hasText(toolCall.getToolName())) {
                continue;
            }
            if (isWorkflowManagedTool(toolCall.getToolName()) || toolCall.getToolName().startsWith("practice.")) {
                continue;
            }
            AssistantStructuredIntent toolIntent = cloneIntentWithToolCall(structuredIntent, toolCall);
            String toolMessage = resolveToolMessage(userMessage, toolCall);
            index++;
            String stepId = "r" + round + "-" + toolCall.getToolName() + "-" + index;
            AssistantTool.ToolExecutionResult execution = executeToolByName(
                    toolCall.getToolName(),
                    userId,
                    session,
                    toolMessage,
                    modelName,
                    toolIntent,
                    stepListener,
                    round,
                    stepId
            );
            if (execution == null) {
                continue;
            }
            executions.add(execution);
            planSnapshot.add(Map.of(
                    "toolName", toolCall.getToolName(),
                    "reason", StringUtils.hasText(toolCall.getReason()) ? toolCall.getReason() : "LLM 工具规划"
            ));
        }
        if (executions.isEmpty()) {
            return AssistantWorkflowResolution.notHandled();
        }
        return new AssistantWorkflowResolution(
                true,
                modelPolicy.shouldUseAiModelForMode(interactionMode),
                executions,
                null,
                planSnapshot
        );
    }

    /** 练习工具由专用路由确定，避免被资料工作流或模型直接回复提前截断。 */
    public AssistantWorkflowResolution executePracticeQuery(Long userId, AssistantSession session, String userMessage,
            String modelName, AssistantStructuredIntent intent, AssistantInteractionMode mode) {
        return executePracticeQuery(userId, session, userMessage, modelName, intent, mode, null);
    }

    public AssistantWorkflowResolution executePracticeQuery(Long userId, AssistantSession session, String userMessage,
            String modelName, AssistantStructuredIntent intent, AssistantInteractionMode mode,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener) {
        String toolName = mode == AssistantInteractionMode.PRACTICE_BROWSE ? "practice.list" : "practice.detail";
        AssistantTool.ToolExecutionResult result = executeToolByName(toolName, userId, session, userMessage, modelName,
                intent, stepListener, 1, "r1-" + toolName + "-1");
        if (result == null) return new AssistantWorkflowResolution(true, false, List.of(), "练习查询工具暂时不可用，请稍后重试。", List.of());
        boolean success = "SUCCESS".equalsIgnoreCase(result.status());
        return new AssistantWorkflowResolution(true, success && modelPolicy.shouldUseAiModel(), List.of(result),
                success ? null : result.errorMessage(), List.of(Map.of("toolName", toolName, "reason", "读取用户自己的练习记录")));
    }

    /**
     * 按名称执行单个工具（支持传入动态改写后的参数对象，避免污染主意图），供多轮 ReAct 循环调用。
     */
    public AssistantTool.ToolExecutionResult executeToolWithArguments(
            String toolName,
            Map<String, Object> arguments,
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent baseIntent,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            int round,
            String stepId
    ) {
        AssistantToolPlan.ToolCall call = AssistantToolPlan.ToolCall.builder()
                .toolName(toolName)
                .arguments(arguments == null ? Map.of() : arguments)
                .build();
        AssistantStructuredIntent cloned = cloneIntentWithToolCall(baseIntent, call);
        String toolMessage = resolveToolMessage(userMessage, call);
        return executeToolByName(toolName, userId, session, toolMessage, modelName, cloned, stepListener, round, stepId);
    }

    /**
     * 按名称执行单个工具；工具不存在或不支持当前上下文时返回 null。
     */
    public AssistantTool.ToolExecutionResult executeToolByName(
            String toolName,
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent
    ) {
        return executeToolByName(toolName, userId, session, userMessage, modelName, structuredIntent, null, 1, null);
    }

    /**
     * 按名称执行单个工具并向外发送开始/完成步骤事件。
     */
    public AssistantTool.ToolExecutionResult executeToolByName(
            String toolName,
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            int round,
            String stepId
    ) {
        AssistantTool tool = toolRegistry.findTool(toolName);
        if (tool == null) {
            return null;
        }
        AssistantTool.ToolContext toolContext = new AssistantTool.ToolContext(
                userId,
                session,
                userMessage,
                modelName,
                structuredIntent
        );
        if (!tool.supports(toolContext)) {
            return null;
        }
        String effectiveStepId = StringUtils.hasText(stepId) ? stepId : ("r" + round + "-" + toolName);
        return executeResolvedTool(tool, toolName, toolContext, stepListener, round, effectiveStepId);
    }

    private AssistantTool.ToolExecutionResult executeResolvedTool(
            AssistantTool tool,
            String toolName,
            AssistantTool.ToolContext toolContext,
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            int round,
            String stepId
    ) {
        emitStep(stepListener, stepId, toolName, "RUNNING", "正在执行…", round);
        AssistantTool.ToolExecutionResult result = tool.execute(toolContext);
        emitStep(stepListener, stepId, toolName, resolveStepStatus(result), summarizeStepDetail(result), round);
        return result;
    }

    /** 将已经执行完毕的工作流工具结果补发为步骤事件。 */
    public static void emitCompletedSteps(
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            List<AssistantTool.ToolExecutionResult> executions,
            int round
    ) {
        if (stepListener == null || executions == null || executions.isEmpty()) {
            return;
        }
        int index = 0;
        for (AssistantTool.ToolExecutionResult execution : executions) {
            if (execution == null || !StringUtils.hasText(execution.toolName())) {
                continue;
            }
            index++;
            String stepId = "r" + round + "-" + execution.toolName() + "-" + index;
            emitStep(stepListener, stepId, execution.toolName(), resolveStepStatus(execution),
                    summarizeStepDetail(execution), round);
        }
    }

    public static void emitStep(
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener,
            String stepId,
            String toolName,
            String status,
            String detail,
            int round
    ) {
        if (stepListener == null) {
            return;
        }
        stepListener.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                stepId,
                toolName,
                AssistantAgentOrchestrator.toolDisplayLabel(toolName),
                status,
                detail == null ? "" : detail,
                round
        ));
    }

    public static String resolveStepStatus(AssistantTool.ToolExecutionResult result) {
        if (result == null) {
            return "FAILED";
        }
        String raw = result.status() == null ? "SUCCESS" : result.status().trim().toUpperCase();
        if ("FAILED".equals(raw) || "ERROR".equals(raw)) {
            return "FAILED";
        }
        if ("SKIPPED".equals(raw)) {
            return "SKIPPED";
        }
        if ("WAITING".equals(raw)) {
            return isEmptyToolResult(result) ? "EMPTY" : "WAITING";
        }
        return isEmptyToolResult(result) ? "EMPTY" : "SUCCESS";
    }

    /** 判断检索/列表类工具结果是否为空，用于驱动第二轮缺口补调和前端状态标识。 */
    public static boolean isEmptyToolResult(AssistantTool.ToolExecutionResult result) {
        if (result == null) {
            return true;
        }
        String toolName = result.toolName() == null ? "" : result.toolName();
        String json = result.toolResultJson();
        if (StringUtils.hasText(json)) {
            try {
                JsonNode node = STEP_MAPPER.readTree(json);
                if (node != null && node.isObject()) {
                    if ("rag.retrieve".equals(toolName)) {
                        if ("NONE".equalsIgnoreCase(node.path("evidenceLevel").asText(""))) {
                            return true;
                        }
                        if (node.has("citations") && node.path("citations").isArray()) {
                            return node.path("citations").isEmpty();
                        }
                    }
                    if ("study_resource.recommend".equals(toolName)
                            && node.has("resources") && node.path("resources").isArray()) {
                        return node.path("resources").isEmpty();
                    }
                    if (("material.list".equals(toolName) || "task.list".equals(toolName)
                            || "question_set.list".equals(toolName))) {
                        if (node.has("total") && node.path("total").canConvertToLong()) {
                            return node.path("total").asLong() == 0L;
                        }
                        if (node.has("records") && node.path("records").isArray()) {
                            return node.path("records").isEmpty();
                        }
                    }
                    if ("material.search".equals(toolName)
                            && node.has("candidates") && node.path("candidates").isArray()) {
                        return node.path("candidates").isEmpty();
                    }
                    if (node.has("count") && node.path("count").canConvertToLong()
                            && node.path("count").asLong() == 0L) {
                        return true;
                    }
                }
            } catch (Exception ignored) {
                // 非法 JSON 时继续回退到摘要文本判断
            }
        }
        String summary = result.summaryText() == null ? "" : result.summaryText();
        return summary.contains("暂时没找到")
                || summary.contains("未找到")
                || summary.contains("没有找到")
                || summary.contains("0 条")
                || summary.contains("0 份")
                || summary.contains("未检索到");
    }

    public static String summarizeStepDetail(AssistantTool.ToolExecutionResult result) {
        if (result == null) {
            return "执行失败";
        }
        String raw = "FAILED".equalsIgnoreCase(result.status()) || "ERROR".equalsIgnoreCase(result.status())
                ? (StringUtils.hasText(result.errorMessage()) ? result.errorMessage() : result.summaryText())
                : result.summaryText();
        if (!StringUtils.hasText(raw)) {
            return "EMPTY".equals(resolveStepStatus(result)) ? "未命中相关内容" : "已完成";
        }
        String collapsed = raw.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= 96 ? collapsed : collapsed.substring(0, 96) + "…";
    }

    /**
     * 任务提交与资料搜索由工作流自己编排，不能被规划器直接触发。
     */
    private boolean isWorkflowManagedTool(String toolName) {
        return "task.submit_summary".equals(toolName)
                || "task.submit_question_generate".equals(toolName)
                || "material.search".equals(toolName);
    }

    /**
     * 把单个工具调用参数写回意图对象。
     */
    private void mergeToolCallArguments(AssistantStructuredIntent intent, AssistantToolPlan.ToolCall toolCall) {
        if (intent == null || toolCall == null || !StringUtils.hasText(toolCall.getToolName())) {
            return;
        }
        Map<String, Object> args = toolCall.getArguments() == null ? Map.of() : toolCall.getArguments();
        String toolName = toolCall.getToolName();
        if ("practice.detail".equals(toolName)) {
            if (args.containsKey("practiceSessionId")) intent.setPracticeSessionId(AssistantToolSupport.readPracticeId(args.get("practiceSessionId")));
            return;
        }
        if ("practice.list".equals(toolName)) {
            intent.setPracticeList(true);
            if (args.containsKey("current") && args.get("current") != null) {
                Long page = AssistantToolSupport.readPracticeId(args.get("current"));
                intent.setPracticePage(page != null && page <= 100000 ? page.intValue() : 0);
            }
            return;
        }
        if ("rag.retrieve".equals(toolName)) {
            setIfPresent(args, "queryText", intent::setStudyQuery);
            return;
        }
        if ("note.personal".equals(toolName)) {
            setIfPresent(args, "action", intent::setNoteAction);
            setIfPresent(args, "keyword", intent::setNoteKeyword);
            setIfPresent(args, "title", intent::setNoteTitle);
            setIfPresent(args, "content", intent::setNoteContent);
            return;
        }
        if ("wrong_question.analyze".equals(toolName)) {
            setIfPresent(args, "keyword", intent::setWrongQuestionKeyword);
            return;
        }
        if ("study_resource.recommend".equals(toolName)) {
            setIfPresent(args, "knowledgePoint", intent::setResourceKeyword);
            setIfPresent(args, "keyword", intent::setResourceKeyword);
            setIfPresent(args, "subject", intent::setResourceSubject);
            return;
        }
        if ("study_resource.action".equals(toolName)) {
            setIfPresent(args, "action", intent::setResourceAction);
            setIfPresent(args, "keyword", intent::setResourceKeyword);
            Long resId = AssistantToolSupport.readPracticeId(args.get("resourceId"));
            if (resId != null && resId > 0) {
                intent.setResourceId(resId);
            }
            return;
        }
        if ("study_checkin.manage".equals(toolName)) {
            setIfPresent(args, "action", intent::setCheckinAction);
            setIfPresent(args, "moodTag", intent::setCheckinMoodTag);
            setIfPresent(args, "studyNote", intent::setCheckinNote);
            return;
        }
        if ("app.navigate".equals(toolName)) {
            setIfPresent(args, "target", intent::setNavigateTarget);
            setIfPresent(args, "keyword", intent::setNavigateKeyword);
            return;
        }
        if ("material.search".equals(toolName)) {
            setMaterialQueryIfPresent(intent, readTextArg(args, "queryText"));
            return;
        }
        if ("material.list".equals(toolName)) {
            intent.setMaterialBrowse(true);
            setMaterialQueryIfPresent(intent, readTextArg(args, "keyword"));
            Boolean embeddingReadyOnly = readBooleanArg(args, "embeddingReadyOnly");
            if (embeddingReadyOnly != null) {
                intent.setEmbeddingReadyOnly(embeddingReadyOnly);
            }
            return;
        }
        if ("material.chapter_outline".equals(toolName)) {
            intent.setChapterBrowse(true);
            setMaterialQueryIfPresent(intent, readTextArg(args, "materialQuery"));
            setIfPresent(args, "chapterKeyword", intent::setChapterKeyword);
            return;
        }
        if ("task.list".equals(toolName)) {
            intent.setTaskList(true);
            setIfPresent(args, "taskTypeFilter", intent::setTaskTypeFilter);
            setIfPresent(args, "taskStatusFilter", intent::setTaskStatusFilter);
            return;
        }
        if ("question_set.list".equals(toolName)) {
            intent.setQuestionSetList(true);
            setIfPresent(args, "keyword", intent::setQuestionSetKeyword);
            setIfPresent(args, "status", intent::setQuestionSetStatus);
            Integer difficultyLevel = readIntegerArg(args, "difficultyLevel");
            if (difficultyLevel != null) {
                intent.setQuestionSetDifficultyLevel(difficultyLevel);
            }
            return;
        }
        if ("task.submit_summary".equals(toolName)) {
            addRequestedTaskType(intent, "SUMMARY");
            setMaterialQueryIfPresent(intent, readTextArg(args, "materialQuery"));
            return;
        }
        if ("task.submit_question_generate".equals(toolName)) {
            addRequestedTaskType(intent, "QUESTION_GENERATE");
            setMaterialQueryIfPresent(intent, readTextArg(args, "materialQuery"));
            setIfPresent(args, "exclusiveQuestionType", intent::setExclusiveQuestionType);
            setIntegerIfPresent(args, "questionCount", intent::setQuestionCount);
            setIntegerIfPresent(args, "singleCount", intent::setSingleCount);
            setIntegerIfPresent(args, "multipleCount", intent::setMultipleCount);
            setIntegerIfPresent(args, "judgeCount", intent::setJudgeCount);
            setIntegerIfPresent(args, "shortAnswerCount", intent::setShortAnswerCount);
            setIntegerIfPresent(args, "difficultyLevel", intent::setDifficultyLevel);
            if (args.get("knowledgePoints") instanceof List<?> values) {
                intent.setKnowledgePoints(values.stream().map(value -> value instanceof String ? (String) value : "").toList());
            } else if (args.get("knowledgePoints") != null) {
                intent.setKnowledgePoints(List.of(""));
            }
        }
    }

    /**
     * 复制一份结构化意图并合并该工具调用的参数，避免多个工具互相污染。
     */
    private AssistantStructuredIntent cloneIntentWithToolCall(
            AssistantStructuredIntent structuredIntent,
            AssistantToolPlan.ToolCall toolCall
    ) {
        AssistantStructuredIntent cloned = AssistantStructuredIntent.builder()
                .interactionMode(structuredIntent == null ? null : structuredIntent.getInteractionMode())
                .unsupportedFeature(structuredIntent == null ? null : structuredIntent.getUnsupportedFeature())
                .requestedTaskTypes(structuredIntent == null ? new ArrayList<>() : new ArrayList<>(structuredIntent.getRequestedTaskTypes()))
                .materialQuery(structuredIntent == null ? null : structuredIntent.getMaterialQuery())
                .materialBrowse(structuredIntent == null ? null : structuredIntent.getMaterialBrowse())
                .embeddingReadyOnly(structuredIntent == null ? null : structuredIntent.getEmbeddingReadyOnly())
                .taskList(structuredIntent == null ? null : structuredIntent.getTaskList())
                .taskTypeFilter(structuredIntent == null ? null : structuredIntent.getTaskTypeFilter())
                .taskStatusFilter(structuredIntent == null ? null : structuredIntent.getTaskStatusFilter())
                .questionSetList(structuredIntent == null ? null : structuredIntent.getQuestionSetList())
                .questionSetKeyword(structuredIntent == null ? null : structuredIntent.getQuestionSetKeyword())
                .questionSetStatus(structuredIntent == null ? null : structuredIntent.getQuestionSetStatus())
                .questionSetDifficultyLevel(structuredIntent == null ? null : structuredIntent.getQuestionSetDifficultyLevel())
                .practiceSessionId(structuredIntent == null ? null : structuredIntent.getPracticeSessionId())
                .practiceList(structuredIntent == null ? null : structuredIntent.getPracticeList())
                .practicePage(structuredIntent == null ? null : structuredIntent.getPracticePage())
                .noteAction(structuredIntent == null ? null : structuredIntent.getNoteAction())
                .noteKeyword(structuredIntent == null ? null : structuredIntent.getNoteKeyword())
                .noteTitle(structuredIntent == null ? null : structuredIntent.getNoteTitle())
                .noteContent(structuredIntent == null ? null : structuredIntent.getNoteContent())
                .wrongQuestionKeyword(structuredIntent == null ? null : structuredIntent.getWrongQuestionKeyword())
                .resourceKeyword(structuredIntent == null ? null : structuredIntent.getResourceKeyword())
                .resourceSubject(structuredIntent == null ? null : structuredIntent.getResourceSubject())
                .resourceAction(structuredIntent == null ? null : structuredIntent.getResourceAction())
                .resourceId(structuredIntent == null ? null : structuredIntent.getResourceId())
                .checkinAction(structuredIntent == null ? null : structuredIntent.getCheckinAction())
                .checkinMoodTag(structuredIntent == null ? null : structuredIntent.getCheckinMoodTag())
                .checkinNote(structuredIntent == null ? null : structuredIntent.getCheckinNote())
                .navigateTarget(structuredIntent == null ? null : structuredIntent.getNavigateTarget())
                .navigateKeyword(structuredIntent == null ? null : structuredIntent.getNavigateKeyword())
                .chapterBrowse(structuredIntent == null ? null : structuredIntent.getChapterBrowse())
                .chapterKeyword(structuredIntent == null ? null : structuredIntent.getChapterKeyword())
                .studyQuery(structuredIntent == null ? null : structuredIntent.getStudyQuery())
                .questionCount(structuredIntent == null ? null : structuredIntent.getQuestionCount())
                .singleCount(structuredIntent == null ? null : structuredIntent.getSingleCount())
                .multipleCount(structuredIntent == null ? null : structuredIntent.getMultipleCount())
                .knowledgePoints(structuredIntent == null || structuredIntent.getKnowledgePoints() == null
                        ? null : new ArrayList<>(structuredIntent.getKnowledgePoints()))
                .judgeCount(structuredIntent == null ? null : structuredIntent.getJudgeCount())
                .shortAnswerCount(structuredIntent == null ? null : structuredIntent.getShortAnswerCount())
                .difficultyLevel(structuredIntent == null ? null : structuredIntent.getDifficultyLevel())
                .exclusiveQuestionType(structuredIntent == null ? null : structuredIntent.getExclusiveQuestionType())
                .defaultChoice(structuredIntent == null ? null : structuredIntent.getDefaultChoice())
                .questionConfigReply(structuredIntent == null ? null : structuredIntent.getQuestionConfigReply())
                .contextChallenge(structuredIntent == null ? null : structuredIntent.getContextChallenge())
                .materialDisambiguation(structuredIntent == null ? null : structuredIntent.getMaterialDisambiguation())
                .build();
        mergeToolCallArguments(cloned, toolCall);
        return cloned;
    }

    /**
     * 规划器给了更精确的查询词时，用它替代原始用户消息传给工具。
     */
    private String resolveToolMessage(String userMessage, AssistantToolPlan.ToolCall toolCall) {
        if (toolCall == null || toolCall.getArguments() == null) {
            return userMessage;
        }
        Map<String, Object> args = toolCall.getArguments();
        String queryText = readTextArg(args, "queryText");
        if (StringUtils.hasText(queryText)) {
            return queryText;
        }
        String keyword = readTextArg(args, "keyword");
        if (StringUtils.hasText(keyword)) {
            return keyword;
        }
        String materialQuery = readTextArg(args, "materialQuery");
        if (StringUtils.hasText(materialQuery)) {
            return materialQuery;
        }
        return userMessage;
    }

    private void addRequestedTaskType(AssistantStructuredIntent intent, String taskType) {
        if (intent == null || !StringUtils.hasText(taskType)) {
            return;
        }
        if (intent.getRequestedTaskTypes() == null) {
            intent.setRequestedTaskTypes(new ArrayList<>());
        }
        if (intent.getRequestedTaskTypes().stream().noneMatch(taskType::equalsIgnoreCase)) {
            intent.getRequestedTaskTypes().add(taskType);
        }
    }

    private void setMaterialQueryIfPresent(AssistantStructuredIntent intent, String value) {
        if (intent != null && StringUtils.hasText(value) && !StringUtils.hasText(intent.getMaterialQuery())) {
            intent.setMaterialQuery(value.trim());
        }
    }

    private void setIfPresent(Map<String, Object> args, String key, Consumer<String> setter) {
        String value = readTextArg(args, key);
        if (StringUtils.hasText(value)) {
            setter.accept(value.trim());
        }
    }

    private void setIntegerIfPresent(Map<String, Object> args, String key, Consumer<Integer> setter) {
        Integer value = readIntegerArg(args, key);
        if (value != null) {
            setter.accept(value);
        }
    }

    private String readTextArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        String value = String.valueOf(args.get(key)).trim();
        if (!StringUtils.hasText(value) || "null".equalsIgnoreCase(value)) {
            return null;
        }
        return value;
    }

    private Boolean readBooleanArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        Object value = args.get(key);
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        String text = String.valueOf(value).trim();
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        return null;
    }

    private Integer readIntegerArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void addPlan(List<PlannedTool> plan, LinkedHashSet<String> toolNames, String toolName, String reason) {
        if (toolNames.add(toolName)) {
            plan.add(new PlannedTool(toolName, reason));
        }
    }

    /**
     * 规则规划出的单个工具及其原因。
     */
    public record PlannedTool(String toolName, String reason) {
    }
}
