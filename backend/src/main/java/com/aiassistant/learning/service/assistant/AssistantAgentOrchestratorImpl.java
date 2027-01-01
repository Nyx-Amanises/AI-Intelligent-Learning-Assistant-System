package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.AssistantMemoryService;
import com.aiassistant.learning.service.AssistantMemoryService.MemorySnippet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 助手 Agent 编排器实现类。
 *
 * <p>它把用户消息转换成“识别意图 -> 处理待确认动作 -> 执行工作流 / 工具 -> 组织提示词”的链路，
 * 自己只负责串联顺序，具体逻辑分别委托给：</p>
 * <ul>
 *   <li>{@link AssistantInteractionModeResolver}：意图路由；</li>
 *   <li>{@link AssistantPendingActionHandler}：待确认动作状态机；</li>
 *   <li>{@link AssistantTaskWorkflowExecutor} / {@link AssistantStudyQaWorkflowHandler}：任务创建与资料问答工作流；</li>
 *   <li>{@link AssistantToolExecutionSupport}：工具规划与执行；</li>
 *   <li>{@link AssistantReActLoop}：有界多轮自主 Function Calling 循环；</li>
 *   <li>{@link AssistantPromptBuilder}：提示词与兜底回复。</li>
 * </ul>
 */
@Component
public class AssistantAgentOrchestratorImpl implements AssistantAgentOrchestrator {

    private final AssistantMemoryService assistantMemoryService;
    private final AiChatService aiChatService;
    private final AssistantStructuredIntentExtractor structuredIntentExtractor;
    private final AssistantToolPlanner toolPlanner;
    private final AssistantPendingDecisionPlanner pendingDecisionPlanner;
    private final AssistantInteractionModeResolver modeResolver;
    private final AssistantPendingActionHandler pendingActionHandler;
    private final AssistantTaskWorkflowExecutor taskWorkflowExecutor;
    private final AssistantStudyQaWorkflowHandler studyQaWorkflowHandler;
    private final AssistantToolExecutionSupport toolExecution;
    private final AssistantPromptBuilder promptBuilder;
    private final AssistantModelPolicy modelPolicy;
    private final AssistantSessionStateSupport sessionState;
    private final AssistantReActLoop reactLoop;
    private final AssistantPlanExecutor planExecutor;

    public AssistantAgentOrchestratorImpl(
            AssistantMemoryService assistantMemoryService,
            AiChatService aiChatService,
            AssistantStructuredIntentExtractor structuredIntentExtractor,
            AssistantToolPlanner toolPlanner,
            AssistantPendingDecisionPlanner pendingDecisionPlanner,
            AssistantInteractionModeResolver modeResolver,
            AssistantPendingActionHandler pendingActionHandler,
            AssistantTaskWorkflowExecutor taskWorkflowExecutor,
            AssistantStudyQaWorkflowHandler studyQaWorkflowHandler,
            AssistantToolExecutionSupport toolExecution,
            AssistantPromptBuilder promptBuilder,
            AssistantModelPolicy modelPolicy,
            AssistantSessionStateSupport sessionState
    ) {
        this(assistantMemoryService, aiChatService, structuredIntentExtractor, toolPlanner, pendingDecisionPlanner,
                modeResolver, pendingActionHandler, taskWorkflowExecutor, studyQaWorkflowHandler, toolExecution,
                promptBuilder, modelPolicy, sessionState, null);
    }

