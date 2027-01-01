package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.assistant.tool.MaterialChapterOutlineAssistantTool;
import com.aiassistant.learning.service.assistant.tool.MaterialSearchAssistantTool;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 待确认动作（pending action）状态机。
 *
 * <p>会话上可能挂着三类等待用户回复的动作：</p>
 * <ul>
 *   <li>MATERIAL_SELECTION：搜索到多份候选资料，等用户选一份；</li>
 *   <li>QUESTION_CONFIG：出题前等用户确认题型和数量；</li>
 *   <li>ACTION_CONFIRMATION：固定预览只接受卡片上的确认或取消按钮。</li>
 * </ul>
 * 本类负责根据用户的新消息推进、改写或结束这些动作，并在确认完成后接着执行原本要做的事。
 */
@Component
public class AssistantPendingActionHandler {

    private final AssistantTaskIntentParser taskIntentParser;
    private final AssistantSessionStateSupport sessionState;
    private final AssistantInteractionModeResolver modeResolver;
    private final AssistantToolExecutionSupport toolExecution;
    private final AssistantTaskWorkflowExecutor taskWorkflowExecutor;
    private final AssistantModelPolicy modelPolicy;
    private final MaterialSearchAssistantTool materialSearchAssistantTool;
    private final MaterialChapterOutlineAssistantTool materialChapterOutlineAssistantTool;

    public AssistantPendingActionHandler(
            AssistantTaskIntentParser taskIntentParser,
            AssistantSessionStateSupport sessionState,
            AssistantInteractionModeResolver modeResolver,
            AssistantToolExecutionSupport toolExecution,
            AssistantTaskWorkflowExecutor taskWorkflowExecutor,
            AssistantModelPolicy modelPolicy,
            MaterialSearchAssistantTool materialSearchAssistantTool,
            MaterialChapterOutlineAssistantTool materialChapterOutlineAssistantTool
    ) {
        this.taskIntentParser = taskIntentParser;
        this.sessionState = sessionState;
        this.modeResolver = modeResolver;
        this.toolExecution = toolExecution;
        this.taskWorkflowExecutor = taskWorkflowExecutor;
        this.modelPolicy = modelPolicy;
        this.materialSearchAssistantTool = materialSearchAssistantTool;
        this.materialChapterOutlineAssistantTool = materialChapterOutlineAssistantTool;
    }

    /**
     * 处理会话中等待用户确认的动作；没有 pending 或用户已经换话题时返回 notHandled。
     */
    public AssistantWorkflowResolution resolve(
            Long userId,
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode interactionMode,
            AssistantPendingDecision pendingDecision
    ) {
        if (session == null || !StringUtils.hasText(session.getPendingActionType())) {
            return AssistantWorkflowResolution.notHandled();
        }
        AssistantPendingActionPayload payload = sessionState.readPendingActionPayload(session);
        if (payload == null) {
            sessionState.clearPendingAction(session);
            return AssistantWorkflowResolution.notHandled();
        }

        String pendingActionType = session.getPendingActionType().trim().toUpperCase();
        String decision = pendingDecision == null ? null : pendingDecision.getDecision();
        boolean card = "ACTION_CONFIRMATION".equals(pendingActionType);
        // 即使规划器把单纯的文字确认误判为换题，也不能使当前卡片失效。
        if (card && cardDecisionText(userMessage) != null) return confirmationReminder(payload);
        if ("INTERRUPT".equals(decision)) {
            sessionState.clearPendingAction(session);
            return AssistantWorkflowResolution.notHandled();
        }
        if ("CANCEL".equals(decision)) {
            if (card) return confirmationReminder(payload);
            sessionState.clearPendingAction(session);
            return new AssistantWorkflowResolution(true, false, List.of(), "已取消这次配置，没有创建任务。", List.of());
        }
        if ("CLARIFY".equals(decision)) {
            if (card) return confirmationReminder(payload);
            return new AssistantWorkflowResolution(true, false, List.of(),
                    "请确认是继续上一次的配置，还是开始一个新请求？", List.of());
        }
        // 本轮禁用资料或已限定为多附件时，旧待办不能选择、绑定或检索单份资料。
        // 保留待办，交回主路由处理练习记录等独立请求。
        if (!AssistantPlanPolicy.allowed("material.search", session, structuredIntent)) {
            return AssistantWorkflowResolution.notHandled();
        }
        if (card) {
            return resolveActionConfirmation(userId, session, userMessage, structuredIntent, interactionMode, payload);
        }
        if (modeResolver.shouldInterruptPendingAction(
                pendingActionType,
                userMessage,
                structuredIntent,
                null,
                interactionMode,
                pendingDecision
        )) {
            sessionState.clearPendingAction(session);
            return AssistantWorkflowResolution.notHandled();
        }

        List<AssistantTool.ToolExecutionResult> executions = new ArrayList<>();
        List<Map<String, Object>> planSnapshot = new ArrayList<>();
        if ("MATERIAL_SELECTION".equals(pendingActionType)) {
            return resolveMaterialSelection(
                    userId, session, userMessage, structuredIntent, interactionMode, payload, executions, planSnapshot);
        }
        if ("QUESTION_CONFIG".equals(pendingActionType)) {
            updateSummaryConfiguration(payload, userMessage, structuredIntent);
            return resolveQuestionConfig(
                    userId, session, userMessage, structuredIntent, interactionMode, payload, executions, planSnapshot);
        }

        sessionState.clearPendingAction(session);
        return AssistantWorkflowResolution.notHandled();
    }

