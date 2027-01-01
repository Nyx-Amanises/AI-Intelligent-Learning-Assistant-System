package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.dto.assistant.AssistantSessionCreateRequest;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.AssistantToolCall;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AssistantService;
import com.aiassistant.learning.service.assistant.AssistantActionService;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantAgentResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantContextBinder;
import com.aiassistant.learning.service.assistant.AssistantConversationHistory;
import com.aiassistant.learning.service.assistant.AssistantTool;
import com.aiassistant.learning.service.assistant.AssistantWebSearchService;
import com.aiassistant.learning.vo.assistant.AssistantChatReplyVO;
import com.aiassistant.learning.vo.assistant.AssistantMessageVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionDetailVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionPageVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 智能助手会话服务实现类。
 *
 * <p>负责保存会话消息、调用 Agent 编排器、处理流式 SSE 推送，并记录工具调用。</p>
 */
@Slf4j
@Service
public class AssistantServiceImpl implements AssistantService {

    /** 新建会话的默认标题。 */
    private static final String DEFAULT_SESSION_TITLE = "新对话";

    /** 助手会话 Mapper。 */
    private final AssistantSessionMapper assistantSessionMapper;
    /** 助手消息 Mapper。 */
    private final AssistantMessageMapper assistantMessageMapper;
    /** 工具调用记录 Mapper。 */
    private final AssistantToolCallMapper assistantToolCallMapper;
    /** Agent 编排器，负责意图识别、工具调用和提示词构造。 */
    private final AssistantAgentOrchestrator assistantAgentOrchestrator;
    private final AssistantConversationHistory conversationHistory;
    private final AssistantContextBinder contextBinder;
    private final AssistantActionService actionService;
    /** JSON 解析工具。 */
    private final ObjectMapper objectMapper;
    /** 流式回复使用独立的有界线程池（见 AsyncExecutorConfig），避免阻塞 Web 请求线程。 */
    private final Executor assistantStreamExecutor;
    private final AssistantSessionViews views;
    private final AssistantReplyStore replyStore;
    private final AssistantReplyGenerator replyGenerator;
    /** 短事务模板：确保多轮 LLM 工具调用不再持有 MySQL FOR UPDATE 行锁。 */
    private final TransactionTemplate transactionTemplate;

    public AssistantServiceImpl(
            AssistantSessionMapper assistantSessionMapper,
            AssistantMessageMapper assistantMessageMapper,
            AssistantToolCallMapper assistantToolCallMapper,
            AiChatService aiChatService,
            AssistantAgentOrchestrator assistantAgentOrchestrator,
            AssistantConversationHistory conversationHistory,
            AssistantContextBinder contextBinder,
            AssistantActionService actionService,
            ObjectMapper objectMapper,
            @Qualifier("assistantStreamExecutor") Executor assistantStreamExecutor
    ) {
        this(assistantSessionMapper, assistantMessageMapper, assistantToolCallMapper, aiChatService,
                assistantAgentOrchestrator, conversationHistory, contextBinder, actionService,
                objectMapper, assistantStreamExecutor, null, null);
    }

    public AssistantServiceImpl(
            AssistantSessionMapper assistantSessionMapper,
            AssistantMessageMapper assistantMessageMapper,
            AssistantToolCallMapper assistantToolCallMapper,
            AiChatService aiChatService,
            AssistantAgentOrchestrator assistantAgentOrchestrator,
            AssistantConversationHistory conversationHistory,
            AssistantContextBinder contextBinder,
            AssistantActionService actionService,
            ObjectMapper objectMapper,
            @Qualifier("assistantStreamExecutor") Executor assistantStreamExecutor,
            AssistantWebSearchService webSearchService
    ) {
        this(assistantSessionMapper, assistantMessageMapper, assistantToolCallMapper, aiChatService,
                assistantAgentOrchestrator, conversationHistory, contextBinder, actionService,
                objectMapper, assistantStreamExecutor, webSearchService, null);
    }