    @Autowired
    public AssistantAgentOrchestratorImpl(
            AssistantMemoryService assistantMemoryService,
            AiChatService aiChatService,
            AssistantStructuredIntentExtractor structuredIntentExtractor,
            AssistantToolPlanner toolPlanner,
            AssistantPendingDecisionPlanner pendingDecisionPlanner,
            AssistantInteractionModeResolver modeResolver,
            AssistantPendingActionHandler pendingActionHandler,
            AssistantTaskWorkflowExecutor taskWorkflowExecutor,
            AssistantStudyQaWorkflowHandler studyQaWorkflowHandler,
            AssistantToolExecutionSupport toolExecution,
            AssistantPromptBuilder promptBuilder,
            AssistantModelPolicy modelPolicy,
            AssistantSessionStateSupport sessionState,
            @Autowired(required = false) AssistantReActLoop reactLoop
    ) {
        this.assistantMemoryService = assistantMemoryService;
        this.aiChatService = aiChatService;
        this.structuredIntentExtractor = structuredIntentExtractor;
        this.toolPlanner = toolPlanner;
        this.pendingDecisionPlanner = pendingDecisionPlanner;
        this.modeResolver = modeResolver;
        this.pendingActionHandler = pendingActionHandler;
        this.taskWorkflowExecutor = taskWorkflowExecutor;
        this.studyQaWorkflowHandler = studyQaWorkflowHandler;
        this.toolExecution = toolExecution;
        this.promptBuilder = promptBuilder;
        this.modelPolicy = modelPolicy;
        this.sessionState = sessionState;
        this.reactLoop = reactLoop;
        this.planExecutor = new AssistantPlanExecutor(toolExecution, taskWorkflowExecutor, studyQaWorkflowHandler, modelPolicy, sessionState);
    }

