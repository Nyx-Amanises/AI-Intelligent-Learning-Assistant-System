package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.AssistantToolCall;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantTool;
import com.aiassistant.learning.vo.assistant.AssistantChatReplyVO;
import com.aiassistant.learning.vo.assistant.AssistantMessageVO;
import com.aiassistant.learning.vo.assistant.AssistantRelevantMemoryVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionDetailVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionPageVO;
import com.aiassistant.learning.vo.assistant.AssistantToolCallVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.util.StringUtils;

/** 会话列表、消息分页及回复展示。调用方在读取详情前校验会话归属。 */
final class AssistantSessionViews {
    private final AssistantSessionMapper assistantSessionMapper;
    private final AssistantMessageMapper assistantMessageMapper;
    private final AssistantToolCallMapper assistantToolCallMapper;
    private final ObjectMapper objectMapper;

    AssistantSessionViews(AssistantSessionMapper assistantSessionMapper, AssistantMessageMapper assistantMessageMapper,
                          AssistantToolCallMapper assistantToolCallMapper, ObjectMapper objectMapper) {
        this.assistantSessionMapper = assistantSessionMapper;
        this.assistantMessageMapper = assistantMessageMapper;
        this.assistantToolCallMapper = assistantToolCallMapper;
        this.objectMapper = objectMapper;
    }

    PageVO<AssistantSessionPageVO> pageSessions(Long userId, Long current, Long size) {
        Page<AssistantSession> page = assistantSessionMapper.selectPage(
                new Page<>(current, size),
                new LambdaQueryWrapper<AssistantSession>()
                        .select(AssistantSession::getId, AssistantSession::getTitle, AssistantSession::getStatus,
                                AssistantSession::getPinned, AssistantSession::getCurrentContextType,
                                AssistantSession::getCurrentContextId, AssistantSession::getLastMessageAt,
                                AssistantSession::getCreatedAt)
                        .eq(AssistantSession::getUserId, userId)
                        .orderByDesc(AssistantSession::getPinned)
                        .orderByDesc(AssistantSession::getLastMessageAt)
                        .orderByDesc(AssistantSession::getCreatedAt)
                        .orderByDesc(AssistantSession::getId)
        );
        Map<Long, AssistantMessage> latestMessageMap = loadLatestMessages(userId, page.getRecords().stream()
                .map(AssistantSession::getId)
                .toList());
        List<AssistantSessionPageVO> records = page.getRecords().stream()
                .map(session -> {
                    AssistantMessage latestMessage = latestMessageMap.get(session.getId());
                    return AssistantSessionPageVO.builder()
                            .id(session.getId())
                            .title(session.getTitle())
                            .status(session.getStatus())
                            .pinned(session.getPinned())
                            .currentContextType(session.getCurrentContextType())
                            .currentContextId(session.getCurrentContextId())
                            .lastMessagePreview(latestMessage == null ? null : abbreviate(latestMessage.getContentText(), 80))
                            .lastMessageAt(session.getLastMessageAt())
                            .createdAt(session.getCreatedAt())
                            .build();
                })
                .toList();
        return PageVO.<AssistantSessionPageVO>builder()
                .current(page.getCurrent())
                .size(page.getSize())
                .total(page.getTotal())
                .pages(page.getPages())
                .records(records)
                .build();
    }