    /** 只匹配整句，避免把“确认前改成提纲”等编辑请求当成按钮操作。 */
    static String cardDecisionText(String message) {
        if (!StringUtils.hasText(message)) return null;
        String text = message.replaceAll("[\\s，。！!？?、,.]", "");
        if (text.matches("(?i)(请|帮我)?((先?不做了|算了)?取消(执行|这次(操作|总结|出题|任务))?"
                + "|这张(总结|出题|任务)?卡不用执行|算了|不用了|先?不做了|不要执行|停止|no)(吧|了|谢谢)?")) return "CANCEL";
        if (text.matches("(?i)(好的?|设置没问题|没问题)?(请|帮我)?"
                + "(确认|确认执行|执行|开始|开始执行|继续|好的?|可以|可以执行|没问题|就这样|同意|就?(按|照)这张卡(来|执行)"
                + "|yes|ok)(吧|了|谢谢)?")) return "CONTINUE";
        return null;
    }

    /** 文字确认不会触发副作用；只有专门的动作决定接口可以提交或取消固定预览。 */
    private AssistantWorkflowResolution resolveActionConfirmation(Long userId, AssistantSession session, String userMessage,
            AssistantStructuredIntent intent, AssistantInteractionMode interactionMode, AssistantPendingActionPayload payload) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (payload.getTasks() != null && payload.getTasks().stream().anyMatch(AssistantWritePreview::independent)) {
            if (AssistantTaskIntentParser.semantic(intent)) return confirmationReminder(payload);
            sessionState.clearPendingAction(session);
            return AssistantWorkflowResolution.notHandled();
        }