    /**
     * 准备一轮回复。
     *
     * <p>先执行可确定的工具调用，再决定是否需要继续把上下文交给大模型生成最终回答。</p>
     */
    @Override
    public AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName) {
        return prepare(userId, session, userMessage, modelName, List.of(), null);
    }

    @Override
    public AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName,
                                           List<ChatMessage> history) {
        return prepare(userId, session, userMessage, modelName, history, null);
    }

    @Override
    public AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName,
                                           List<ChatMessage> history, Consumer<ToolStepEvent> stepListener) {
        List<ChatMessage> historySnapshot = List.copyOf(history == null ? List.of() : history);
        AssistantToolExecutionSupport.emitStep(stepListener, "r0-plan", "plan", "RUNNING", "正在分析问题与规划步骤…", 0);
        AssistantPendingActionPayload pendingPayload = sessionState.readPendingActionPayload(session);
        // 有固定预览时，单纯的文字确认或取消只能展示原卡。无需请求模型，也不调用决定接口。
        if (session != null && "ACTION_CONFIRMATION".equals(session.getPendingActionType())
                && pendingPayload != null && StringUtils.hasText(pendingPayload.getActionId())) {
            String decision = AssistantPendingActionHandler.cardDecisionText(userMessage);
            if (decision != null) {
                var reminder = pendingActionHandler.confirmationReminder(pendingPayload);
                var plan = AssistantToolPlan.builder().planned(true).interactionMode("TASK_CONFIG_REPLY")
                        .pendingDecision(decision).replyStrategy("DIRECT_REPLY").directReply(reminder.replyText()).build();
                AssistantToolExecutionSupport.emitStep(stepListener, "r0-plan", "plan", "SUCCESS", "等待卡片按钮确认", 0);
                AssistantToolExecutionSupport.emitCompletedSteps(stepListener, reminder.executions(), 1);
                return buildPreparedResult(session, userMessage, List.of(), List.of(), reminder, plan, reminder.planSnapshot(),
                        AssistantInteractionMode.TASK_CONFIG_REPLY, modelName, historySnapshot, 1, false);
            }
        }
        List<MemorySnippet> memories = assistantMemoryService.findRelevantMemories(
                userId, session == null ? null : session.getId(), userMessage, 3);
        List<MemoryUsage> usedMemories = memories.stream()
                .map(memory -> new MemoryUsage(memory.id(), memory.memoryScope(), memory.memoryType(),
                        memory.topicName(), memory.summaryText())).toList();
        boolean group = AssistantPlanPolicy.group(session);
        AssistantToolPlan toolPlan = !memories.isEmpty()
                ? toolPlanner.planWithContext(session, userMessage, modelName, null, historySnapshot, memories)
                : historySnapshot.isEmpty() ? toolPlanner.plan(session, userMessage, modelName, null)
                : toolPlanner.plan(session, userMessage, modelName, null, historySnapshot);
        AssistantStructuredIntent structuredIntent = toolExecution.mergePlanIntoStructuredIntent(null, toolPlan);
        if (toolPlan == null) toolPlan = AssistantToolPlan.empty();
        boolean offlineConcept = !toolPlan.isSemantic() && modeResolver.shouldAnswerDirectly(session, userMessage);
        if (!toolPlan.hasUsablePlan() && !toolPlan.isPlannerUnavailable() && !group && !offlineConcept) {
            AssistantStructuredIntent fallback = historySnapshot.isEmpty()
                    ? structuredIntentExtractor.extract(userMessage, modelName)
                    : structuredIntentExtractor.extract(userMessage, modelName, historySnapshot);
            if (fallback != null) structuredIntent = fallback;
        }
        boolean conceptOnly = offlineConcept
                && toolPlan.getToolCalls().stream().allMatch(c -> AssistantPlanPolicy.materialTool(c.getToolName()));
        boolean optOut = AssistantTaskIntentParser.declinesMaterialSearch(userMessage);
        boolean excluded = conceptOnly || Boolean.TRUE.equals(structuredIntent.getExcludeMaterials()) || optOut;
        structuredIntent.setExcludeMaterials(excluded);
        if (optOut) toolPlan.setExcludeMaterials(true);
        structuredIntent.setKeepBinding(group || excluded || toolPlan.getToolCalls().size() > 1);
        AssistantPendingDecision pendingDecision = toolPlan.isSemantic()
                ? AssistantPendingDecision.builder().decision(toolPlan.getPendingDecision())
                        .interactionMode(toolPlan.getInteractionMode()).confidence(toolPlan.getConfidence()).build()
                : pendingDecisionPlanner == null || toolPlan.isPlannerUnavailable() ? AssistantPendingDecision.unknown()
                : historySnapshot.isEmpty()
                    ? pendingDecisionPlanner.decide(session, pendingPayload, userMessage, structuredIntent, toolPlan, modelName)
                    : pendingDecisionPlanner.decide(session, pendingPayload, userMessage, structuredIntent, toolPlan, modelName, historySnapshot);
        AssistantInteractionMode interactionMode = modeResolver.resolve(session, userMessage, structuredIntent, toolPlan, pendingDecision);
        if (excluded && AssistantPlanExecutor.materialMode(interactionMode)) interactionMode = AssistantInteractionMode.CHAT;
        AssistantToolExecutionSupport.emitStep(stepListener, "r0-plan", "plan", "SUCCESS",
                "已识别为：" + interactionModeLabel(interactionMode), 0);

        if (interactionMode == AssistantInteractionMode.UNSUPPORTED || "UNSUPPORTED".equals(toolPlan.getReplyStrategy())) {
            var refusal = studyQaWorkflowHandler.buildUnsupportedResolution(structuredIntent);
            return buildPreparedResult(session, userMessage, memories, usedMemories, refusal, toolPlan, List.of(),
                    AssistantInteractionMode.UNSUPPORTED, modelName, historySnapshot, 0, false);
        }
        if (toolPlan.isSemantic() || group || excluded) {
            AssistantWorkflowResolution result = toolPlan.isSemantic() && ("ASK_CLARIFICATION".equals(toolPlan.getReplyStrategy())
                    || !toolPlan.getMissingSlots().isEmpty()) ? resolvePlannerDirectAction(toolPlan)
                    : pendingActionHandler.resolve(userId, session, userMessage, structuredIntent, interactionMode, pendingDecision);
            if (!result.handled()) result = resolvePlannerDirectAction(toolPlan);
            if (result.handled()) {
                AssistantToolExecutionSupport.emitCompletedSteps(stepListener, result.executions(), 1);
            } else {
                result = planExecutor.execute(userId, session, userMessage, modelName, structuredIntent,
                        toolPlan, interactionMode, historySnapshot, stepListener);
            }
            if (excluded && result.executions().isEmpty() && result.useModel()) interactionMode = AssistantInteractionMode.CHAT;
            return finalizeWithFollowUp(userId, session, userMessage, modelName, structuredIntent, memories, usedMemories,
                    result, toolPlan, interactionMode, historySnapshot, stepListener);
        }

        // 离线及旧版结构化提取的兼容路径。

        boolean practiceRequest = interactionMode == AssistantInteractionMode.PRACTICE_QA
                || interactionMode == AssistantInteractionMode.PRACTICE_BROWSE;
        if (practiceRequest) sessionState.clearPendingAction(session);
        AssistantWorkflowResolution workflowResolution = practiceRequest
                ? toolExecution.executePracticeQuery(userId, session, userMessage, modelName, structuredIntent,
                        interactionMode, stepListener)
                : pendingActionHandler.resolve(userId, session, userMessage, structuredIntent, interactionMode, pendingDecision);
        boolean workflowStepsEmitted = practiceRequest;
        // 2. 按交互模式进入对应工作流。
        if (!workflowResolution.handled()) {
            workflowStepsEmitted = false;
            workflowResolution = switch (interactionMode) {
                case TASK_CREATE -> taskWorkflowExecutor.handleTaskCreation(userId, session, userMessage, modelName, structuredIntent);
                case STUDY_QA -> studyQaWorkflowHandler.handleStudyQa(userId, session, userMessage, modelName, structuredIntent);
                case CONTEXT_CHALLENGE -> studyQaWorkflowHandler.handleContextChallenge(userId, session, userMessage, structuredIntent);
                case UNSUPPORTED -> studyQaWorkflowHandler.buildUnsupportedResolution(structuredIntent);
                default -> AssistantWorkflowResolution.notHandled();
            };
        }
        // 3. 规划器直接给出的回复 / 追问。
        if (!workflowResolution.handled()) {
            workflowResolution = resolvePlannerDirectAction(toolPlan);
        }
        if (workflowResolution.handled()) {
            if (!workflowStepsEmitted) {
                AssistantToolExecutionSupport.emitCompletedSteps(stepListener, workflowResolution.executions(), 1);
            }
            return finalizeWithFollowUp(userId, session, userMessage, modelName, structuredIntent, memories, usedMemories,
                    workflowResolution, toolPlan, interactionMode, historySnapshot, stepListener);
        }

        // 4. 规划器给出的工具调用列表。
        AssistantWorkflowResolution plannerToolResolution = toolExecution.executePlannerToolPlan(
                userId, session, userMessage, modelName, structuredIntent, toolPlan, interactionMode, stepListener, 1);
        if (plannerToolResolution.handled()) {
            return finalizeWithFollowUp(userId, session, userMessage, modelName, structuredIntent, memories, usedMemories,
                    plannerToolResolution, toolPlan, interactionMode, historySnapshot, stepListener);
        }

        // 5. 规则兜底：按交互模式挑选工具执行。
        List<AssistantToolExecutionSupport.PlannedTool> plan = toolExecution.planTools(session, userMessage, interactionMode);
        List<AssistantTool.ToolExecutionResult> executions = toolExecution.executeTools(
                userId, session, userMessage, modelName, structuredIntent, plan, stepListener, 1);
        AssistantWorkflowResolution ruleResolution = new AssistantWorkflowResolution(
                true, modelPolicy.shouldUseAiModelForMode(interactionMode), executions, null, plan);
        return finalizeWithFollowUp(userId, session, userMessage, modelName, structuredIntent, memories, usedMemories,
                ruleResolution, toolPlan, interactionMode, historySnapshot, stepListener);
    }

    /**
     * 非流式生成完整助手回复。
     */
    @Override
    public AssistantAgentResult respond(Long userId, AssistantSession session, String userMessage, String modelName) {
        return respond(userId, session, userMessage, modelName, List.of());
    }

    @Override
    public AssistantAgentResult respond(Long userId, AssistantSession session, String userMessage, String modelName,
                                        List<ChatMessage> history) {
        AssistantPreparedResult preparedResult = prepare(userId, session, userMessage, modelName, history);
        String assistantReply = preparedResult.fallbackReply();
        if (preparedResult.useModel()) {
            try {
                assistantReply = aiChatService.chat(
                        preparedResult.systemPrompt(),
                        preparedResult.messages(),
                        preparedResult.modelName(),
                        0.3
                );
            } catch (Exception ignored) {
                assistantReply = preparedResult.fallbackReply();
            }
        }
        captureConversationMemory(userId, session, userMessage, assistantReply);
        return new AssistantAgentResult(
                assistantReply,
                preparedResult.reasoningJson(),
                preparedResult.toolPlanJson(),
                preparedResult.modelName(),
                preparedResult.toolExecutions(),
                preparedResult.usedMemories()
        );
    }

    /**
     * 将对话内容交给记忆服务做长期记忆沉淀。
     */
    @Override
    public void captureConversationMemory(Long userId, AssistantSession session, String userMessage, String assistantReply) {
        assistantMemoryService.captureConversationMemory(userId, session, userMessage, assistantReply);
    }

    /**
     * 在限定轮数内补齐只读数据。待用户选择或确认时停止，旧版规划最多补一次检索。
     */
    private AssistantPreparedResult finalizeWithFollowUp(
            Long userId,
            AssistantSession session,
            String userMessage,
            String modelName,
            AssistantStructuredIntent structuredIntent,
            List<MemorySnippet> memories,
            List<MemoryUsage> usedMemories,
            AssistantWorkflowResolution resolution,
            AssistantToolPlan toolPlan,
            AssistantInteractionMode interactionMode,
            List<ChatMessage> history,
            Consumer<ToolStepEvent> stepListener
    ) {
        List<AssistantTool.ToolExecutionResult> initialExecutions = resolution.executions() == null
                ? List.of() : resolution.executions();
        List<AssistantTool.ToolExecutionResult> mergedExecutions = new ArrayList<>(initialExecutions);
        Object executionPlan = resolution.planSnapshot();
        int toolRounds = initialExecutions.isEmpty() ? 0 : 1;
        boolean usedAutonomousReact = false;

        boolean scopedChapter = interactionMode == AssistantInteractionMode.STUDY_QA && modeResolver.isChapterOverview(userMessage);
        boolean onlyGroup = AssistantPlanPolicy.group(session) && initialExecutions.stream().allMatch(e -> "rag.retrieve".equals(e.toolName()));
        boolean waiting = initialExecutions.stream().anyMatch(e -> "WAITING".equals(e.status()));
        if (resolution.useModel() && !toolPlan.isPlannerUnavailable() && !initialExecutions.isEmpty()
                && !scopedChapter && !onlyGroup && !waiting) {
            AssistantReActLoop.ReActResult reactResult = reactLoop == null
                    ? AssistantReActLoop.ReActResult.notRun(initialExecutions)
                    : reactLoop.runAutonomousFollowUp(
                            userId,
                            session,
                            userMessage,
                            modelName,
                            structuredIntent,
                            history,
                            initialExecutions,
                            stepListener
                    );
            if (reactResult.ran()) {
                usedAutonomousReact = true;
                mergedExecutions = new ArrayList<>(reactResult.executions());
                toolRounds = Math.max(toolRounds, reactResult.toolRounds());
                if (!reactResult.planEntries().isEmpty()) {
                    executionPlan = appendFollowUpEntries(executionPlan, reactResult.planEntries());
                }
            } else if (!AssistantPlanPolicy.group(session) && !Boolean.TRUE.equals(structuredIntent.getExcludeMaterials())
                    && !toolPlan.isSemantic()) {
                String followUpToolName = chooseFollowUpTool(userMessage, initialExecutions);
                if (followUpToolName != null) {
                    AssistantTool.ToolExecutionResult followUpResult = toolExecution.executeToolByName(
                            followUpToolName,
                            userId,
                            session,
                            userMessage,
                            modelName,
                            structuredIntent,
                            stepListener,
                            2,
                            "r2-" + followUpToolName + "-1"
                    );
                    if (followUpResult != null) {
                        mergedExecutions.add(followUpResult);
                        toolRounds = 2;
                        executionPlan = appendFollowUpPlanSnapshot(executionPlan, followUpToolName);
                    }
                }
            }
        }

        AssistantWorkflowResolution finalResolution = (toolRounds >= 2 || mergedExecutions.size() != initialExecutions.size())
                ? new AssistantWorkflowResolution(resolution.handled(), resolution.useModel(),
                        mergedExecutions, resolution.replyText(), executionPlan)
                : resolution;
        boolean hideMaterials = Boolean.TRUE.equals(structuredIntent.getExcludeMaterials())
                || (AssistantPlanPolicy.group(session) && mergedExecutions.stream().noneMatch(e -> "rag.retrieve".equals(e.toolName())));
        return buildPreparedResult(hideMaterials ? null : session, userMessage, memories, usedMemories, finalResolution, toolPlan,
                executionPlan, interactionMode, modelName, history, toolRounds, usedAutonomousReact);
    }

    private Object appendFollowUpEntries(Object executionPlan, List<Map<String, Object>> entries) {
        if (executionPlan instanceof List<?> list) {
            List<Object> next = new ArrayList<>(list);
            next.addAll(entries);
            return next;
        }
        return new ArrayList<>(entries);
    }

    private String chooseFollowUpTool(String userMessage, List<AssistantTool.ToolExecutionResult> executions) {
        Set<String> ranTools = new LinkedHashSet<>();
        boolean ragGap = false;
        boolean materialGap = false;
        boolean resourceGap = false;
        for (AssistantTool.ToolExecutionResult result : executions) {
            if (result == null || !StringUtils.hasText(result.toolName())) {
                continue;
            }
            String toolName = result.toolName();
            ranTools.add(toolName);
            String status = AssistantToolExecutionSupport.resolveStepStatus(result);
            boolean gap = "EMPTY".equals(status) || "FAILED".equals(status);
            if ("rag.retrieve".equals(toolName) && gap) {
                ragGap = true;
            } else if (("material.list".equals(toolName) || "material.search".equals(toolName)) && gap) {
                materialGap = true;
            } else if ("study_resource.recommend".equals(toolName) && gap) {
                resourceGap = true;
            }
        }
        boolean personalOnly = userMessage != null
                && (userMessage.contains("我的资料库") || userMessage.contains("个人资料库"));
        if ((ragGap || materialGap) && !ranTools.contains("study_resource.recommend") && !personalOnly) {
            return "study_resource.recommend";
        }
        if (resourceGap && !ranTools.contains("material.list") && !ranTools.contains("material.search")) {
            return "material.list";
        }
        return null;
    }

    private Object appendFollowUpPlanSnapshot(Object executionPlan, String toolName) {
        Map<String, Object> followUpEntry = Map.of(
                "toolName", toolName,
                "reason", "首轮未命中足够内容，自动补充检索",
                "round", 2
        );
        if (executionPlan instanceof List<?> list) {
            List<Object> next = new ArrayList<>(list);
            next.add(followUpEntry);
            return next;
        }
        return List.of(followUpEntry);
    }

    private String interactionModeLabel(AssistantInteractionMode mode) {
        if (mode == null) return "综合对话";
        return switch (mode) {
            case STUDY_QA -> "资料问答";
            case MATERIAL_BROWSE -> "资料检索";
            case CHAPTER_BROWSE -> "章节目录查询";
            case TASK_CREATE -> "学习任务创建";
            case TASK_CONFIG_REPLY -> "调整任务配置";
            case MATERIAL_SELECTION -> "选择资料";
            case TASK_BROWSE -> "任务进度查询";
            case QUESTION_SET_BROWSE -> "题集查询";
            case PRACTICE_QA, PRACTICE_BROWSE -> "练习分析";
            case NOTE_ACTION -> "个人笔记";
            case WRONG_QUESTION_ANALYSIS -> "错题分析";
            case RESOURCE_RECOMMEND -> "资源推荐";
            case RESOURCE_ACTION -> "资源操作";
            case CHECKIN_ACTION -> "学习打卡";
            case ANALYTICS_OVERVIEW -> "学习统计";
            case APP_NAVIGATE -> "快捷导航";
            case CONTEXT_CHALLENGE -> "上下文核对";
            case UNSUPPORTED -> "暂不支持的请求";
            default -> "综合对话";
        };
    }

    /**
     * 组装 Agent 预处理结果。
     */
    private AssistantPreparedResult buildPreparedResult(
            AssistantSession session,
            String userMessage,
            List<MemorySnippet> memories,
            List<MemoryUsage> usedMemories,
            AssistantWorkflowResolution resolution,
            AssistantToolPlan toolPlan,
            Object executionPlan,
            AssistantInteractionMode interactionMode,
            String modelName,
            List<ChatMessage> history,
            int toolRounds,
            boolean usedAutonomousReact
    ) {
        List<AssistantTool.ToolExecutionResult> executions = resolution.executions();
        String interactionModeName = interactionMode.name();
        Object planSnapshot = buildPlanSnapshot(executionPlan, toolPlan);
        String userPrompt = promptBuilder.buildUserPrompt(session, userMessage, memories, executions, interactionModeName);
        Map<String, Object> reasoning = new LinkedHashMap<>();
        reasoning.put("strategy", executions.isEmpty() ? "DIRECT_REPLY" : "TOOL_AUGMENTED");
        reasoning.put("interactionMode", interactionModeName);
        reasoning.put("memoryCount", memories.size());
        reasoning.put("toolCount", executions.size());
        reasoning.put("toolRounds", toolRounds);
        boolean localResult = toolPlan.isPlannerUnavailable() && !executions.isEmpty();
        reasoning.put("restrictSearch", localResult || Boolean.TRUE.equals(toolPlan.getExcludeMaterials())
                || (AssistantPlanPolicy.group(session) && executions.stream().anyMatch(e -> "rag.retrieve".equals(e.toolName())))
                || executions.stream().anyMatch(e -> "WAITING".equals(e.status()) || "action.confirm".equals(e.toolName())
                        || "ui.ask_clarification".equals(e.toolName()))
                || "ASK_CLARIFICATION".equals(toolPlan.getReplyStrategy()));
        reasoning.put("planner", toolPlan.isSemantic() ? "SEMANTIC" : "FALLBACK");
        reasoning.put("planningMillis", toolPlan.getPlanningMillis());
        if (toolPlan.isPlannerUnavailable()) reasoning.put("plannerUnavailable", true);
        if (toolPlan.getConfidence() != null) reasoning.put("planConfidence", toolPlan.getConfidence());
        if (toolPlan.getValidationReason() != null) reasoning.put("validationReason", toolPlan.getValidationReason());
        reasoning.put("toolFailures", executions.stream().filter(e -> "FAILED".equals(
                AssistantToolExecutionSupport.resolveStepStatus(e))).count());
        if (usedAutonomousReact) {
            reasoning.put("reactMode", "OPENAI_FUNCTION_CALLING");
        }
        return new AssistantPreparedResult(
                resolution.useModel() && !localResult,
                promptBuilder.buildSystemPrompt(),
                userPrompt,
                StringUtils.hasText(resolution.replyText())
                        ? resolution.replyText()
                        : promptBuilder.buildFallbackReply(session, memories, executions),
                sessionState.toJson(reasoning),
                sessionState.toJson(planSnapshot == null ? List.of() : planSnapshot),
                modelPolicy.resolveModelName(modelName),
                executions,
                usedMemories,
                AssistantConversationMessages.withCurrent(history, userPrompt)
        );
    }

    /**
     * 处理规划器直接给出的回复、追问或不支持能力。
     */
    private AssistantWorkflowResolution resolvePlannerDirectAction(AssistantToolPlan toolPlan) {
        if (toolPlan == null || !toolPlan.hasUsablePlan()) {
            return AssistantWorkflowResolution.notHandled();
        }
        String replyStrategy = StringUtils.hasText(toolPlan.getReplyStrategy())
                ? toolPlan.getReplyStrategy().trim().toUpperCase()
                : null;
        if ("UNSUPPORTED".equals(replyStrategy)) {
            String replyText = StringUtils.hasText(toolPlan.getDirectReply())
                    ? toolPlan.getDirectReply()
                    : AssistantStudyQaWorkflowHandler.buildUnsupportedReply(toolPlan.getUnsupportedFeature());
            return new AssistantWorkflowResolution(true, false, List.of(), replyText, toolPlan);
        }
        if ("ASK_CLARIFICATION".equals(replyStrategy)
                || toolPlan.getClarification() != null
                || (toolPlan.getMissingSlots() != null && !toolPlan.getMissingSlots().isEmpty())) {
            AssistantToolPlan.ClarificationRequest clarification = toolPlan.getClarification();
            if (clarification != null && StringUtils.hasText(clarification.getQuestion())) {
                java.time.LocalDateTime now = java.time.LocalDateTime.now();
                String resultJson = sessionState.toJson(clarification);
                AssistantTool.ToolExecutionResult clarificationTool = new AssistantTool.ToolExecutionResult(
                        "ui.ask_clarification",
                        "WAITING",
                        "{}",
                        resultJson,
                        clarification.getQuestion(),
                        null,
                        now,
                        now
                );
                String replyText = StringUtils.hasText(toolPlan.getClarificationPrompt())
                        ? toolPlan.getClarificationPrompt()
                        : clarification.getQuestion();
                return new AssistantWorkflowResolution(true, false, List.of(clarificationTool), replyText, toolPlan);
            }
            String replyText = StringUtils.hasText(toolPlan.getClarificationPrompt())
                    ? toolPlan.getClarificationPrompt()
                    : toolPlan.getMissingSlots().isEmpty() ? "可以再说明一下这次要做的事吗？"
                    : "我还需要你补充这些信息：" + String.join("、", toolPlan.getMissingSlots());
            return new AssistantWorkflowResolution(true, false, List.of(), replyText, toolPlan);
        }
        if ("DIRECT_REPLY".equals(replyStrategy) && StringUtils.hasText(toolPlan.getDirectReply())) {
            return new AssistantWorkflowResolution(true, false, List.of(), toolPlan.getDirectReply(), toolPlan);
        }
        return AssistantWorkflowResolution.notHandled();
    }

    /**
     * 构造调试用的计划快照。
     */
    private Object buildPlanSnapshot(Object executionPlan, AssistantToolPlan toolPlan) {
        if (toolPlan == null || !toolPlan.hasUsablePlan()) {
            return executionPlan;
        }
        LinkedHashMap<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("planner", toolPlan);
        snapshot.put("executionPlan", executionPlan == null ? List.of() : executionPlan);
        return snapshot;
    }
}
