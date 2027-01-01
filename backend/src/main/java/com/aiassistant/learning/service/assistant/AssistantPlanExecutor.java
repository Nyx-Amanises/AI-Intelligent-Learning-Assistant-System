package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.ToolStepEvent;
import com.aiassistant.learning.service.assistant.AssistantTool.ToolExecutionResult;
import com.aiassistant.learning.service.assistant.AssistantToolPlan.ToolCall;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.util.StringUtils;

/** 按序收集各项只读结果，再将有依赖的任务交给原有预览工作流。每轮至多一张固定确认卡。 */
record AssistantPlanExecutor(AssistantToolExecutionSupport tools, AssistantTaskWorkflowExecutor tasks,
        AssistantStudyQaWorkflowHandler study, AssistantModelPolicy model, AssistantSessionStateSupport state) {

    static boolean materialMode(AssistantInteractionMode mode) {
        return switch (mode) {
            case STUDY_QA, MATERIAL_BROWSE, CHAPTER_BROWSE, CONTEXT_CHALLENGE, RESOURCE_RECOMMEND, RESOURCE_ACTION -> true;
            default -> false;
        };
    }

    AssistantWorkflowResolution execute(Long userId, AssistantSession session, String message, String modelName,
            AssistantStructuredIntent intent, AssistantToolPlan plan, AssistantInteractionMode mode,
            List<ChatMessage> history, Consumer<ToolStepEvent> listener) {
        boolean group = AssistantPlanPolicy.group(session);
        boolean exclude = Boolean.TRUE.equals(intent.getExcludeMaterials());
        var calls = new ArrayList<>(plan.getToolCalls());
        if (!plan.isSemantic() && calls.isEmpty()) {
            // 仅降级时根据明确的独立业务请求安排读取。无法识别的附件问答仍限定在原附件。
            if (group && !exclude && (materialMode(mode) || mode == AssistantInteractionMode.UNKNOWN
                    || AssistantToolSupport.containsAnyIgnoreCase(message, List.of("比较", "对比", "比较一下", "两份讲义")))) {
                calls.add(ToolCall.builder().toolName("rag.retrieve").build());
            }
            if (!materialMode(mode)) {
                tools.planTools(session, message, mode).stream().filter(p -> !AssistantPlanPolicy.materialTool(p.toolName()))
                        .map(p -> ToolCall.builder().toolName(p.toolName()).build()).forEach(calls::add);
            }
        }
        boolean create = mode == AssistantInteractionMode.TASK_CREATE;
        boolean studyWorkflow = !group && !exclude && mode == AssistantInteractionMode.STUDY_QA
                && (calls.isEmpty() || calls.stream().anyMatch(c -> "rag.retrieve".equals(c.getToolName())
                        || "material.search".equals(c.getToolName()) || "material.detail".equals(c.getToolName())));
        boolean onlySearch = calls.size() == 1 && "material.search".equals(calls.get(0).getToolName());
        if (!group && !exclude && !create && !studyWorkflow
                && (onlySearch || (mode == AssistantInteractionMode.CONTEXT_CHALLENGE && calls.isEmpty()))) {
            var result = study.handleContextChallenge(userId, session, message, intent);
            AssistantToolExecutionSupport.emitCompletedSteps(listener, result.executions(), 1);
            return result;
        }
        List<ToolExecutionResult> results = new ArrayList<>();
        Set<Object> seen = new HashSet<>();
        AssistantStructuredIntent write = null;
        boolean readGroup = false;
        boolean needsGroup = group && !exclude && (mode == AssistantInteractionMode.STUDY_QA
                || mode == AssistantInteractionMode.CHAPTER_BROWSE);
        boolean blockedResource = false;
        for (ToolCall call : calls) {
            String name = call.getToolName();
            if (name.startsWith("task.submit_")) continue;
            if (!AssistantPlanPolicy.allowed(name, session, intent)) {
                if (group && !exclude && name.startsWith("material.")) needsGroup = true;
                if ("study_resource.action".equals(name)) blockedResource = true;
                continue;
            }
            if (!AssistantReActLoop.isReadOnlyToolCall(name, call.getArguments())) {
                if (plan.isSemantic()) write = tools.cloneIntentWithToolCall(intent, call);
                continue;
            }
            if (studyWorkflow && Set.of("rag.retrieve", "material.detail", "material.search").contains(name)) continue;
            if (create && "material.search".equals(name)) continue;
            if (!seen.add(List.of(name, call.getArguments()))) continue;
            if (group && "rag.retrieve".equals(name)) {
                if (readGroup) continue;
                readGroup = true;
            }
            ToolExecutionResult result = tools.executeToolWithArguments(name, call.getArguments(), userId, session,
                    message, modelName, intent, listener, 1, "r1-" + name + "-" + (results.size() + 1));
            if (group && "rag.retrieve".equals(name)) requireGroupResult(result);
            if (result == null) {
                String hint = "当前上下文无法执行“" + AssistantAgentOrchestrator.toolDisplayLabel(name) + "”，请补充目标信息。";
                result = state.waitingExecution(name, Map.of(), Map.of(), hint);
            }
            results.add(result);
        }
        if (needsGroup && !readGroup && results.size() < 4) {
            var result = tools.executeToolByName("rag.retrieve", userId, session, message, modelName, intent,
                    listener, 1, "r1-rag.retrieve");
            requireGroupResult(result);
            results.add(result);
        }
        if (studyWorkflow) {
            var resolution = study.handleStudyQa(userId, session, message, modelName, intent);
            AssistantToolExecutionSupport.emitCompletedSteps(listener, resolution.executions(), 1);
            if (results.isEmpty() && write == null && !blockedResource) return resolution;
            results.addAll(resolution.executions());
            if (!resolution.useModel()) {
                String text = resolution.replyText();
                if (write != null) text = (text == null ? "" : text + "\n") + "写入尚未执行，请先完成资料问答。";
                return combined(results, text, false);
            }
        }
        if (blockedResource) return combined(results, "当前资料范围不包含公共资源，请先解除附件或检索限制。", false);
        if (create) {
            if (group || exclude) return combined(results, "生成任务需要一份明确的资料。请单独选择要使用的资料后再试。", false);
            if (intent.getWrongPointCount() != null) {
                var points = results.stream().flatMap(r -> state.wrongPoints(r, intent.getWrongPointCount()).stream())
                        .distinct().limit(intent.getWrongPointCount()).toList();
                if (points.isEmpty()) return combined(results, "没有查到可用于出题的错题知识点，请指定范围后再继续。", false);
                intent.setKnowledgePoints(points);
            }
        }
        if (write != null && "SAVE".equals(write.getNoteAction()) && !StringUtils.hasText(write.getNoteContent())
                && (studyWorkflow || !results.isEmpty())) {
            // 本轮答案还没有生成，不能把历史回答当成此次查询的结果保存。
            String hint = "笔记尚未保存。请在收到本轮回答后说“把上一条回答保存为笔记”，再核对正文。";
            results.add(state.waitingExecution("note.personal", Map.of("action", "SAVE"), Map.of(), hint));
            return combined(results, hint, model.shouldUseAiModel());
        }
        if (create || write != null) {
            var resolution = create ? tasks.handleTaskCreation(userId, session, message, modelName, intent)
                    : tasks.previewWrite(userId, session, write, history);
            AssistantToolExecutionSupport.emitCompletedSteps(listener, resolution.executions(), 1);
            if (results.isEmpty() && resolution.handled()) return resolution;
            results.addAll(resolution.executions());
            boolean hasAnswer = results.stream().anyMatch(r -> "SUCCESS".equals(r.status())
                    && !"material.search".equals(r.toolName()) && !"wrong_question.analyze".equals(r.toolName()));
            boolean hasCard = results.stream().anyMatch(r -> "action.confirm".equals(r.toolName()));
            return combined(results, resolution.replyText(), hasAnswer && hasCard && model.shouldUseAiModel());
        }
        boolean allUnavailable = !results.isEmpty() && results.stream().noneMatch(r -> "SUCCESS".equals(r.status()));
        return combined(results, null, !allUnavailable && model.shouldUseAiModel());
    }

    private void requireGroupResult(ToolExecutionResult result) {
        if (result == null || !"SUCCESS".equals(result.status()))
            throw new BusinessException("无法检索本组附件，请在资料页检查解析状态，或重新选择附件。");
    }

    private AssistantWorkflowResolution combined(List<ToolExecutionResult> results, String text, boolean useModel) {
        List<String> summaries = results.stream().map(r -> StringUtils.hasText(r.summaryText()) ? r.summaryText() : r.errorMessage())
                .filter(StringUtils::hasText).distinct().toList();
        String reply = String.join("\n\n", summaries);
        if (StringUtils.hasText(text) && !summaries.contains(text)) reply = reply.isBlank() ? text : reply + "\n\n" + text;
        return new AssistantWorkflowResolution(true, useModel, results, reply,
                results.stream().map(r -> Map.of("toolName", r.toolName(), "status", r.status())).toList());
    }
}
