package com.aiassistant.learning.service.impl;

import lombok.extern.slf4j.Slf4j;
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
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantConversationHistory;
import com.aiassistant.learning.service.assistant.AssistantContextBinder;
import com.aiassistant.learning.service.assistant.AssistantActionService;
import com.aiassistant.learning.service.assistant.AssistantTool;
import com.aiassistant.learning.service.assistant.AssistantToolExecutionSupport;
import com.aiassistant.learning.service.assistant.AssistantWebSearchService;
import com.aiassistant.learning.vo.assistant.AssistantChatReplyVO;
import com.aiassistant.learning.vo.assistant.AssistantMessageVO;
import com.aiassistant.learning.vo.assistant.AssistantRelevantMemoryVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionDetailVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionPageVO;
import com.aiassistant.learning.vo.assistant.AssistantToolCallVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import org.springframework.http.MediaType;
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

    /** 首字前停止时也保留一条可重试的中断记录。 */
    private static final String INTERRUPTED_REPLY_MARKER = "（回答已停止）";

    /** 助手会话 Mapper。 */
    private final AssistantSessionMapper assistantSessionMapper;
    /** 助手消息 Mapper。 */
    private final AssistantMessageMapper assistantMessageMapper;
    /** 工具调用记录 Mapper。 */
    private final AssistantToolCallMapper assistantToolCallMapper;
    /** AI 聊天服务，用于流式调用大模型。 */
    private final AiChatService aiChatService;
    /** Agent 编排器，负责意图识别、工具调用和提示词构造。 */
    private final AssistantAgentOrchestrator assistantAgentOrchestrator;
    private final AssistantConversationHistory conversationHistory;
    private final AssistantContextBinder contextBinder;
    private final AssistantActionService actionService;
    /** JSON 解析工具。 */
    private final ObjectMapper objectMapper;
    /** 流式回复使用独立的有界线程池（见 AsyncExecutorConfig），避免阻塞 Web 请求线程。 */
    private final Executor assistantStreamExecutor;
    /** 实时联网搜索服务（用户开启联网搜索开关时触发）。 */
    private final AssistantWebSearchService webSearchService;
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
        this.aiChatService = aiChatService;
        this.assistantAgentOrchestrator = assistantAgentOrchestrator;
        this.conversationHistory = conversationHistory;
        this.contextBinder = contextBinder;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
        this.webSearchService = webSearchService;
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
        return buildSessionDetail(session, List.of(), List.of());
    }

    /**
     * 分页查询助手会话，并附带最近消息预览。
     */
    @Override
    public PageVO<AssistantSessionPageVO> pageSessions(Long userId, Long current, Long size) {
        Page<AssistantSession> page = assistantSessionMapper.selectPage(
                new Page<>(current, size),
                new LambdaQueryWrapper<AssistantSession>()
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

    @Override
    public AssistantSessionDetailVO getLatestReaderSession(Long userId, Long materialId, Long resourceId) {
        if ((materialId == null) == (resourceId == null) || (materialId != null ? materialId : resourceId) <= 0) {
            throw new BusinessException("请指定一个有效的资料或教材编号");
        }
        AssistantSession session = assistantSessionMapper.selectLatestReaderSession(userId, materialId, resourceId);
        return session == null ? null : loadMessagePage(session, 30, null);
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
        return loadMessagePage(getOwnedSession(userId, sessionId), messageLimit, beforeMessageId);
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
        return loadMessagePage(session, 30, null);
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
        return loadMessagePage(session, 30, null);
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
        return toMessageVO(message);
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
        AssistantAgentOrchestrator.AssistantAgentResult agentResult = Boolean.TRUE.equals(request.getWebSearch())
                || Boolean.TRUE.equals(request.getDeepThinking())
                ? respondWithOptions(userId, session, request, history)
                : assistantAgentOrchestrator.respond(userId, session, request.getContentText().trim(), request.getModelName(), history);

        AssistantMessage assistantMessage = new AssistantMessage();
        assistantMessage.setSessionId(session.getId());
        assistantMessage.setUserId(userId);
        assistantMessage.setReplyToMessageId(userMessage.getId());
        assistantMessage.setRole("ASSISTANT");
        assistantMessage.setMessageType("TEXT");
        assistantMessage.setContentText(agentResult.assistantReply());
        assistantMessage.setReasoningJson(agentResult.reasoningJson());
        assistantMessage.setToolPlanJson(agentResult.toolPlanJson());
        assistantMessage.setModelName(agentResult.modelName());
        assistantMessage.setTokenInput(estimateTokens(request.getContentText()));
        assistantMessage.setTokenOutput(estimateTokens(agentResult.assistantReply()));
        assistantMessageMapper.insert(assistantMessage);

        List<AssistantToolCall> toolCalls = saveToolCalls(session.getId(), assistantMessage.getId(), agentResult.toolExecutions());
        syncSessionContextFromToolCalls(session, agentResult.toolExecutions());
        actionService.reconcilePending(session);
        session.setLastMessageAt(LocalDateTime.now());
        assistantSessionMapper.updateById(session);

        return buildChatReplyVO(session, userMessage, assistantMessage, toolCalls, agentResult.usedMemories());
    }

    /** 同步接口与 SSE 使用相同的按需搜索及真实推理选项。 */
    private AssistantAgentOrchestrator.AssistantAgentResult respondWithOptions(Long userId, AssistantSession session,
            AssistantMessageSendRequest request, List<AiChatService.ChatMessage> history) {
        long turnStartMs = System.currentTimeMillis();
        List<AssistantAgentOrchestrator.ToolStepEvent> preparedSteps = new ArrayList<>();
        var basePrepared = assistantAgentOrchestrator.prepare(userId, session,
                request.getContentText().trim(), request.getModelName(), history, preparedSteps::add);
        Map<String, AssistantAgentOrchestrator.ToolStepEvent> stepTracker = collapseToolStepsMap(preparedSteps);
        var prepared = basePrepared;
        StringBuilder answer = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        long[] times = {0L, 0L};
        boolean deepThinking = !Boolean.FALSE.equals(request.getDeepThinking());
        boolean skipWebSearch = shouldSkipWebSearchForStationTools(basePrepared, request.getContentText());
        boolean tryNativeWeb = Boolean.TRUE.equals(request.getWebSearch())
                && !skipWebSearch
                && basePrepared.useModel()
                && aiChatService.supportsNativeWebSearch(basePrepared.modelName());
        boolean handledByNative = false;

        if (tryNativeWeb) {
            try {
                AiChatService.NativeWebSearchTrace trace = aiChatService.streamChatWithOptions(
                        basePrepared.systemPrompt(),
                        basePrepared.messages(),
                        basePrepared.modelName(),
                        0.3,
                        delta -> {
                            if (times[0] > 0L && times[1] == 0L) times[1] = System.currentTimeMillis();
                            if (delta != null) answer.append(delta);
                        },
                        deepThinking ? delta -> {
                            if (delta == null || delta.isEmpty()) return;
                            if (times[0] == 0L) times[0] = System.currentTimeMillis();
                            thinking.append(delta);
                        } : null,
                        new AiChatService.StreamChatOptions(deepThinking, request.getThinkingEffort(), true, null)
                );
                prepared = enrichPreparedWithNativeWebSearch(basePrepared, trace);
                if (trace != null) {
                    upsertStep(stepTracker, new AssistantAgentOrchestrator.ToolStepEvent(
                            "web-search", "web.search", AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                            trace.items().isEmpty() ? "EMPTY" : "SUCCESS",
                            trace.items().isEmpty() ? "未找到直接相关网页" : "已命中 " + trace.items().size() + " 条网页来源", 2));
                }
                handledByNative = true;
            } catch (AiChatService.NativeWebSearchUnsupportedException unsupported) {
                log.info("同步对话回退到本地联网搜索: {}", unsupported.getMessage());
            }
        }

        if (!handledByNative) {
            prepared = prepareWebSearch(basePrepared, request, step -> upsertStep(stepTracker, step));
            if (prepared.useModel()) {
                aiChatService.streamChat(prepared.systemPrompt(), prepared.messages(), prepared.modelName(), 0.3,
                        delta -> {
                            if (times[0] > 0L && times[1] == 0L) times[1] = System.currentTimeMillis();
                            if (delta != null) answer.append(delta);
                        }, deepThinking ? delta -> {
                            if (delta == null || delta.isEmpty()) return;
                            if (times[0] == 0L) times[0] = System.currentTimeMillis();
                            thinking.append(delta);
                        } : null, deepThinking);
            } else if (StringUtils.hasText(prepared.fallbackReply())) {
                answer.append(prepared.fallbackReply());
            }
        }
        if (times[0] > 0L && times[1] == 0L) times[1] = System.currentTimeMillis();
        if (!StringUtils.hasText(answer)) throw new BusinessException("AI 返回内容为空");
        String reply = answer.toString().trim();
        assistantAgentOrchestrator.captureConversationMemory(userId, session, request.getContentText().trim(), reply);
        long totalDurationMs = Math.max(0L, System.currentTimeMillis() - turnStartMs);
        return new AssistantAgentOrchestrator.AssistantAgentResult(reply,
                enrichReasoningJson(prepared.reasoningJson(), thinking.toString().trim(),
                        times[0] > 0L ? Math.max(0L, times[1] - times[0]) : null,
                        new ArrayList<>(stepTracker.values()), totalDurationMs),
                prepared.toolPlanJson(), prepared.modelName(), prepared.toolExecutions(), prepared.usedMemories());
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
        try {
            assistantStreamExecutor.execute(() -> streamAssistantReply(
                    emitter,
                    userId,
                    sessionId,
                    bootstrap,
                    request,
                    turnStartMs
            ));
        } catch (TaskRejectedException exception) {
            // 线程池已满：立即告知前端，而不是让请求无限排队。
            log.warn("助手流式线程池已满，拒绝新的流式请求 userId={} sessionId={}", userId, sessionId);
            sendStreamError(emitter, "助手当前繁忙，请稍后再试");
            completeQuietly(emitter);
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
        userMessage.setTokenInput(estimateTokens(contentText));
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
            SseEmitter emitter,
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
        StringBuilder assistantReplyBuilder = new StringBuilder();
        StringBuilder reasoningBuilder = new StringBuilder();
        boolean deepThinkingEnabled = !Boolean.FALSE.equals(request.getDeepThinking());
        String thinkingEffort = request.getThinkingEffort();
        long[] thinkingStartMs = new long[] {0L};
        long[] thinkingEndMs = new long[] {0L};
        boolean replyPersisted = false;
        // 发送首包或工具规划时连接就可能断开，此时还没有模型和工具的实际结果。
        var effectivePrepared = new AssistantAgentOrchestrator.AssistantPreparedResult(
                false, "", "", "", "{}", "{}", request.getModelName(), List.of(), List.of(), List.of());
        Map<String, AssistantAgentOrchestrator.ToolStepEvent> stepTracker = new LinkedHashMap<>();
        java.util.function.Consumer<AssistantAgentOrchestrator.ToolStepEvent> liveStepEmitter = step -> {
            upsertStep(stepTracker, step);
            sendStreamEvent(emitter, buildToolStepEventPayload(step));
        };
        try {
            // 首包立即可见：前端马上拿到真实 userMessageId，随后工具步骤逐条实时推送。
            sendStreamEvent(emitter, buildSessionEventPayload(session, userMessage));

            AssistantAgentOrchestrator.AssistantPreparedResult preparedResult = assistantAgentOrchestrator.prepare(
                    userId,
                    session,
                    request.getContentText().trim(),
                    request.getModelName(),
                    history,
                    liveStepEmitter
            );
            effectivePrepared = preparedResult;

            // 工具规划完成后短锁合并会话上下文/待确认状态，再下发一次最新 session 事件确保前端动作卡片同步。
            session = mergePreparedSessionState(userId, sessionId, bootstrap);
            sendStreamEvent(emitter, buildSessionEventPayload(session, userMessage));

            boolean skipWebSearch = shouldSkipWebSearchForStationTools(preparedResult, request.getContentText());
            boolean tryNativeWebSearch = Boolean.TRUE.equals(request.getWebSearch())
                    && !skipWebSearch
                    && preparedResult.useModel()
                    && aiChatService.supportsNativeWebSearch(preparedResult.modelName());
            boolean handledByNativeWebSearch = false;

            if (tryNativeWebSearch) {
                sendStreamEvent(emitter, buildTraceEventPayload(effectivePrepared));
                liveStepEmitter.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                        "web-search", "web.search", AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                        "RUNNING", "正在联网检索相关来源…", 2));
                try {
                    AiChatService.NativeWebSearchTrace nativeTrace = aiChatService.streamChatWithOptions(
                            effectivePrepared.systemPrompt(),
                            effectivePrepared.messages(),
                            effectivePrepared.modelName(),
                            0.3,
                            delta -> {
                                if (thinkingStartMs[0] > 0L && thinkingEndMs[0] == 0L) {
                                    thinkingEndMs[0] = System.currentTimeMillis();
                                }
                                appendAssistantDelta(emitter, assistantReplyBuilder, delta);
                            },
                            deepThinkingEnabled
                                    ? reasoningDelta -> {
                                        if (thinkingStartMs[0] == 0L) {
                                            thinkingStartMs[0] = System.currentTimeMillis();
                                        }
                                        appendReasoningDelta(emitter, reasoningBuilder, reasoningDelta);
                                    }
                                    : null,
                            new AiChatService.StreamChatOptions(
                                    deepThinkingEnabled,
                                    thinkingEffort,
                                    true,
                                    liveTrace -> {
                                        var updated = enrichPreparedWithNativeWebSearch(preparedResult, liveTrace);
                                        sendStreamEvent(emitter, buildTraceEventPayload(updated));
                                        liveStepEmitter.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                                                "web-search", "web.search",
                                                AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                                                liveTrace.items().isEmpty() ? "RUNNING" : "SUCCESS",
                                                liveTrace.items().isEmpty()
                                                        ? "正在核对搜索结果…"
                                                        : "已命中 " + liveTrace.items().size() + " 条网页来源",
                                                2));
                                    }
                            )
                    );
                    if (nativeTrace != null) {
                        effectivePrepared = enrichPreparedWithNativeWebSearch(preparedResult, nativeTrace);
                        sendStreamEvent(emitter, buildTraceEventPayload(effectivePrepared));
                        liveStepEmitter.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                                "web-search", "web.search",
                                AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                                nativeTrace.items().isEmpty() ? "EMPTY" : "SUCCESS",
                                nativeTrace.items().isEmpty()
                                        ? "未找到直接相关网页"
                                        : "已命中 " + nativeTrace.items().size() + " 条网页来源"
                                                + (nativeTrace.pagesRead() > 0
                                                        ? "，已阅读 " + nativeTrace.pagesRead() + " 个页面" : ""),
                                2));
                    } else {
                        liveStepEmitter.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                                "web-search", "web.search",
                                AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                                "EMPTY", "本轮无需外部网页检索", 2));
                    }
                    handledByNativeWebSearch = true;
                } catch (AiChatService.NativeWebSearchUnsupportedException unsupported) {
                    log.info("流式对话不支持 DeepSeek 原生联网搜索，自动回退到本地搜索: {}", unsupported.getMessage());
                }
            }

            if (!handledByNativeWebSearch) {
                effectivePrepared = prepareWebSearch(preparedResult, request, liveStepEmitter);

                sendStreamEvent(emitter, buildTraceEventPayload(effectivePrepared));

                if (effectivePrepared.useModel()) {
                    java.util.function.Consumer<String> contentDelta = delta -> {
                        if (thinkingStartMs[0] > 0L && thinkingEndMs[0] == 0L) {
                            thinkingEndMs[0] = System.currentTimeMillis();
                        }
                        appendAssistantDelta(emitter, assistantReplyBuilder, delta);
                    };
                    java.util.function.Consumer<String> reasoningDelta = deepThinkingEnabled
                            ? delta -> {
                                if (thinkingStartMs[0] == 0L) {
                                    thinkingStartMs[0] = System.currentTimeMillis();
                                }
                                appendReasoningDelta(emitter, reasoningBuilder, delta);
                            }
                            : null;
                    if (StringUtils.hasText(thinkingEffort)) {
                        aiChatService.streamChatWithOptions(
                                effectivePrepared.systemPrompt(),
                                effectivePrepared.messages(),
                                effectivePrepared.modelName(),
                                0.3,
                                contentDelta,
                                reasoningDelta,
                                AiChatService.StreamChatOptions.of(deepThinkingEnabled, thinkingEffort)
                        );
                    } else {
                        aiChatService.streamChat(
                                effectivePrepared.systemPrompt(),
                                effectivePrepared.messages(),
                                effectivePrepared.modelName(),
                                0.3,
                                contentDelta,
                                reasoningDelta,
                                deepThinkingEnabled
                        );
                    }
                } else {
                    emitFallbackReply(emitter, assistantReplyBuilder, effectivePrepared.fallbackReply());
                }
            }

            if (thinkingStartMs[0] > 0L && thinkingEndMs[0] == 0L) {
                thinkingEndMs[0] = System.currentTimeMillis();
            }
            String assistantReply = assistantReplyBuilder.toString().trim();
            if (!StringUtils.hasText(assistantReply) && !effectivePrepared.useModel()) {
                assistantReply = effectivePrepared.fallbackReply();
            }
            if (!StringUtils.hasText(assistantReply)) {
                throw new BusinessException("AI 返回内容为空");
            }

            long totalDurationMs = Math.max(0L, System.currentTimeMillis() - turnStartMs);
            String mergedReasoningJson = enrichReasoningJson(
                    effectivePrepared.reasoningJson(),
                    reasoningBuilder.toString().trim(),
                    thinkingStartMs[0] > 0L ? Math.max(0L, thinkingEndMs[0] - thinkingStartMs[0]) : null,
                    finalizePersistedSteps(stepTracker.values(), "SUCCESS"),
                    totalDurationMs
            );

            AssistantChatReplyVO replyVO = persistStreamReply(
                    userId,
                    session,
                    userMessage,
                    request,
                    effectivePrepared,
                    assistantReply,
                    "TEXT",
                    mergedReasoningJson
            );
            replyPersisted = true;
            sendStreamEvent(emitter, Map.of("type", "done", "reply", replyVO));
            emitter.complete();
        } catch (AiStreamAbortedException exception) {
            // 即使还没有收到正文，也为已保存的问题留下中断状态。
            if (!replyPersisted) {
                long totalDurationMs = Math.max(0L, System.currentTimeMillis() - turnStartMs);
                String interruptedReasoningJson = enrichReasoningJson(
                        effectivePrepared.reasoningJson(),
                        reasoningBuilder.toString().trim(),
                        thinkingStartMs[0] > 0L
                                ? Math.max(0L, (thinkingEndMs[0] > 0L ? thinkingEndMs[0] : System.currentTimeMillis()) - thinkingStartMs[0])
                                : null,
                        finalizePersistedSteps(stepTracker.values(), "SKIPPED"),
                        totalDurationMs
                );
                persistInterruptedReply(userId, session, userMessage, request, effectivePrepared,
                        assistantReplyBuilder.toString(), interruptedReasoningJson);
            }
            completeQuietly(emitter);
        } catch (Exception exception) {
            log.error("助手流式回复失败 userId={} sessionId={}: {}",
                    userId, session.getId(), exception.getMessage(), exception);
            if (!replyPersisted) {
                sendStreamFailureReply(
                    emitter,
                    userId,
                    session,
                    userMessage,
                    request,
                    effectivePrepared,
                    resolveStreamErrorMessage(exception)
                );
            } else {
                completeQuietly(emitter);
            }
        } finally {
            UserContext.clear();
        }
    }

    /**
     * 流式生成失败时，尽量保存一条失败说明，保证前端能收到完整结束事件。
     */
    private void sendStreamFailureReply(
            SseEmitter emitter,
            Long userId,
            AssistantSession session,
            AssistantMessage userMessage,
            AssistantMessageSendRequest request,
            AssistantAgentOrchestrator.AssistantPreparedResult preparedResult,
            String errorMessage
    ) {
        String assistantReply = "这次调用失败了：" + (StringUtils.hasText(errorMessage) ? errorMessage : "助手流式生成失败");
        try {
            AssistantChatReplyVO replyVO = persistStreamReply(
                    userId,
                    session,
                    userMessage,
                    request,
                    preparedResult,
                    assistantReply,
                    "ERROR"
            );
            sendStreamEvent(emitter, Map.of("type", "delta", "delta", assistantReply));
            sendStreamEvent(emitter, Map.of("type", "done", "reply", replyVO));
            emitter.complete();
        } catch (Exception persistException) {
            sendStreamError(emitter, assistantReply);
        }
    }

    /**
     * 中断内容单独保存，仅用于回看和重试，不进入模型历史或长期记忆。
     */
    private void persistInterruptedReply(
            Long userId,
            AssistantSession session,
            AssistantMessage userMessage,
            AssistantMessageSendRequest request,
            AssistantAgentOrchestrator.AssistantPreparedResult preparedResult,
            String partialReply,
            String reasoningJson
    ) {
        String trimmed = partialReply == null ? "" : partialReply.trim();
        String displayText = StringUtils.hasText(trimmed) ? trimmed + "\n\n" + INTERRUPTED_REPLY_MARKER
                : INTERRUPTED_REPLY_MARKER;
        try {
            persistStreamReply(userId, session, userMessage, request, preparedResult,
                    displayText, "INTERRUPTED", reasoningJson);
        } catch (Exception exception) {
            log.warn("助手中断记录保存失败 sessionId={} userMessageId={}", session.getId(), userMessage.getId(), exception);
        }
    }

    /**
     * 关闭一个可能已经被客户端断开的 emitter。
     */
    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // emitter 已经结束时会抛出异常，忽略即可。
        }
    }

    /**
     * 追加一段模型增量文本并推送给前端。
     */
    private void appendAssistantDelta(SseEmitter emitter, StringBuilder assistantReplyBuilder, String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        sendStreamEvent(emitter, Map.of("type", "delta", "delta", delta));
        assistantReplyBuilder.append(delta);
    }

    /**
     * 追加一段模型思考过程增量并推送给前端。
     */
    private void appendReasoningDelta(SseEmitter emitter, StringBuilder reasoningBuilder, String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        reasoningBuilder.append(delta);
        sendStreamEvent(emitter, Map.of("type", "reasoning_delta", "delta", delta, "source", "PROVIDER"));
    }

    private AssistantAgentOrchestrator.AssistantPreparedResult enrichPreparedWithWebSearch(
            AssistantAgentOrchestrator.AssistantPreparedResult base,
            AssistantWebSearchService.WebSearchOutcome outcome
    ) {
        if (outcome == null) {
            return base;
        }
        List<AssistantTool.ToolExecutionResult> mergedTools = new ArrayList<>();
        if (base.toolExecutions() != null) {
            mergedTools.addAll(base.toolExecutions());
        }
        if (outcome.toolExecution() != null) {
            mergedTools.add(outcome.toolExecution());
        }
        String promptAddition = webSearchService.formatForPrompt(outcome);
        String nextSystemPrompt = StringUtils.hasText(promptAddition)
                ? (StringUtils.hasText(base.systemPrompt()) ? base.systemPrompt().trim() + "\n\n" + promptAddition : promptAddition)
                : base.systemPrompt();
        String webFallback = webSearchService.formatFallbackReply(outcome);
        String nextFallback = StringUtils.hasText(webFallback) ? webFallback : base.fallbackReply();
        return new AssistantAgentOrchestrator.AssistantPreparedResult(
                base.useModel() || webSearchService.canSynthesizeAnswer(),
                nextSystemPrompt,
                base.userPrompt(),
                nextFallback,
                base.reasoningJson(),
                base.toolPlanJson(),
                base.modelName(),
                mergedTools,
                base.usedMemories(),
                base.messages()
        );
    }

    private AssistantAgentOrchestrator.AssistantPreparedResult enrichPreparedWithNativeWebSearch(
            AssistantAgentOrchestrator.AssistantPreparedResult base,
            AiChatService.NativeWebSearchTrace trace
    ) {
        if (trace == null || (trace.items().isEmpty() && trace.queries().isEmpty())) {
            return base;
        }
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> serializedItems = new ArrayList<>();
        for (AiChatService.NativeWebSearchItem item : trace.items()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", item.title());
            row.put("url", item.url());
            row.put("snippet", item.snippet());
            row.put("source", item.source());
            row.put("publishedAt", item.publishedAt());
            row.put("pageRead", item.pageRead());
            serializedItems.add(row);
        }
        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("provider", trace.provider());
        resultPayload.put("queries", trace.queries());
        resultPayload.put("totalCandidates", trace.totalCandidates());
        resultPayload.put("count", trace.items().size());
        resultPayload.put("pagesRead", trace.pagesRead());
        resultPayload.put("items", serializedItems);

        Map<String, Object> argsPayload = new LinkedHashMap<>();
        argsPayload.put("provider", trace.provider());
        if (!trace.queries().isEmpty()) {
            argsPayload.put("query", String.join("；", trace.queries()));
        }

        String summary = "DeepSeek 原生联网搜索命中 " + trace.items().size() + " 条网页来源"
                + (trace.pagesRead() > 0 ? "，并阅读了 " + trace.pagesRead() + " 个页面" : "") + "。";

        AssistantTool.ToolExecutionResult webTool = new AssistantTool.ToolExecutionResult(
                "web.search",
                "SUCCESS",
                toSafeJson(argsPayload),
                toSafeJson(resultPayload),
                summary,
                null,
                now,
                now
        );

        List<AssistantTool.ToolExecutionResult> mergedTools = new ArrayList<>();
        if (base.toolExecutions() != null) {
            base.toolExecutions().stream()
                    .filter(existing -> !"web.search".equals(existing.toolName()))
                    .forEach(mergedTools::add);
        }
        mergedTools.add(webTool);

        return new AssistantAgentOrchestrator.AssistantPreparedResult(
                base.useModel(),
                base.systemPrompt(),
                base.userPrompt(),
                base.fallbackReply(),
                base.reasoningJson(),
                base.toolPlanJson(),
                base.modelName(),
                mergedTools,
                base.usedMemories(),
                base.messages()
        );
    }

    private String toSafeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ignored) {
            return "{}";
        }
    }

    /**
     * 当站内业务工具（公共资源库、个人资料库、笔记、错题本、学情统计、打卡、任务、RAG 等）已成功命中有效结果，
     * 且用户未明确要求联网/实时外部核验时，跳过外部网页检索，避免对站内找资料等操作产生多余的 Bing/联网补调。
     */
    private boolean shouldSkipWebSearchForStationTools(
            AssistantAgentOrchestrator.AssistantPreparedResult prepared,
            String userMessage
    ) {
        if (AssistantWebSearchService.skipWebSearch(userMessage)) return true;
        if (prepared != null && StringUtils.hasText(prepared.reasoningJson())) {
            try {
                if (objectMapper.readTree(prepared.reasoningJson()).path("restrictSearch").asBoolean(false)) return true;
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                // 历史轨迹格式可能不完整，仍使用下方的站内工具检查。
            }
        }
        if (prepared == null || prepared.toolExecutions() == null || prepared.toolExecutions().isEmpty()) {
            return false;
        }
        if (AssistantWebSearchService.isExplicitWebSearchRequest(userMessage)) {
            return false;
        }
        return prepared.toolExecutions().stream()
                .filter(exec -> exec != null && StringUtils.hasText(exec.toolName()) && !"web.search".equals(exec.toolName()))
                .anyMatch(exec -> "SUCCESS".equals(AssistantToolExecutionSupport.resolveStepStatus(exec)));
    }

    private AssistantAgentOrchestrator.AssistantPreparedResult prepareWebSearch(
            AssistantAgentOrchestrator.AssistantPreparedResult prepared, AssistantMessageSendRequest request) {
        return prepareWebSearch(prepared, request, null);
    }

    private AssistantAgentOrchestrator.AssistantPreparedResult prepareWebSearch(
            AssistantAgentOrchestrator.AssistantPreparedResult prepared,
            AssistantMessageSendRequest request,
            java.util.function.Consumer<AssistantAgentOrchestrator.ToolStepEvent> stepListener) {
        if (!Boolean.TRUE.equals(request.getWebSearch()) || webSearchService == null) return prepared;
        if (shouldSkipWebSearchForStationTools(prepared, request.getContentText())) return prepared;
        // 当前增强提示不参与检索词改写；只使用历史和用户原始问题。
        var history = prepared.messages().subList(0, Math.max(0, prepared.messages().size() - 1));
        String question = request.getContentText().trim();
        String query = webSearchService.planQuery(question, history, prepared.modelName());
        if (!StringUtils.hasText(query)) return prepared;
        String previewQuery = query.length() <= 36 ? query : query.substring(0, 36) + "…";
        AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search", "RUNNING",
                "正在检索：" + previewQuery, 2);
        try {
            // 保留原始问题用于核对结果主题，不能只按模型改写后的日期或泛化关键词判断搜索成功。
            AssistantWebSearchService.WebSearchOutcome outcome = webSearchService.search(query, question, prepared.modelName());
            if (outcome != null && outcome.toolExecution() != null) {
                AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                        AssistantToolExecutionSupport.resolveStepStatus(outcome.toolExecution()),
                        AssistantToolExecutionSupport.summarizeStepDetail(outcome.toolExecution()), 2);
            } else {
                AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                        "EMPTY", "未找到直接相关网页", 2);
            }
            return enrichPreparedWithWebSearch(prepared, outcome);
        } catch (RuntimeException exception) {
            AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                    "FAILED", "联网检索暂时不可用", 2);
            throw exception;
        }
    }

    private String enrichReasoningJson(
            String baseReasoningJson,
            String thinkingText,
            Long thinkingDurationMs,
            List<AssistantAgentOrchestrator.ToolStepEvent> toolSteps,
            Long totalDurationMs
    ) {
        boolean hasThinking = StringUtils.hasText(thinkingText);
        boolean hasSteps = toolSteps != null && !toolSteps.isEmpty();
        boolean hasTotalDuration = totalDurationMs != null && totalDurationMs >= 0L;
        if (!hasThinking && !hasSteps && !hasTotalDuration) {
            return baseReasoningJson;
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        if (StringUtils.hasText(baseReasoningJson)) {
            try {
                JsonNode existing = objectMapper.readTree(baseReasoningJson);
                if (existing != null && existing.isObject()) {
                    existing.fields().forEachRemaining(entry -> merged.put(entry.getKey(), entry.getValue()));
                }
            } catch (Exception ignored) {
                merged.put("raw", baseReasoningJson);
            }
        }
        if (hasThinking) {
            merged.put("thinkingText", thinkingText);
            merged.put("thinkingSource", "PROVIDER");
            if (thinkingDurationMs != null && thinkingDurationMs >= 0L) {
                merged.put("thinkingDurationMs", thinkingDurationMs);
            }
        }
        if (hasTotalDuration) {
            merged.put("totalDurationMs", totalDurationMs);
        }
        if (hasSteps) {
            List<Map<String, Object>> serializedSteps = new ArrayList<>();
            for (AssistantAgentOrchestrator.ToolStepEvent step : toolSteps) {
                if (step == null || !StringUtils.hasText(step.stepId())) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("stepId", step.stepId());
                row.put("toolName", step.toolName());
                row.put("label", step.label());
                row.put("status", step.status());
                row.put("detail", step.detail() == null ? "" : step.detail());
                row.put("round", step.round());
                serializedSteps.add(row);
            }
            if (!serializedSteps.isEmpty()) {
                merged.put("toolSteps", serializedSteps);
            }
        }
        try {
            return objectMapper.writeValueAsString(merged);
        } catch (Exception ignored) {
            return baseReasoningJson;
        }
    }

    /**
     * 不调用模型时，把兜底回复拆成小段模拟流式输出。
     */
    private void emitFallbackReply(SseEmitter emitter, StringBuilder assistantReplyBuilder, String fallbackReply) {
        if (!StringUtils.hasText(fallbackReply)) {
            return;
        }
        int start = 0;
        while (start < fallbackReply.length()) {
            int end = Math.min(fallbackReply.length(), start + 16);
            String delta = fallbackReply.substring(start, end);
            appendAssistantDelta(emitter, assistantReplyBuilder, delta);
            start = end;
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
            AssistantAgentOrchestrator.AssistantPreparedResult preparedResult,
            String assistantReply,
            String messageType
    ) {
        return persistStreamReply(
                userId, session, userMessage, request, preparedResult, assistantReply, messageType, preparedResult.reasoningJson()
        );
    }

    private AssistantChatReplyVO persistStreamReply(
            Long userId,
            AssistantSession session,
            AssistantMessage userMessage,
            AssistantMessageSendRequest request,
            AssistantAgentOrchestrator.AssistantPreparedResult preparedResult,
            String assistantReply,
            String messageType,
            String reasoningJson
    ) {
        AssistantMessage assistantMessage = new AssistantMessage();
        assistantMessage.setSessionId(session.getId());
        assistantMessage.setUserId(userId);
        assistantMessage.setReplyToMessageId(userMessage.getId());
        assistantMessage.setRole("ASSISTANT");
        assistantMessage.setMessageType(messageType);
        assistantMessage.setContentText(assistantReply);
        assistantMessage.setReasoningJson(reasoningJson);
        assistantMessage.setToolPlanJson(preparedResult.toolPlanJson());
        assistantMessage.setModelName(preparedResult.modelName());
        assistantMessage.setTokenInput(estimateTokens(request.getContentText()));
        assistantMessage.setTokenOutput(estimateTokens(assistantReply));
        assistantMessageMapper.insert(assistantMessage);

        List<AssistantTool.ToolExecutionResult> executions = preparedResult.toolExecutions();
        List<AssistantToolCall> toolCalls = saveToolCalls(session.getId(), assistantMessage.getId(), executions);
        session.setLastMessageAt(LocalDateTime.now());
        assistantSessionMapper.update(null, new LambdaUpdateWrapper<AssistantSession>()
                .eq(AssistantSession::getId, session.getId())
                .set(AssistantSession::getLastMessageAt, session.getLastMessageAt()));
        if ("TEXT".equals(messageType)) {
            assistantAgentOrchestrator.captureConversationMemory(userId, session, request.getContentText().trim(), assistantReply);
        }

        return buildChatReplyVO(session, userMessage, assistantMessage, toolCalls, preparedResult.usedMemories());
    }

    /**
     * 构造 SSE 的会话事件。
     */
    private Map<String, Object> buildSessionEventPayload(AssistantSession session, AssistantMessage userMessage) {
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
    private Map<String, Object> buildTraceEventPayload(AssistantAgentOrchestrator.AssistantPreparedResult preparedResult) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "trace");
        payload.put("modelName", preparedResult.modelName());
        payload.put("reasoningJson", preparedResult.reasoningJson());
        payload.put("toolPlanJson", preparedResult.toolPlanJson());
        payload.put("toolCalls", preparedResult.toolExecutions().stream().map(this::toPreviewToolCallVO).toList());
        payload.put("usedMemories", toRelevantMemoryVOList(preparedResult.usedMemories()));
        return payload;
    }

    /** 将准备阶段采集到的步骤按 stepId 合并为最终状态并保序，避免瞬时闪烁。 */
    private Map<String, AssistantAgentOrchestrator.ToolStepEvent> collapseToolStepsMap(
            List<AssistantAgentOrchestrator.ToolStepEvent> preparedSteps
    ) {
        Map<String, AssistantAgentOrchestrator.ToolStepEvent> collapsed = new LinkedHashMap<>();
        if (preparedSteps == null || preparedSteps.isEmpty()) {
            return collapsed;
        }
        for (AssistantAgentOrchestrator.ToolStepEvent step : preparedSteps) {
            upsertStep(collapsed, step);
        }
        return collapsed;
    }

    private void upsertStep(
            Map<String, AssistantAgentOrchestrator.ToolStepEvent> tracker,
            AssistantAgentOrchestrator.ToolStepEvent step
    ) {
        if (tracker == null || step == null || !StringUtils.hasText(step.stepId())) {
            return;
        }
        tracker.put(step.stepId(), step);
    }

    private List<AssistantAgentOrchestrator.ToolStepEvent> finalizePersistedSteps(
            java.util.Collection<AssistantAgentOrchestrator.ToolStepEvent> steps,
            String runningFallbackStatus
    ) {
        if (steps == null || steps.isEmpty()) {
            return List.of();
        }
        List<AssistantAgentOrchestrator.ToolStepEvent> finalized = new ArrayList<>(steps.size());
        for (AssistantAgentOrchestrator.ToolStepEvent step : steps) {
            if (step == null) continue;
            if ("RUNNING".equalsIgnoreCase(step.status())) {
                finalized.add(new AssistantAgentOrchestrator.ToolStepEvent(
                        step.stepId(),
                        step.toolName(),
                        step.label(),
                        runningFallbackStatus,
                        "SKIPPED".equals(runningFallbackStatus) ? "已中断" : step.detail(),
                        step.round()
                ));
            } else {
                finalized.add(step);
            }
        }
        return finalized;
    }

    private Map<String, Object> buildToolStepEventPayload(AssistantAgentOrchestrator.ToolStepEvent step) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "tool_step");
        payload.put("stepId", step.stepId());
        payload.put("toolName", step.toolName());
        payload.put("label", step.label());
        payload.put("status", step.status());
        payload.put("detail", step.detail() == null ? "" : step.detail());
        payload.put("round", step.round());
        return payload;
    }

    /**
     * 推送一个 SSE 事件。
     */
    private void sendStreamEvent(SseEmitter emitter, Object payload) {
        try {
            emitter.send(SseEmitter.event().data(payload, MediaType.APPLICATION_JSON));
        } catch (Exception exception) {
            // 推送失败几乎都意味着前端已经断开（停止生成、关闭页面等），按中止处理。
            throw new AiStreamAbortedException("SSE 推送失败: " + resolveStreamErrorMessage(exception), exception);
        }
    }

    /**
     * 推送 SSE 错误事件。
     */
    private void sendStreamError(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event().data(Map.of("type", "error", "message", message), MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (Exception ignored) {
            emitter.completeWithError(new RuntimeException(message));
        }
    }

    /**
     * 提取适合展示给用户的流式错误信息。
     */
    private String resolveStreamErrorMessage(Throwable throwable) {
        if (throwable instanceof BusinessException businessException) {
            return businessException.getMessage();
        }
        if (throwable != null && StringUtils.hasText(throwable.getMessage())) {
            return throwable.getMessage().trim();
        }
        return "助手流式生成失败";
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
     * 读取最近消息，按时间正序返回。
     */
    private AssistantSessionDetailVO loadMessagePage(AssistantSession session, Integer messageLimit, Long beforeMessageId) {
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
        var messageIds = new java.util.LinkedHashSet<Long>();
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
    private AssistantSessionDetailVO buildSessionDetail(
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
    private AssistantMessageVO toMessageVO(AssistantMessage message) {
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
    private AssistantChatReplyVO buildChatReplyVO(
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
     * 粗略估算 token。
     */
    private int estimateTokens(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return Math.max(1, text.trim().length() / 4);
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