    /**
     * 读取最近消息，按时间正序返回。
     */
    AssistantSessionDetailVO loadMessagePage(AssistantSession session, Integer messageLimit, Long beforeMessageId) {
        int limit = messageLimit == null || messageLimit <= 0 ? 30 : Math.min(messageLimit, 100);
        List<AssistantMessage> rows = assistantMessageMapper.selectList(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getUserId, session.getUserId())
                .eq(AssistantMessage::getSessionId, session.getId())
                .lt(beforeMessageId != null, AssistantMessage::getId, beforeMessageId)
                .orderByDesc(AssistantMessage::getId)
                .last("limit " + (limit + 1)));
        List<AssistantMessage> messages = rows.stream().limit(limit)
                .sorted(Comparator.comparing(AssistantMessage::getId))
                .toList();
        var detail = buildSessionDetail(session, messages, loadPageToolCalls(session.getId(), messages));
        detail.setHasMoreMessages(rows.size() > limit);
        return detail;
    }

    /**
     * 新轨迹按回复版本关联，兼容旧轨迹按原问题关联及原问题在上一页的情况。
     */
    private List<AssistantToolCall> loadPageToolCalls(Long sessionId, List<AssistantMessage> messages) {
        if (messages.isEmpty()) return List.of();
        var messageIds = new LinkedHashSet<Long>();
        for (AssistantMessage message : messages) {
            messageIds.add(message.getId());
            if (message.getReplyToMessageId() != null) messageIds.add(message.getReplyToMessageId());
        }
        return assistantToolCallMapper.selectList(new LambdaQueryWrapper<AssistantToolCall>()
                .eq(AssistantToolCall::getSessionId, sessionId)
                .in(AssistantToolCall::getMessageId, messageIds)
                .orderByAsc(AssistantToolCall::getId));
    }

    /**
     * 批量加载每个会话的最近一条消息。
     */
    private Map<Long, AssistantMessage> loadLatestMessages(Long userId, List<Long> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return Map.of();
        }
        List<AssistantMessage> messages = assistantMessageMapper.selectLatestPreviews(userId, sessionIds);
        Map<Long, AssistantMessage> latestMessageMap = new LinkedHashMap<>();
        for (AssistantMessage message : messages) {
            latestMessageMap.putIfAbsent(message.getSessionId(), message);
        }
        return latestMessageMap;
    }

    /**
     * 组装会话详情 VO。
     */
    AssistantSessionDetailVO buildSessionDetail(
            AssistantSession session,
            List<AssistantMessage> messages,
            List<AssistantToolCall> toolCalls
    ) {
        return AssistantSessionDetailVO.builder()
                .id(session.getId())
                .title(session.getTitle())
                .status(session.getStatus())
                .pinned(session.getPinned())
                .currentContextType(session.getCurrentContextType())
                .currentContextId(session.getCurrentContextId())
                .currentMaterialId(session.getCurrentMaterialId())
                .currentMaterialIds(session.boundMaterialIds())
                .currentQuestionSetId(session.getCurrentQuestionSetId())
                .currentPracticeSessionId(session.getCurrentPracticeSessionId())
                .lastMessageAt(session.getLastMessageAt())
                .createdAt(session.getCreatedAt())
                .updatedAt(session.getUpdatedAt())
                .messages(messages.stream().map(this::toMessageVO).toList())
                .recentToolCalls(toolCalls.stream().map(this::toToolCallVO).toList())
                .build();
    }

    /**
     * 消息实体转展示对象。
     */
    AssistantMessageVO toMessageVO(AssistantMessage message) {
        return AssistantMessageVO.builder()
                .id(message.getId())
                .replyToMessageId(message.getReplyToMessageId())
                .role(message.getRole())
                .messageType(message.getMessageType())
                .contentText(message.getContentText())
                .replay(AssistantMessageReplay.read(objectMapper, message))
                .reasoningJson(message.getReasoningJson())
                .toolPlanJson(message.getToolPlanJson())
                .modelName(message.getModelName())
                .tokenInput(message.getTokenInput())
                .tokenOutput(message.getTokenOutput())
                .feedback(message.getFeedback())
                .feedbackAt(message.getFeedbackAt())
                .createdAt(message.getCreatedAt())
                .build();
    }

    /**
     * 工具调用实体转展示对象。
     */
    private AssistantToolCallVO toToolCallVO(AssistantToolCall toolCall) {
        return AssistantToolCallVO.builder()
                .id(toolCall.getId())
                .messageId(toolCall.getMessageId())
                .toolName(toolCall.getToolName())
                .toolArgsJson(toolCall.getToolArgsJson())
                .toolResultJson(toolCall.getToolResultJson())
                .summaryText(toolCall.getSummaryText())
                .status(toolCall.getStatus())
                .errorMessage(toolCall.getErrorMessage())
                .startedAt(toolCall.getStartedAt())
                .finishedAt(toolCall.getFinishedAt())
                .createdAt(toolCall.getCreatedAt())
                .build();
    }

    /**
     * 将还未入库的工具执行结果转换成预览 VO。
     */
    private AssistantToolCallVO toPreviewToolCallVO(AssistantTool.ToolExecutionResult execution) {
        return AssistantToolCallVO.builder()
                .toolName(execution.toolName())
                .toolArgsJson(execution.toolArgsJson())
                .toolResultJson(execution.toolResultJson())
                .summaryText(execution.summaryText())
                .status(execution.status())
                .errorMessage(execution.errorMessage())
                .startedAt(execution.startedAt())
                .finishedAt(execution.finishedAt())
                .build();
    }

    /**
     * 将编排器使用的记忆转换成前端展示对象。
     */
    private List<AssistantRelevantMemoryVO> toRelevantMemoryVOList(List<AssistantAgentOrchestrator.MemoryUsage> memoryUsages) {
        if (memoryUsages == null || memoryUsages.isEmpty()) {
            return List.of();
        }
        return memoryUsages.stream()
                .map(memory -> AssistantRelevantMemoryVO.builder()
                        .id(memory.id())
                        .memoryScope(memory.memoryScope())
                        .memoryType(memory.memoryType())
                        .topicName(memory.topicName())
                        .summaryText(memory.summaryText())
                        .build())
                .toList();
    }

    /**
     * 组装聊天回复 VO。
     */
    AssistantChatReplyVO buildChatReplyVO(
            AssistantSession session,
            AssistantMessage userMessage,
            AssistantMessage assistantMessage,
            List<AssistantToolCall> toolCalls,
            List<AssistantAgentOrchestrator.MemoryUsage> usedMemories
    ) {
        return AssistantChatReplyVO.builder()
                .sessionId(session.getId())
                .sessionTitle(session.getTitle())
                .userMessage(toMessageVO(userMessage))
                .assistantMessage(toMessageVO(assistantMessage))
                .toolCalls(toolCalls.stream().map(this::toToolCallVO).toList())
                .usedMemories(toRelevantMemoryVOList(usedMemories))
                .build();
    }

    /**
     * 构造 SSE 的会话事件。
     */
    Map<String, Object> buildSessionEventPayload(AssistantSession session, AssistantMessage userMessage) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "session");
        payload.put("sessionId", session.getId());
        payload.put("sessionTitle", session.getTitle());
        payload.put("currentContextType", session.getCurrentContextType());
        payload.put("currentContextId", session.getCurrentContextId());
        payload.put("currentMaterialId", session.getCurrentMaterialId());
        payload.put("currentMaterialIds", session.boundMaterialIds());
        payload.put("userMessage", toMessageVO(userMessage));
        return payload;
    }

    /**
     * 构造 SSE 的追踪事件，包含工具调用、模型和记忆信息。
     */
    Map<String, Object> buildTraceEventPayload(AssistantAgentOrchestrator.AssistantPreparedResult preparedResult) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "trace");
        payload.put("modelName", preparedResult.modelName());
        payload.put("reasoningJson", preparedResult.reasoningJson());
        payload.put("toolPlanJson", preparedResult.toolPlanJson());
        payload.put("toolCalls", preparedResult.toolExecutions().stream().map(this::toPreviewToolCallVO).toList());
        payload.put("usedMemories", toRelevantMemoryVOList(preparedResult.usedMemories()));
        return payload;
    }

    /**
     * 生成消息预览文本。
     */
    private String abbreviate(String text, int maxLength) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength) + "...";
    }
}