    @Autowired
    public AssistantServiceImpl(
            AssistantSessionMapper assistantSessionMapper,
            AssistantMessageMapper assistantMessageMapper,
            AssistantToolCallMapper assistantToolCallMapper,
            AiChatService aiChatService,
            AssistantAgentOrchestrator assistantAgentOrchestrator,
            AssistantConversationHistory conversationHistory,
            AssistantContextBinder contextBinder,
            AssistantActionService actionService,
            ObjectMapper objectMapper,
            @Qualifier("assistantStreamExecutor") Executor assistantStreamExecutor,
            @Autowired(required = false) AssistantWebSearchService webSearchService,
            @Autowired(required = false) PlatformTransactionManager transactionManager
    ) {
        this.assistantStreamExecutor = assistantStreamExecutor;
        this.assistantSessionMapper = assistantSessionMapper;
        this.assistantMessageMapper = assistantMessageMapper;
        this.assistantToolCallMapper = assistantToolCallMapper;
        this.assistantAgentOrchestrator = assistantAgentOrchestrator;
        this.conversationHistory = conversationHistory;
        this.contextBinder = contextBinder;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
        this.views = new AssistantSessionViews(assistantSessionMapper, assistantMessageMapper, assistantToolCallMapper, objectMapper);
        this.replyStore = new AssistantReplyStore(assistantMessageMapper, assistantToolCallMapper);
        this.replyGenerator = new AssistantReplyGenerator(aiChatService, webSearchService, objectMapper);
        this.transactionTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    /**
     * 创建助手会话。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AssistantSessionDetailVO createSession(Long userId, AssistantSessionCreateRequest request) {
        AssistantSession session = new AssistantSession();
        session.setUserId(userId);
        session.setTitle(StringUtils.hasText(request.getTitle()) ? request.getTitle().trim() : DEFAULT_SESSION_TITLE);
        session.setStatus("ACTIVE");
        session.setPinned(0);
        contextBinder.bind(session, request.getContextType(), request.getContextId(), request.getMaterialId(),
                request.getQuestionSetId(), request.getPracticeSessionId(), request.getResourceId());
        assistantSessionMapper.insert(session);
        return views.buildSessionDetail(session, List.of(), List.of());
    }

    /**
     * 分页查询助手会话，并附带最近消息预览。
     */
    @Override
    public PageVO<AssistantSessionPageVO> pageSessions(Long userId, Long current, Long size) {
        return views.pageSessions(userId, current, size);
    }

    @Override
    public AssistantSessionDetailVO getLatestReaderSession(Long userId, Long materialId, Long resourceId) {
        if ((materialId == null) == (resourceId == null) || (materialId != null ? materialId : resourceId) <= 0) {
            throw new BusinessException("请指定一个有效的资料或教材编号");
        }
        AssistantSession session = assistantSessionMapper.selectLatestReaderSession(userId, materialId, resourceId);
        return session == null ? null : views.loadMessagePage(session, 30, null);
    }

    /**
     * 查询会话详情。
     */
    @Override
    public AssistantSessionDetailVO getSessionDetail(Long userId, Long sessionId, Integer messageLimit) {
        return getSessionDetail(userId, sessionId, messageLimit, null);
    }

    @Override
    public AssistantSessionDetailVO getSessionDetail(Long userId, Long sessionId, Integer messageLimit, Long beforeMessageId) {
        return views.loadMessagePage(getOwnedSession(userId, sessionId), messageLimit, beforeMessageId);
    }

    /**
     * 修改会话标题。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AssistantSessionDetailVO renameSession(Long userId, Long sessionId, String title) {
        String normalizedTitle = title == null ? "" : title.trim();
        if (!StringUtils.hasText(normalizedTitle)) {
            throw new BusinessException("会话标题不能为空");
        }
        if (normalizedTitle.length() > 200) {
            throw new BusinessException("会话标题长度不能超过200个字符");
        }

        AssistantSession session = getOwnedSession(userId, sessionId);
        session.setTitle(normalizedTitle);
        assistantSessionMapper.update(null, new LambdaUpdateWrapper<AssistantSession>()
                .eq(AssistantSession::getId, sessionId).set(AssistantSession::getTitle, normalizedTitle));
        return views.loadMessagePage(session, 30, null);
    }

    /**
     * 修改会话置顶状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AssistantSessionDetailVO updateSessionPinned(Long userId, Long sessionId, boolean pinned) {
        AssistantSession session = getOwnedSession(userId, sessionId);
        session.setPinned(pinned ? 1 : 0);
        assistantSessionMapper.update(null, new LambdaUpdateWrapper<AssistantSession>()
                .eq(AssistantSession::getId, sessionId).set(AssistantSession::getPinned, session.getPinned()));
        return views.loadMessagePage(session, 30, null);
    }

    /**
     * 更新指定助手回复消息的点赞/点踩反馈。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AssistantMessageVO updateMessageFeedback(Long userId, Long sessionId, Long messageId, String feedback) {
        AssistantSession session = getOwnedSession(userId, sessionId);
        AssistantMessage message = assistantMessageMapper.selectOne(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getId, messageId)
                .eq(AssistantMessage::getSessionId, session.getId())
                .eq(AssistantMessage::getUserId, userId));
        if (message == null) {
            throw new BusinessException("消息不存在或无权操作");
        }
        if (!"ASSISTANT".equalsIgnoreCase(message.getRole())) {
            throw new BusinessException("仅支持对助手回复进行点赞或点踩");
        }

        String normalized = null;
        if (StringUtils.hasText(feedback)) {
            String candidate = feedback.trim().toUpperCase(java.util.Locale.ROOT);
            if (!"UP".equals(candidate) && !"DOWN".equals(candidate)) {
                throw new BusinessException("不支持的反馈类型");
            }
            normalized = candidate;
        }
        LocalDateTime feedbackAt = normalized == null ? null : LocalDateTime.now();
        assistantMessageMapper.update(null, new LambdaUpdateWrapper<AssistantMessage>()
                .eq(AssistantMessage::getId, message.getId())
                .eq(AssistantMessage::getUserId, userId)
                .set(AssistantMessage::getFeedback, normalized)
                .set(AssistantMessage::getFeedbackAt, feedbackAt));
        message.setFeedback(normalized);
        message.setFeedbackAt(feedbackAt);
        return views.toMessageVO(message);
    }

    /**
     * 非流式发送消息：先保存用户消息，再让编排器直接生成完整回复。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AssistantChatReplyVO sendMessage(Long userId, Long sessionId, AssistantMessageSendRequest request) {
        AssistantSession session = getOwnedSessionForUpdate(userId, sessionId);
        AssistantMessage userMessage = resolveUserMessage(userId, session, request);
        List<AiChatService.ChatMessage> history = conversationHistory.loadBefore(userId, sessionId, userMessage.getId());
        AssistantAgentResult agentResult = Boolean.TRUE.equals(request.getWebSearch())
                || Boolean.TRUE.equals(request.getDeepThinking())
                ? respondWithOptions(userId, session, request, history)
                : assistantAgentOrchestrator.respond(userId, session, request.getContentText().trim(), request.getModelName(), history);

        var saved = replyStore.save(userId, session.getId(), userMessage.getId(), request.getContentText(), agentResult, "TEXT");
        syncSessionContextFromToolCalls(session, agentResult.toolExecutions());
        actionService.reconcilePending(session);
        session.setLastMessageAt(LocalDateTime.now());
        assistantSessionMapper.updateById(session);

        return views.buildChatReplyVO(session, userMessage, saved.message(), saved.toolCalls(), agentResult.usedMemories());
    }

    /** 同步接口与 SSE 使用相同的按需搜索及真实推理选项。 */
    private AssistantAgentResult respondWithOptions(Long userId, AssistantSession session,
            AssistantMessageSendRequest request, List<AiChatService.ChatMessage> history) {
        var turn = new AssistantReplyTurn(objectMapper, request.getModelName(), System.currentTimeMillis(), null);
        var prepared = assistantAgentOrchestrator.prepare(userId, session,
                request.getContentText().trim(), request.getModelName(), history, turn::step);
        turn.prepared(prepared);
        String reply = replyGenerator.generate(prepared, request, turn);
        assistantAgentOrchestrator.captureConversationMemory(userId, session, request.getContentText().trim(), reply);
        return turn.completed(reply);
    }

    /**
     * 流式发送消息：短事务保存用户消息并释放行锁 -> 立即返回 SseEmitter ->
     * 在异步流式线程中实时推送会话事件与工具规划步骤 -> 短事务合并会话状态 -> SSE 流式推送回复。
     */
    @Override
    public SseEmitter streamMessage(Long userId, Long sessionId, AssistantMessageSendRequest request) {
        long turnStartMs = System.currentTimeMillis();
        StreamTurnBootstrap bootstrap = runInTransaction(() -> {
            AssistantSession locked = getOwnedSessionForUpdate(userId, sessionId);
            AssistantMessage persistedUser = resolveUserMessage(userId, locked, request);
            List<AiChatService.ChatMessage> loadedHistory =
                    conversationHistory.loadBefore(userId, sessionId, persistedUser.getId());
            return new StreamTurnBootstrap(
                    locked,
                    persistedUser,
                    loadedHistory,
                    locked.getPendingActionType(),
                    locked.getPendingActionPayloadJson(),
                    locked.getCurrentContextType(),
                    locked.getCurrentContextId(),
                    locked.getCurrentMaterialId(),
                    locked.getCurrentMaterialIds(),
                    locked.getCurrentQuestionSetId(),
                    locked.getCurrentPracticeSessionId()
            );
        });

        SseEmitter emitter = new SseEmitter(300000L);
        var events = new AssistantStreamEvents(emitter, views);
        try {
            assistantStreamExecutor.execute(() -> streamAssistantReply(events, userId, sessionId, bootstrap, request, turnStartMs));
        } catch (TaskRejectedException exception) {
            // 线程池已满：立即告知前端，而不是让请求无限排队。
            log.warn("助手流式线程池已满，拒绝新的流式请求 userId={} sessionId={}", userId, sessionId);
            events.error("助手当前繁忙，请稍后再试");
            events.completeQuietly();
        }
        return emitter;
    }

    private AssistantSession mergePreparedSessionState(Long userId, Long sessionId, StreamTurnBootstrap bootstrap) {
        AssistantSession session = bootstrap.session();
        return runInTransaction(() -> {
            AssistantSession fresh = getOwnedSessionForUpdate(userId, sessionId);
            if (fresh != session) {
                boolean pendingUnchanged = java.util.Objects.equals(fresh.getPendingActionType(), bootstrap.pendingType())
                        && java.util.Objects.equals(fresh.getPendingActionPayloadJson(), bootstrap.pendingPayload());
                boolean contextUnchanged = java.util.Objects.equals(fresh.getCurrentContextType(), bootstrap.contextType())
                        && java.util.Objects.equals(fresh.getCurrentContextId(), bootstrap.contextId())
                        && java.util.Objects.equals(fresh.getCurrentMaterialId(), bootstrap.materialId())
                        && java.util.Objects.equals(fresh.getCurrentMaterialIds(), bootstrap.materialIds())
                        && java.util.Objects.equals(fresh.getCurrentQuestionSetId(), bootstrap.questionSetId())
                        && java.util.Objects.equals(fresh.getCurrentPracticeSessionId(), bootstrap.practiceSessionId());
                if (contextUnchanged) {
                    if (pendingUnchanged) {
                        fresh.setPendingActionType(session.getPendingActionType());
                        fresh.setPendingActionPayloadJson(session.getPendingActionPayloadJson());
                    }
                    fresh.setCurrentContextType(session.getCurrentContextType());
                    fresh.setCurrentContextId(session.getCurrentContextId());
                    fresh.setCurrentMaterialId(session.getCurrentMaterialId());
                    fresh.setCurrentMaterialIds(session.getCurrentMaterialIds());
                    fresh.setCurrentQuestionSetId(session.getCurrentQuestionSetId());
                    fresh.setCurrentPracticeSessionId(session.getCurrentPracticeSessionId());
                }
            }
            actionService.reconcilePending(fresh);
            assistantSessionMapper.updateById(fresh);
            return fresh;
        });
    }

    private <T> T runInTransaction(java.util.function.Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        return transactionTemplate.execute(status -> action.get());
    }

    private record StreamTurnBootstrap(
            AssistantSession session,
            AssistantMessage userMessage,
            List<AiChatService.ChatMessage> history,
            String pendingType,
            String pendingPayload,
            String contextType,
            Long contextId,
            Long materialId,
            String materialIds,
            Long questionSetId,
            Long practiceSessionId
    ) {}

    /**
     * 删除会话以及关联消息、工具调用记录。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSession(Long userId, Long sessionId) {
        AssistantSession session = getOwnedSessionForUpdate(userId, sessionId);
        assistantToolCallMapper.delete(new LambdaQueryWrapper<AssistantToolCall>()
                .eq(AssistantToolCall::getSessionId, session.getId()));
        assistantMessageMapper.delete(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getSessionId, session.getId()));
        assistantSessionMapper.deleteById(session.getId());
    }

    private AssistantMessage validateReplay(Long userId, Long sessionId, AssistantMessageSendRequest request) {
        Long source = request.getRegenerateFromMessageId();
        if (source == null) return null;
        AssistantMessage parent = assistantMessageMapper.selectOne(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getId, source)
                .eq(AssistantMessage::getUserId, userId)
                .eq(AssistantMessage::getSessionId, sessionId)
                .eq(AssistantMessage::getRole, "USER"));
        var replay = parent == null ? null : AssistantMessageReplay.read(objectMapper, parent);
        if (replay == null || !replay.contentText().equals(request.getContentText())
                || !replay.contextType().equals(request.getContextType())
                || !java.util.Objects.equals(replay.contextId(), request.getContextId())
                || !java.util.Objects.equals(replay.materialIds(), request.getMaterialIds())
                || request.getMaterialId() != null || request.getResourceId() != null
                || request.getQuestionSetId() != null || request.getPracticeSessionId() != null) {
            throw new BusinessException("无法核对原问题和关联资料，请重新提问");
        }
        return parent;
    }

    /** 重新生成仍需校验资料可用性，但沿用原问题及其历史边界，只新增回复版本。 */
    private AssistantMessage resolveUserMessage(Long userId, AssistantSession session, AssistantMessageSendRequest request) {
        AssistantMessage original = validateReplay(userId, session.getId(), request);
        List<String> titles = contextBinder.bindMessage(session, request);
        if (original != null) {
            session.setLastMessageAt(LocalDateTime.now());
            assistantSessionMapper.updateById(session);
            return original;
        }
        String contentText = request.getContentText().trim();
        String displayText = titles.isEmpty() ? contentText : "[附件：《" + String.join("》、《", titles) + "》]\n" + contentText;

        AssistantMessage userMessage = new AssistantMessage();
        userMessage.setSessionId(session.getId());
        userMessage.setUserId(userId);
        userMessage.setRole("USER");
        userMessage.setMessageType("TEXT");
        userMessage.setContentText(displayText);
        userMessage.setReplayJson(AssistantMessageReplay.capture(objectMapper, session, request.getContentText(), !titles.isEmpty()));
        userMessage.setTokenInput(AssistantReplyStore.estimateTokens(contentText));
        assistantMessageMapper.insert(userMessage);

        if (!StringUtils.hasText(session.getTitle()) || DEFAULT_SESSION_TITLE.equals(session.getTitle())) {
            session.setTitle(buildSessionTitle(contentText));
        }
        session.setLastMessageAt(LocalDateTime.now());
        assistantSessionMapper.updateById(session);
        return userMessage;
    }

    /**
     * 在线程池中执行流式助手回复：立即推送首包会话事件与实时工具规划步骤，再流式输出模型回答。
     */
    private void streamAssistantReply(
            AssistantStreamEvents events,
            Long userId,
            Long sessionId,
            StreamTurnBootstrap bootstrap,
            AssistantMessageSendRequest request,
            long turnStartMs
    ) {
        UserContext.setCurrentUserId(userId);
        AssistantSession session = bootstrap.session();
        AssistantMessage userMessage = bootstrap.userMessage();
        List<AiChatService.ChatMessage> history = bootstrap.history();
        var turn = new AssistantReplyTurn(objectMapper, request.getModelName(), turnStartMs, events);
        boolean replyPersisted = false;
        try {
            events.session(session, userMessage);
            var prepared = assistantAgentOrchestrator.prepare(userId, session,
                    request.getContentText().trim(), request.getModelName(), history, turn::step);
            turn.prepared(prepared);
            // 短锁合并后重新推送上下文，避免动作卡状态落后。
            session = mergePreparedSessionState(userId, sessionId, bootstrap);
            events.session(session, userMessage);
            String reply = replyGenerator.generate(prepared, request, turn);
            var replyVO = persistStreamReply(userId, session, userMessage, request, turn.completed(reply), "TEXT");
            replyPersisted = true;
            events.done(replyVO);
        } catch (AiStreamAbortedException exception) {
            if (!replyPersisted) {
                try {
                    persistStreamReply(userId, session, userMessage, request, turn.interrupted(), "INTERRUPTED");
                } catch (Exception persistException) {
                    log.warn("助手中断记录保存失败 sessionId={} userMessageId={}", session.getId(), userMessage.getId(), persistException);
                }
            }
            events.completeQuietly();
        } catch (Exception exception) {
            log.error("助手流式回复失败 userId={} sessionId={}: {}", userId, session.getId(), exception.getMessage(), exception);
            if (replyPersisted) {
                events.completeQuietly();
                return;
            }
            var failure = turn.failed(AssistantStreamEvents.resolveStreamErrorMessage(exception));
            try {
                var reply = persistStreamReply(userId, session, userMessage, request, failure, "ERROR");
                events.delta(failure.assistantReply());
                events.done(reply);
            } catch (Exception persistException) {
                events.error(failure.assistantReply());
            }
        } finally {
            UserContext.clear();
        }
    }

    /**
     * 保存流式回复完成后的助手消息和工具调用记录。
     */
    private AssistantChatReplyVO persistStreamReply(
            Long userId,
            AssistantSession session,
            AssistantMessage userMessage,
            AssistantMessageSendRequest request,
            AssistantAgentResult result,
            String messageType
    ) {
        var saved = replyStore.save(userId, session.getId(), userMessage.getId(), request.getContentText(), result, messageType);
        // 流式回写只更新活跃时间，不能覆盖并发会话状态。
        session.setLastMessageAt(LocalDateTime.now());
        assistantSessionMapper.update(null, new LambdaUpdateWrapper<AssistantSession>()
                .eq(AssistantSession::getId, session.getId())
                .set(AssistantSession::getLastMessageAt, session.getLastMessageAt()));
        if ("TEXT".equals(messageType)) {
            assistantAgentOrchestrator.captureConversationMemory(userId, session, request.getContentText().trim(), result.assistantReply());
        }
        return views.buildChatReplyVO(session, userMessage, saved.message(), saved.toolCalls(), result.usedMemories());
    }

    /**
     * 查询会话并校验归属。
     */
    private AssistantSession getOwnedSession(Long userId, Long sessionId) {
        AssistantSession session = assistantSessionMapper.selectOne(new LambdaQueryWrapper<AssistantSession>()
                .eq(AssistantSession::getId, sessionId)
                .eq(AssistantSession::getUserId, userId)
                .last("limit 1"));
        if (session == null) {
            throw new BusinessException(404, "会话不存在");
        }
        return session;
    }

    private AssistantSession getOwnedSessionForUpdate(Long userId, Long sessionId) {
        AssistantSession session = assistantSessionMapper.selectOne(new LambdaQueryWrapper<AssistantSession>()
                .eq(AssistantSession::getId, sessionId).eq(AssistantSession::getUserId, userId).last("for update"));
        if (session == null) throw new BusinessException(404, "会话不存在");
        return session;
    }

    /**
     * 如果工具提交了 AI 任务，就把会话上下文切换到该任务。
     */
    private void syncSessionContextFromToolCalls(
            AssistantSession session,
            List<AssistantTool.ToolExecutionResult> executions
    ) {
        if (session == null || executions == null || executions.isEmpty()) {
            return;
        }
        for (AssistantTool.ToolExecutionResult execution : executions) {
            if (!"SUCCESS".equalsIgnoreCase(execution.status())
                    || !StringUtils.hasText(execution.toolName())
                    || !execution.toolName().startsWith("task.submit_")
                    || !StringUtils.hasText(execution.toolResultJson())) {
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(execution.toolResultJson());
                if (root.has("id") && root.get("id").canConvertToLong()) {
                    session.setCurrentContextType("AI_TASK");
                    session.setCurrentContextId(root.get("id").asLong());
                }
            } catch (Exception ignored) {
                return;
            }
        }
    }

    /**
     * 根据第一条消息生成会话标题。
     */
    private String buildSessionTitle(String firstMessage) {
        if (!StringUtils.hasText(firstMessage)) {
            return DEFAULT_SESSION_TITLE;
        }
        String normalized = firstMessage.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 20 ? normalized : normalized.substring(0, 20);
    }
}