        boolean semantic = AssistantTaskIntentParser.semantic(intent);
        boolean newMaterial = StringUtils.hasText(taskIntentParser.extractMaterialQueryText(text, intent));
        if (semantic && newMaterial) {
            // 规划器有时会复述当前书名。换资料应走 INTERRUPT，标题不一致或旧卡缺少标题时先保留原卡。
            if (!AssistantPlanPolicy.sameTitle(payload.getMaterialTitle(), intent.getMaterialQuery())) {
                return new AssistantWorkflowResolution(true, false, List.of(),
                        "要继续修改当前资料的配置，还是换一份资料？如果要换，请告诉我新资料的完整标题。", List.of());
            }
            newMaterial = false;
        }
        boolean newTaskCommand = !semantic && AssistantToolSupport.containsAnyIgnoreCase(text,
                List.of("重新", "另外", "新建", "再帮我", "再生成", "换一份", "不要这个", "取消这个"));
        boolean summaryEdited = !newMaterial && !newTaskCommand && updateSummaryConfiguration(payload, text, intent);
        boolean configurationEdit = findQuestionTask(payload.getTasks()) != null && !newMaterial && !newTaskCommand
                && (semantic ? hasQuestionEdit(intent) : interactionMode == AssistantInteractionMode.TASK_CONFIG_REPLY
                    || Boolean.TRUE.equals(intent == null ? null : intent.getQuestionConfigReply())
                    || AssistantToolSupport.containsAnyIgnoreCase(text,
                        List.of("改为", "改成", "改一下", "调整", "单选", "多选", "判断", "简答", "题量", "难度", "知识点", "整份资料")));
        if (configurationEdit) {
            return resolveQuestionConfig(userId, session, text, intent, AssistantInteractionMode.TASK_CONFIG_REPLY,
                    payload, new ArrayList<>(), new ArrayList<>());
        }
        if (summaryEdited) {
            return taskWorkflowExecutor.executePlannedTasks(userId, session, payload.getMaterialId(), payload.getTasks(),
                    new ArrayList<>(), new ArrayList<>());
        }
        if (semantic) return confirmationReminder(payload);
        // 新请求和换题让旧卡片失效，由主路由重新规划；当前方法不调用任何任务提交接口。
        sessionState.clearPendingAction(session);
        return AssistantWorkflowResolution.notHandled();
    }

    private boolean hasQuestionEdit(AssistantStructuredIntent intent) {
        return intent.getQuestionCount() != null || intent.getSingleCount() != null || intent.getMultipleCount() != null
                || intent.getJudgeCount() != null || intent.getShortAnswerCount() != null || intent.getDifficultyLevel() != null
                || intent.getExclusiveQuestionType() != null || intent.getKnowledgePoints() != null
                || Boolean.TRUE.equals(intent.getDefaultChoice()) || intent.getQuestionModelName() != null;
    }

    private boolean updateSummaryConfiguration(AssistantPendingActionPayload payload, String text,
                                               AssistantStructuredIntent intent) {
        AssistantPlannedTask task = payload.getTasks() == null ? null : payload.getTasks().stream()
                .filter(item -> item != null && "SUMMARY".equalsIgnoreCase(item.getTaskType())).findFirst().orElse(null);
        if (task == null) return false;
        var edit = taskIntentParser.summaryChanges(text, intent);
        if (edit.summaryType() != null) task.setSummaryType(edit.summaryType());
        if (edit.saveAsNote() != null) task.setSaveAsNote(edit.saveAsNote());
        if (edit.modelName() != null) task.setModelName(edit.modelName());
        if (edit.temperature() != null) task.setTemperature(edit.temperature());
        return edit.summaryType() != null || edit.saveAsNote() != null || edit.modelName() != null || edit.temperature() != null;
    }

    AssistantWorkflowResolution confirmationReminder(AssistantPendingActionPayload payload) {
        String reply = "请使用动作卡片上的“确认执行”或“取消”按钮，文字回复不会执行或取消操作。";
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("actionId", payload.getActionId());
        return new AssistantWorkflowResolution(true, false,
                List.of(sessionState.waitingExecution("action.confirm", args, payload, reply)), reply,
                List.of(Map.of("toolName", "action.confirm", "reason", "等待动作卡片按钮确认")));
    }

    private AssistantPlannedTask findQuestionTask(List<AssistantPlannedTask> tasks) {
        if (tasks == null) return null;
        return tasks.stream().filter(task -> task != null && "QUESTION_GENERATE".equalsIgnoreCase(task.getTaskType()))
                .filter(task -> Boolean.TRUE.equals(task.getRequiresQuestionTypeConfirmation())).findFirst()
                .orElseGet(() -> tasks.stream().filter(task -> task != null && "QUESTION_GENERATE".equalsIgnoreCase(task.getTaskType()))
                        .findFirst().orElse(null));
    }

    private void replaceQuestionTask(AssistantPendingActionPayload payload, AssistantPlannedTask previous, AssistantPlannedTask replacement) {
        if (replacement == null) return;
        List<AssistantPlannedTask> tasks = new ArrayList<>(payload.getTasks() == null ? List.of() : payload.getTasks());
        int index = tasks.indexOf(previous);
        if (index >= 0) tasks.set(index, replacement);
        else tasks.add(replacement);
        payload.setTasks(tasks);
    }

    /**
     * 等待用户选择资料。
     */
    private AssistantWorkflowResolution resolveMaterialSelection(
            Long userId,
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode interactionMode,
            AssistantPendingActionPayload payload,
            List<AssistantTool.ToolExecutionResult> executions,
            List<Map<String, Object>> planSnapshot
    ) {
        Long selectedMaterialId = taskIntentParser.resolveMaterialCandidateSelection(
                userMessage,
                payload.getMaterialCandidates(),
                structuredIntent
        );
        if (selectedMaterialId == null && structuredIntent != null && structuredIntent.getSelectedMaterialId() != null) {
            return new AssistantWorkflowResolution(true, false, executions, "请从当前候选资料中重新选择一份。", planSnapshot);
        }
        // 用户可以在选择候选或补充书名时同时改配置。只应用本轮的显式参数，避免把标题当成题型。
        boolean edited = false;
        if (AssistantTaskIntentParser.semantic(structuredIntent)) {
            edited = updateSummaryConfiguration(payload, userMessage, structuredIntent);
            AssistantPlannedTask question = findQuestionTask(payload.getTasks());
            if (question != null && hasQuestionEdit(structuredIntent)) {
                var edit = taskIntentParser.resolveQuestionConfigReply(userMessage, question, structuredIntent);
                if (edit.task() == null || (!edit.resolved() && !Boolean.TRUE.equals(edit.task().getRequiresQuestionTypeConfirmation()))) {
                    return new AssistantWorkflowResolution(true, false, executions, edit.promptText(), planSnapshot);
                }
                replaceQuestionTask(payload, question, edit.task());
                edited = true;
            }
        }
        if (selectedMaterialId != null) {
            return confirmMaterialAndContinue(
                    userId, session, payload, selectedMaterialId,
                    resolveMaterialTitle(payload, selectedMaterialId), executions, planSnapshot);
        }

        String materialQuery = taskIntentParser.extractMaterialQueryText(userMessage, structuredIntent);
        if (StringUtils.hasText(materialQuery)) {
            AssistantTool.ToolExecutionResult searchExecution = materialSearchAssistantTool.search(userId, materialQuery);
            executions.add(searchExecution);
            planSnapshot.add(Map.of("toolName", "material.search", "reason", "根据用户补充的资料标题继续定位"));
            if ("FAILED".equalsIgnoreCase(searchExecution.status())) {
                return new AssistantWorkflowResolution(true, false, executions, searchExecution.errorMessage(), planSnapshot);
            }

            AssistantMaterialSearchResult searchResult = sessionState.readMaterialSearchResult(searchExecution.toolResultJson());
            if (searchResult != null && searchResult.getSelectedMaterialId() != null) {
                return confirmMaterialAndContinue(
                        userId, session, payload, searchResult.getSelectedMaterialId(),
                        searchResult.getSelectedMaterialTitle(), executions, planSnapshot);
            }

            AssistantPendingActionPayload updatedPayload = AssistantPendingActionPayload.builder()
                    .promptText(searchExecution.summaryText())
                    .materialQuery(materialQuery)
                    .materialCandidates(searchResult == null ? List.of() : searchResult.getCandidates())
                    .followUpActionType(payload.getFollowUpActionType())
                    .followUpUserMessage(payload.getFollowUpUserMessage())
                    .studyQuery(payload.getStudyQuery())
                    .chapterKeyword(payload.getChapterKeyword())
                    .tasks(payload.getTasks())
                    .build();
            sessionState.savePendingAction(session, "MATERIAL_SELECTION", updatedPayload);
            return new AssistantWorkflowResolution(true, false, executions, searchExecution.summaryText(), planSnapshot);
        }

        if (edited) {
            sessionState.savePendingAction(session, "MATERIAL_SELECTION", payload);
        } else if (modeResolver.shouldBypassPendingAction("MATERIAL_SELECTION", interactionMode)) {
            sessionState.clearPendingAction(session);
            return AssistantWorkflowResolution.notHandled();
        }
        String promptText = StringUtils.hasText(payload.getPromptText())
                ? payload.getPromptText()
                : "我还没确认你指的是哪份资料。你可以直接回复序号、资料ID（例如 #7），或者把资料标题说完整一点。";
        executions.add(sessionState.waitingExecution(
                "material.search",
                Map.of("pending", true),
                payload,
                promptText
        ));
        planSnapshot.add(Map.of("toolName", "material.search", "reason", "等待用户确认具体资料"));
        return new AssistantWorkflowResolution(true, false, executions, promptText, planSnapshot);
    }

    /**
     * 资料已经确定：绑定上下文、记录一条 material.select 结果，然后执行后续动作或挂起的任务。
     */
    private AssistantWorkflowResolution confirmMaterialAndContinue(
            Long userId,
            AssistantSession session,
            AssistantPendingActionPayload payload,
            Long materialId,
            String materialTitle,
            List<AssistantTool.ToolExecutionResult> executions,
            List<Map<String, Object>> planSnapshot
    ) {
        sessionState.bindMaterialContext(session, materialId);
        String selectionSummary = StringUtils.hasText(materialTitle)
                ? "已确认资料《%s》，后续我会按这份资料继续。".formatted(materialTitle)
                : "已确认当前资料，后续我会按这份资料继续。";
        executions.add(sessionState.infoExecution(
                "material.select",
                Map.of("materialId", materialId),
                buildMaterialSelectionResult(materialId, materialTitle),
                selectionSummary
        ));
        sessionState.clearPendingAction(session);
        AssistantWorkflowResolution followUpResolution = executePendingFollowUp(userId, session, payload, executions, planSnapshot);
        if (followUpResolution.handled()) {
            return followUpResolution;
        }
        if (payload.getTasks() == null || payload.getTasks().isEmpty()) {
            return new AssistantWorkflowResolution(true, false, executions, selectionSummary, planSnapshot);
        }
        return taskWorkflowExecutor.executePlannedTasks(userId, session, materialId, payload.getTasks(), executions, planSnapshot);
    }

    /**
     * 等待用户确认出题配置。
     */
    private AssistantWorkflowResolution resolveQuestionConfig(
            Long userId,
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode interactionMode,
            AssistantPendingActionPayload payload,
            List<AssistantTool.ToolExecutionResult> executions,
            List<Map<String, Object>> planSnapshot
    ) {
        AssistantPlannedTask pendingQuestionTask = findQuestionTask(payload.getTasks());
        AssistantWorkflowResolution materialDisambiguationResolution = resolveMaterialDisambiguationDuringQuestionConfig(
                userId, session, userMessage, structuredIntent, payload, executions, planSnapshot);
        if (materialDisambiguationResolution.handled()) {
            return materialDisambiguationResolution;
        }
        AssistantTaskIntentParser.QuestionConfigResolution resolution =
                taskIntentParser.resolveQuestionConfigReply(userMessage, pendingQuestionTask, structuredIntent);
        if (!resolution.resolved()) {
            // 单项参数合法，合并后仍可能超限。卡片解析成功前不把局部改动写回会话。
            if (StringUtils.hasText(payload.getActionId()) && (resolution.task() == null
                    || !Boolean.TRUE.equals(resolution.task().getRequiresQuestionTypeConfirmation()))) {
                String reason = StringUtils.hasText(resolution.promptText())
                        ? resolution.promptText() : "请确认题型和题量。";
                return new AssistantWorkflowResolution(true, false, executions, reason + "原确认卡已保留。", planSnapshot);
            }
            if (modeResolver.shouldBypassPendingAction("QUESTION_CONFIG", interactionMode)) {
                sessionState.clearPendingAction(session);
                return AssistantWorkflowResolution.notHandled();
            }
            if (resolution.task() != null) {
                replaceQuestionTask(payload, pendingQuestionTask, resolution.task());
            }
            String promptText = StringUtils.hasText(resolution.promptText())
                    ? resolution.promptText()
                    : taskIntentParser.buildQuestionConfigPrompt(pendingQuestionTask);
            payload.setActionId(null);
            payload.setPromptText(promptText);
            sessionState.savePendingAction(session, "QUESTION_CONFIG", payload);
            executions.add(sessionState.waitingExecution(
                    "task.submit_question_generate",
                    Map.of("pending", true),
                    payload,
                    promptText
            ));
            planSnapshot.add(Map.of("toolName", "task.submit_question_generate", "reason", "等待用户补充题型配置"));
            return new AssistantWorkflowResolution(true, false, executions, promptText, planSnapshot);
        }

        Long materialId = payload.getMaterialId() != null ? payload.getMaterialId() : AssistantToolSupport.resolveMaterialId(session);
        if (materialId != null) {
            sessionState.bindMaterialContext(session, materialId);
        }
        replaceQuestionTask(payload, pendingQuestionTask, resolution.task());
        return taskWorkflowExecutor.executePlannedTasks(userId, session, materialId, payload.getTasks(), executions, planSnapshot);
    }

    /**
     * 在等待出题配置时，如果用户转而质疑资料选择，则优先处理资料歧义。
     */
    private AssistantWorkflowResolution resolveMaterialDisambiguationDuringQuestionConfig(
            Long userId,
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantPendingActionPayload payload,
            List<AssistantTool.ToolExecutionResult> executions,
            List<Map<String, Object>> planSnapshot
    ) {
        boolean materialDisambiguation = Boolean.TRUE.equals(structuredIntent == null ? null : structuredIntent.getMaterialDisambiguation())
                || (!AssistantTaskIntentParser.semantic(structuredIntent) && taskIntentParser.looksLikeMaterialAmbiguityChallenge(userMessage));
        String materialQuery = taskIntentParser.extractMaterialQueryText(userMessage, structuredIntent);
        if (payload.getMaterialId() == null && StringUtils.hasText(materialQuery)) {
            materialDisambiguation = true;
        }
        if (!materialDisambiguation || !StringUtils.hasText(materialQuery)) {
            return AssistantWorkflowResolution.notHandled();
        }

        AssistantTool.ToolExecutionResult searchExecution = materialSearchAssistantTool.search(userId, materialQuery);
        executions.add(searchExecution);
        planSnapshot.add(Map.of("toolName", "material.search", "reason", "用户在补题型阶段转而澄清资料定位"));
        if ("FAILED".equalsIgnoreCase(searchExecution.status())) {
            return new AssistantWorkflowResolution(true, false, executions, searchExecution.errorMessage(), planSnapshot);
        }

        AssistantMaterialSearchResult searchResult = sessionState.readMaterialSearchResult(searchExecution.toolResultJson());
        if (searchResult != null && searchResult.getSelectedMaterialId() != null) {
            sessionState.bindMaterialContext(session, searchResult.getSelectedMaterialId());
            payload.setMaterialId(searchResult.getSelectedMaterialId());
            String promptText = taskIntentParser.buildQuestionConfigPrompt(findQuestionTask(payload.getTasks()));
            payload.setPromptText(promptText);
            sessionState.savePendingAction(session, "QUESTION_CONFIG", payload);
            return new AssistantWorkflowResolution(
                    true,
                    false,
                    executions,
                    searchExecution.summaryText() + System.lineSeparator() + promptText,
                    planSnapshot
            );
        }

        sessionState.clearMaterialContext(session);
        sessionState.savePendingAction(session, "MATERIAL_SELECTION", AssistantPendingActionPayload.builder()
                .promptText(searchExecution.summaryText())
                .materialQuery(materialQuery)
                .materialCandidates(searchResult == null ? List.of() : searchResult.getCandidates())
                .tasks(payload.getTasks())
                .build());
        return new AssistantWorkflowResolution(true, false, executions, searchExecution.summaryText(), planSnapshot);
    }

    /**
     * 用户完成资料确认后，继续执行之前被打断的动作（查看章节目录 / 回答学习问题）。
     */
    private AssistantWorkflowResolution executePendingFollowUp(
            Long userId,
            AssistantSession session,
            AssistantPendingActionPayload payload,
            List<AssistantTool.ToolExecutionResult> executions,
            List<Map<String, Object>> planSnapshot
    ) {
        if (payload == null || !StringUtils.hasText(payload.getFollowUpActionType())) {
            return AssistantWorkflowResolution.notHandled();
        }
        String followUpActionType = payload.getFollowUpActionType().trim().toUpperCase();
        if ("CHAPTER_BROWSE".equals(followUpActionType)) {
            planSnapshot.add(Map.of("toolName", "material.chapter_outline", "reason", "已确认资料，继续展开章节目录"));
            AssistantStructuredIntent structuredIntent = AssistantStructuredIntent.builder()
                    .chapterBrowse(true)
                    .chapterKeyword(payload.getChapterKeyword())
                    .build();
            AssistantTool.ToolExecutionResult execution = materialChapterOutlineAssistantTool.execute(
                    new AssistantTool.ToolContext(
                            userId,
                            session,
                            StringUtils.hasText(payload.getChapterKeyword()) ? payload.getChapterKeyword() : "查看章节目录",
                            null,
                            structuredIntent
                    )
            );
            executions.add(execution);
            return new AssistantWorkflowResolution(true, false, executions, execution.summaryText(), planSnapshot);
        }
        if ("STUDY_QA".equals(followUpActionType)) {
            String followUpMessage = StringUtils.hasText(payload.getFollowUpUserMessage())
                    ? payload.getFollowUpUserMessage()
                    : "继续回答当前资料问题";
            String effectiveQuery = StringUtils.hasText(payload.getStudyQuery())
                    ? payload.getStudyQuery().trim()
                    : modeResolver.resolveStudyQaQuery(followUpMessage, payload.getMaterialQuery());
            String toolMessage = StringUtils.hasText(effectiveQuery) ? effectiveQuery : followUpMessage;
            String toolName = modeResolver.isMaterialDetailQuestion(followUpMessage) ? "material.detail" : "rag.retrieve";
            String reason = "已确认资料，继续回答用户刚才的问题";
            AssistantTool.ToolExecutionResult execution = toolExecution.executeToolByName(
                    toolName,
                    userId,
                    session,
                    toolMessage,
                    null,
                    AssistantStructuredIntent.builder().studyQuery(effectiveQuery).build()
            );
            if (execution == null) {
                return new AssistantWorkflowResolution(true, false, executions, "资料已确认，但我这边暂时还没继续执行后续回答。你可以再问我一次。", planSnapshot);
            }
            planSnapshot.add(Map.of("toolName", toolName, "reason", reason));
            executions.add(execution);
            return new AssistantWorkflowResolution(true, modelPolicy.shouldUseAiModel(), executions, null, planSnapshot);
        }
        return AssistantWorkflowResolution.notHandled();
    }

    private String resolveMaterialTitle(AssistantPendingActionPayload payload, Long materialId) {
        if (payload == null || materialId == null || payload.getMaterialCandidates() == null) {
            return null;
        }
        return payload.getMaterialCandidates().stream()
                .filter(candidate -> materialId.equals(candidate.getId()))
                .map(AssistantMaterialCandidate::getTitle)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> buildMaterialSelectionResult(Long materialId, String materialTitle) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("materialId", materialId);
        result.put("materialTitle", materialTitle);
        return result;
    }
}
