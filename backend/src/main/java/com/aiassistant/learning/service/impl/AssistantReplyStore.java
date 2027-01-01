package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantToolCall;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantAgentResult;
import com.aiassistant.learning.service.assistant.AssistantTool;
import java.util.ArrayList;
import java.util.List;
import org.springframework.util.StringUtils;

/** 两个对话入口共用的回复与工具记录写入。工具记录始终关联本次回复版本。 */
final class AssistantReplyStore {
    private final AssistantMessageMapper assistantMessageMapper;
    private final AssistantToolCallMapper assistantToolCallMapper;

    AssistantReplyStore(AssistantMessageMapper assistantMessageMapper, AssistantToolCallMapper assistantToolCallMapper) {
        this.assistantMessageMapper = assistantMessageMapper;
        this.assistantToolCallMapper = assistantToolCallMapper;
    }

    record Saved(AssistantMessage message, List<AssistantToolCall> toolCalls) {}

    Saved save(Long userId, Long sessionId, Long userMessageId, String input,
               AssistantAgentResult result, String messageType) {
        AssistantMessage assistantMessage = new AssistantMessage();
        assistantMessage.setSessionId(sessionId);
        assistantMessage.setUserId(userId);
        assistantMessage.setReplyToMessageId(userMessageId);
        assistantMessage.setRole("ASSISTANT");
        assistantMessage.setMessageType(messageType);
        assistantMessage.setContentText(result.assistantReply());
        assistantMessage.setReasoningJson(result.reasoningJson());
        assistantMessage.setToolPlanJson(result.toolPlanJson());
        assistantMessage.setModelName(result.modelName());
        assistantMessage.setTokenInput(estimateTokens(input));
        assistantMessage.setTokenOutput(estimateTokens(result.assistantReply()));
        assistantMessageMapper.insert(assistantMessage);

        List<AssistantToolCall> toolCalls = saveToolCalls(sessionId, assistantMessage.getId(), result.toolExecutions());
        return new Saved(assistantMessage, toolCalls);
    }

    /**
     * 保存本轮工具调用记录。
     */
    private List<AssistantToolCall> saveToolCalls(
            Long sessionId,
            Long assistantMessageId,
            List<AssistantTool.ToolExecutionResult> executions
    ) {
        if (executions == null || executions.isEmpty()) {
            return List.of();
        }
        List<AssistantToolCall> toolCalls = new ArrayList<>();
        for (AssistantTool.ToolExecutionResult execution : executions) {
            AssistantToolCall toolCall = new AssistantToolCall();
            toolCall.setSessionId(sessionId);
            toolCall.setMessageId(assistantMessageId);
            toolCall.setToolName(execution.toolName());
            toolCall.setToolArgsJson(execution.toolArgsJson());
            toolCall.setToolResultJson(execution.toolResultJson());
            toolCall.setSummaryText(execution.summaryText());
            toolCall.setStatus(execution.status());
            toolCall.setErrorMessage(execution.errorMessage());
            toolCall.setStartedAt(execution.startedAt());
            toolCall.setFinishedAt(execution.finishedAt());
            assistantToolCallMapper.insert(toolCall);
            toolCalls.add(toolCall);
        }
        return toolCalls;
    }

    /**
     * 粗略估算 token。
     */
    static int estimateTokens(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return Math.max(1, text.trim().length() / 4);
    }
}
