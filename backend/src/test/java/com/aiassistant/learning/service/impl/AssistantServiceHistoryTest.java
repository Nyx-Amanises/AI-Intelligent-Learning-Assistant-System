package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.AssistantToolCall;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantPreparedResult;
import com.aiassistant.learning.service.assistant.AssistantConversationHistory;
import com.aiassistant.learning.service.assistant.AssistantContextBinder;
import com.aiassistant.learning.service.assistant.AssistantActionService;
import com.aiassistant.learning.service.assistant.AssistantWebSearchService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.TaskRejectedException;

class AssistantServiceHistoryTest {
    private final AssistantSessionMapper sessions = mock(AssistantSessionMapper.class);
    private final AssistantMessageMapper messages = mock(AssistantMessageMapper.class);
    private final AssistantToolCallMapper tools = mock(AssistantToolCallMapper.class);
    private final AiChatService chat = mock(AiChatService.class);
    private final AssistantAgentOrchestrator orchestrator = mock(AssistantAgentOrchestrator.class);
    private final AssistantConversationHistory history = mock(AssistantConversationHistory.class);
    private final AssistantSession session = new AssistantSession();
    private final List<AssistantMessage> inserted = new ArrayList<>();
    private final List<ChatMessage> previous = List.of(new ChatMessage("user", "请记住变量n是7"),
            new ChatMessage("assistant", "好的，n是7"));
    private final List<ChatMessage> withCurrent = List.of(previous.get(0), previous.get(1),
            new ChatMessage("user", "结合资料回答：那n乘2是多少？"));
    private long nextId = 100;

    @BeforeAll
    static void metadata() {
        MapperBuilderAssistant builder = new MapperBuilderAssistant(new MybatisConfiguration(), "assistant-service-history-test");
        TableInfoHelper.initTableInfo(builder, AssistantMessage.class);
        TableInfoHelper.initTableInfo(builder, AssistantSession.class);
        TableInfoHelper.initTableInfo(builder, AssistantToolCall.class);
    }

    @BeforeEach
    void setup() {
        session.setId(42L);
        session.setUserId(7L);
        session.setTitle("上下文会话");
        when(sessions.selectOne(any())).thenReturn(session);
        when(history.loadBefore(7L, 42L, 100L)).thenReturn(previous);
        doAnswer(invocation -> {
            AssistantMessage message = invocation.getArgument(0);
            message.setId(nextId++);
            message.setCreatedAt(LocalDateTime.of(2026, 10, 29, 12, 0));
            inserted.add(message);
            return 1;
        }).when(messages).insert(any(AssistantMessage.class));
        when(tools.selectList(any())).thenReturn(List.of());
        when(orchestrator.prepare(anyLong(), any(), anyString(), any(), anyList(), any())).thenCallRealMethod();
    }

    @Test
    void synchronousReplyLoadsHistoryAfterUserInsertAndPassesSnapshotToRespond() {
        when(orchestrator.respond(eq(7L), same(session), eq("那n乘2是多少？"), eq("test-model"), same(previous)))
                .thenReturn(new AssistantAgentOrchestrator.AssistantAgentResult("14", "{}", "{}", "test-model", List.of(), List.of()));
        var result = service(Runnable::run).sendMessage(7L, 42L, request());

        var order = inOrder(messages, history, orchestrator);
        order.verify(messages).insert(any(AssistantMessage.class));
        order.verify(history).loadBefore(7L, 42L, 100L);
        order.verify(orchestrator).respond(7L, session, "那n乘2是多少？", "test-model", previous);
        assertEquals(2, inserted.size());
        assertEquals("USER", inserted.get(0).getRole());
        assertNull(inserted.get(0).getReplyToMessageId());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        assertEquals("TEXT", inserted.get(1).getMessageType());
        assertEquals("14", result.getAssistantMessage().getContentText());
        verify(chat, never()).chat(anyString(), anyList(), anyString(), anyDouble());
    }

    @Test
    void streamUsesPreparedRoleMessagesWithCurrentPromptOnlyOnce() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        doAnswer(invocation -> {
            Consumer<String> delta = invocation.getArgument(4);
            delta.accept("14");
            return null;
        }).when(chat).streamChat(eq("system"), eq(withCurrent), eq("test-model"), eq(0.3), any(), any(), eq(true));

        service(Runnable::run).streamMessage(7L, 42L, request());

        verify(history).loadBefore(7L, 42L, 100L);
        verify(orchestrator).prepare(7L, session, "那n乘2是多少？", "test-model", previous);
        verify(chat).streamChat(eq("system"), eq(withCurrent), eq("test-model"), eq(0.3), any(), any(), eq(true));
        verify(chat, never()).streamChat(anyString(), anyString(), anyString(), anyDouble(), any());
        assertEquals(2, inserted.size());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        assertEquals("TEXT", inserted.get(1).getMessageType());
        verify(orchestrator).captureConversationMemory(7L, session, "那n乘2是多少？", "14");
    }

    @Test
    void lateStreamOnlyUpdatesActivityTimeAndCannotRestoreAnOldConfirmation() {
        List<Runnable> queued = new ArrayList<>();
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        session.setPendingActionType("ACTION_CONFIRMATION");
        session.setPendingActionPayloadJson("{\"actionId\":\"old-preview\"}");
        service(queued::add).streamMessage(7L, 42L, request());
        // prepare 与 merge 均已异步移入流式线程池，验证 streamMessage 主线程不阻塞在 prepare 上
        verify(orchestrator, never()).prepare(anyLong(), any(), anyString(), any(), anyList(), any());
        clearInvocations(sessions);
        queued.get(0).run();
        // mergePreparedSessionState 会更新一次合并后的会话状态，而最终落库回复仅更新 last_message_at
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AssistantSession>> update =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(sessions).update(isNull(), update.capture());
        assertTrue(update.getValue().getSqlSet().contains("last_message_at"));
        assertFalse(update.getValue().getSqlSet().contains("pending_action"));
        assertFalse(update.getValue().getSqlSet().contains("current_context"));
    }

    @Test
    void streamFailureIsStoredAsErrorForDisplayWithoutCapturingMemory() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        doThrow(new BusinessException("测试模型失败")).when(chat).streamChat(anyString(), anyList(), anyString(), anyDouble(), any(), any(), anyBoolean());
        service(Runnable::run).streamMessage(7L, 42L, request());

        assertEquals(2, inserted.size());
        assertEquals("ERROR", inserted.get(1).getMessageType());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        assertEquals("这次调用失败了：测试模型失败", inserted.get(1).getContentText());
        verify(orchestrator, never()).captureConversationMemory(anyLong(), any(), anyString(), anyString());
    }

    @Test
    void partialStopIsStoredAsInterruptedWithExplicitParentAndNoMemory() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        doAnswer(invocation -> {
            Consumer<String> delta = invocation.getArgument(4);
            delta.accept("算到一半");
            throw new AiStreamAbortedException("user stopped");
        }).when(chat).streamChat(anyString(), anyList(), anyString(), anyDouble(), any(), any(), anyBoolean());
        service(Runnable::run).streamMessage(7L, 42L, request());

        assertEquals(2, inserted.size());
        assertEquals("INTERRUPTED", inserted.get(1).getMessageType());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        assertEquals("算到一半\n\n（回答已停止）", inserted.get(1).getContentText());
        verify(orchestrator, never()).captureConversationMemory(anyLong(), any(), anyString(), anyString());
    }

    @Test
    void stopBeforeAnyTextLeavesARetryableInterruptedReply() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        doThrow(new AiStreamAbortedException("stopped")).when(chat).streamChat(anyString(), anyList(), anyString(), anyDouble(), any(), any(), anyBoolean());
        service(Runnable::run).streamMessage(7L, 42L, request());
        assertEquals(2, inserted.size());
        assertEquals("INTERRUPTED", inserted.get(1).getMessageType());
        assertEquals("（回答已停止）", inserted.get(1).getContentText());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        verify(orchestrator, never()).captureConversationMemory(anyLong(), any(), anyString(), anyString());
    }

    @Test
    void disconnectBeforeFirstSessionEventStillSavesAnInterruptedReply() {
        List<Runnable> pending = new ArrayList<>();
        var emitter = service(pending::add).streamMessage(7L, 42L, request());
        emitter.complete();
        pending.get(0).run();

        assertEquals(2, inserted.size());
        assertEquals("INTERRUPTED", inserted.get(1).getMessageType());
        assertEquals("（回答已停止）", inserted.get(1).getContentText());
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        verifyNoInteractions(chat, orchestrator);
    }

    @Test
    void stopDuringPreparationKeepsTheOriginalQuestionAndRetryAddsOnlyAnAnswer() throws Exception {
        doAnswer(invocation -> {
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> listener = invocation.getArgument(5);
            listener.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                    "plan", "plan", "分析问题", "RUNNING", "正在分析…", 0));
            throw new AiStreamAbortedException("stopped during preparation");
        }).doReturn(prepared(false)).when(orchestrator).prepare(
                eq(7L), same(session), eq("那n乘2是多少？"), eq("test-model"), same(previous), any());
        var service = service(Runnable::run);
        service.streamMessage(7L, 42L, request());

        assertEquals(2, inserted.size());
        var parent = inserted.get(0);
        var stopped = inserted.get(1);
        assertEquals("INTERRUPTED", stopped.getMessageType());
        assertEquals("（回答已停止）", stopped.getContentText());
        assertEquals(parent.getId(), stopped.getReplyToMessageId());
        assertEquals("SKIPPED", new ObjectMapper().readTree(stopped.getReasoningJson())
                .path("toolSteps").get(0).path("status").asText());
        verify(orchestrator, never()).captureConversationMemory(anyLong(), any(), anyString(), anyString());

        when(messages.selectOne(any())).thenReturn(parent);
        var retry = request();
        retry.setRegenerateFromMessageId(parent.getId());
        retry.setContextType("GENERAL");
        service.streamMessage(7L, 42L, retry);

        verify(history, times(2)).loadBefore(7L, 42L, parent.getId());
        assertEquals(List.of("USER", "ASSISTANT", "ASSISTANT"), inserted.stream().map(AssistantMessage::getRole).toList());
        assertEquals(parent.getId(), inserted.get(2).getReplyToMessageId());
        assertEquals("TEXT", inserted.get(2).getMessageType());
        verify(orchestrator).captureConversationMemory(7L, session, "那n乘2是多少？", "请确认使用哪份资料");
    }

    @Test
    void workflowFallbackRemainsSuccessfulTextAndUsesNoModel() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        service(Runnable::run).streamMessage(7L, 42L, request());
        assertEquals("TEXT", inserted.get(1).getMessageType());
        assertEquals("请确认使用哪份资料", inserted.get(1).getContentText());
        assertFalse(inserted.get(1).getReasoningJson().contains("thinkingText"));
        assertEquals(100L, inserted.get(1).getReplyToMessageId());
        verifyNoInteractions(chat);
        verify(orchestrator).captureConversationMemory(7L, session, "那n乘2是多少？", "请确认使用哪份资料");
    }

    @Test
    void nativeReasoningHasProviderProvenanceWithoutSyntheticMinimumTime() throws Exception {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        doAnswer(invocation -> {
            Consumer<String> reasoning = invocation.getArgument(5);
            Consumer<String> answer = invocation.getArgument(4);
            reasoning.accept("由前文 n=7，计算 7×2。");
            answer.accept("14");
            return null;
        }).when(chat).streamChat(anyString(), anyList(), anyString(), anyDouble(), any(), any(), eq(true));
        service(Runnable::run).streamMessage(7L, 42L, request());
        var reasoning = new ObjectMapper().readTree(inserted.get(1).getReasoningJson());
        assertEquals("PROVIDER", reasoning.path("thinkingSource").asText());
        assertEquals("由前文 n=7，计算 7×2。", reasoning.path("thinkingText").asText());
        assertTrue(reasoning.path("thinkingDurationMs").asLong() >= 0);
    }

    @Test
    void explicitNoSearchDisablesNativeAndFallbackWebEvenWithTheSwitchEnabled() {
        var web = mock(AssistantWebSearchService.class);
        var request = request();
        String question = "请直接用你的知识回答，不需要搜索资料。什么是时间复杂度？";
        request.setWebSearch(true);
        request.setContentText(question);
        when(orchestrator.prepare(7L, session, question, "test-model", previous)).thenReturn(prepared(true));
        doAnswer(invocation -> {
            Consumer<String> answer = invocation.getArgument(4);
            answer.accept("时间复杂度描述算法的时间开销随输入规模的增长趋势。");
            return null;
        }).when(chat).streamChat(anyString(), anyList(), anyString(), anyDouble(), any(), any(), eq(true));
        service(Runnable::run, web).streamMessage(7L, 42L, request);
        verify(chat, never()).supportsNativeWebSearch(anyString());
        verifyNoInteractions(web);
        assertTrue(inserted.get(1).getContentText().contains("增长趋势"));
    }

    @Test
    void webSwitchPlansFirstAndDoesNotSearchWhenUnnecessary() {
        var web = mock(AssistantWebSearchService.class);
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        when(web.planQuery(anyString(), anyList(), anyString())).thenReturn("");
        var request = request();
        request.setWebSearch(true);
        service(Runnable::run, web).streamMessage(7L, 42L, request);
        verify(web).planQuery("那n乘2是多少？", previous, "test-model");
        verify(web, never()).search(anyString(), anyString(), anyString());
        assertEquals("请确认使用哪份资料", inserted.get(1).getContentText());
    }

    @Test
    void searchResultsMustBeSynthesizedEvenIfPlannerInitiallyReturnedADirectReply() {
        var web = mock(AssistantWebSearchService.class);
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        var outcome = new AssistantWebSearchService.WebSearchOutcome("完整查询", "Bing", List.of(), null);
        when(web.planQuery(anyString(), anyList(), anyString())).thenReturn("完整查询");
        when(web.search("完整查询", "那n乘2是多少？", "test-model")).thenReturn(outcome);
        when(web.formatForPrompt(outcome)).thenReturn("证据不足，不得猜测");
        when(web.canSynthesizeAnswer()).thenReturn(true);
        doAnswer(invocation -> {
            Consumer<String> answer = invocation.getArgument(4);
            answer.accept("本次未能核实当前信息。");
            return null;
        }).when(chat).streamChat(contains("证据不足"), eq(withCurrent), eq("test-model"), anyDouble(), any(), any(), eq(true));
        var request = request();
        request.setWebSearch(true);
        service(Runnable::run, web).streamMessage(7L, 42L, request);
        verify(web).search("完整查询", "那n乘2是多少？", "test-model");
        assertEquals("本次未能核实当前信息。", inserted.get(1).getContentText());
    }

    @Test
    void synchronousWebRequestUsesSameRoutingAndNeverFabricatesReasoning() {
        var web = mock(AssistantWebSearchService.class);
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        when(web.planQuery(anyString(), anyList(), anyString())).thenReturn("");
        var request = request();
        request.setWebSearch(true);
        request.setDeepThinking(true);
        var reply = service(Runnable::run, web).sendMessage(7L, 42L, request);
        assertEquals("请确认使用哪份资料", reply.getAssistantMessage().getContentText());
        assertFalse(reply.getAssistantMessage().getReasoningJson().contains("thinkingText"));
        verify(web, never()).search(anyString(), anyString(), anyString());
        verifyNoInteractions(chat);
    }

    @Test
    void disabledWebSearchDoesNotInvokeRouterOrNetwork() {
        var web = mock(AssistantWebSearchService.class);
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(false));
        var request = request();
        request.setWebSearch(false);
        service(Runnable::run, web).streamMessage(7L, 42L, request);
        verifyNoInteractions(web);
    }

    @Test
    void synchronousThrowsAndAsyncPrepareFailurePersistsErrorReplyOverSse() {
        when(orchestrator.respond(7L, session, "那n乘2是多少？", "test-model", previous)).thenThrow(new BusinessException("sync failed"));
        assertThrows(BusinessException.class, () -> service(Runnable::run).sendMessage(7L, 42L, request()));
        assertEquals(1, inserted.size());

        when(history.loadBefore(7L, 42L, 101L)).thenReturn(previous);
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenThrow(new BusinessException("prepare failed"));
        assertNotNull(service(Runnable::run).streamMessage(7L, 42L, request()));
        // 流式 prepare 异步执行：异常通过 SSE 错误回复落库并推送，而不是阻塞主线程抛错
        assertEquals(3, inserted.size());
        assertEquals("ERROR", inserted.get(2).getMessageType());
        assertTrue(inserted.get(2).getContentText().contains("prepare failed"));
    }

    @Test
    void rejectedExecutorKeepsErrorEventPathWithoutAnAssistantSuccessRow() {
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous)).thenReturn(prepared(true));
        assertNotNull(service(command -> { throw new TaskRejectedException("busy"); }).streamMessage(7L, 42L, request()));
        assertEquals(1, inserted.size());
        verifyNoInteractions(chat);
        verify(orchestrator, never()).captureConversationMemory(anyLong(), any(), anyString(), anyString());
    }

    @Test
    void visibleHistoryWithSameTimestampKeepsStableIdOrder() {
        AssistantMessage a = saved(3L), b = saved(1L), c = saved(2L);
        when(messages.selectList(any())).thenReturn(List.of(a, b, c));
        var detail = service(Runnable::run).getSessionDetail(7L, 42L, 30);
        assertEquals(List.of(1L, 2L, 3L), detail.getMessages().stream().map(message -> message.getId()).toList());
        @SuppressWarnings("unchecked") ArgumentCaptor<LambdaQueryWrapper<AssistantMessage>> query = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(messages).selectList(query.capture());
        assertTrue(query.getValue().getSqlSegment().contains("ORDER BY id DESC"));
    }

    @Test
    void toolSummaryAndReplyParentSurviveSavingAndReloading() {
        var time = LocalDateTime.of(2026, 10, 29, 12, 0);
        var execution = new com.aiassistant.learning.service.assistant.AssistantTool.ToolExecutionResult(
                "practice.detail", "SUCCESS", "{\"practiceSessionId\":22}", "{\"sessionId\":22}",
                "已读取练习22，2道简答题等待评分。", null, time, time.plusSeconds(1));
        when(orchestrator.respond(7L, session, "那n乘2是多少？", "test-model", previous))
                .thenReturn(new AssistantAgentOrchestrator.AssistantAgentResult("练习分析", "{}", "{}", "test-model", List.of(execution), List.of()));
        var reply = service(Runnable::run).sendMessage(7L, 42L, request());
        assertEquals(100L, reply.getAssistantMessage().getReplyToMessageId());
        assertEquals(reply.getAssistantMessage().getId(), reply.getToolCalls().get(0).getMessageId());
        assertEquals(execution.summaryText(), reply.getToolCalls().get(0).getSummaryText());
        var captured = ArgumentCaptor.forClass(AssistantToolCall.class);
        verify(tools).insert(captured.capture());
        assertEquals(execution.summaryText(), captured.getValue().getSummaryText());
        when(tools.selectList(any())).thenReturn(List.of(captured.getValue()));
        when(messages.selectList(any())).thenReturn(inserted);
        var restored = service(Runnable::run).getSessionDetail(7L, 42L, 30);
        assertEquals(execution.summaryText(), restored.getRecentToolCalls().get(0).getSummaryText());
        assertEquals(100L, restored.getMessages().get(1).getReplyToMessageId());
    }

    @Test
    void syncAndStreamingRegenerationKeepSeparateToolCallsAndReuseOneQuestion() {
        var time = LocalDateTime.of(2026, 10, 29, 12, 0);
        var tool = new com.aiassistant.learning.service.assistant.AssistantTool.ToolExecutionResult(
                "practice.list", "SUCCESS", "{}", "{}", "2 份练习", null, time, time.plusSeconds(1));
        when(orchestrator.respond(7L, session, "那n乘2是多少？", "test-model", previous))
                .thenReturn(new AssistantAgentOrchestrator.AssistantAgentResult(
                        "练习分析", "{}", "{}", "test-model", List.of(tool), List.of()));
        when(orchestrator.prepare(7L, session, "那n乘2是多少？", "test-model", previous))
                .thenReturn(new AssistantPreparedResult(false, "", "", "再次分析", "{}", "{}",
                        "test-model", List.of(tool), List.of(), withCurrent));
        var service = service(Runnable::run);
        var initial = service.sendMessage(7L, 42L, request());
        var original = inserted.get(0);
        when(messages.selectOne(any())).thenReturn(original);
        var retry = request();
        retry.setContextType("GENERAL");
        retry.setRegenerateFromMessageId(original.getId());
        var second = service.sendMessage(7L, 42L, retry);
        service.streamMessage(7L, 42L, retry);

        assertEquals(initial.getUserMessage().getId(), second.getUserMessage().getId());
        assertEquals(initial.getUserMessage().getReplay(), second.getUserMessage().getReplay());
        assertEquals(4, inserted.size());
        var versions = inserted.subList(1, 4);
        assertTrue(versions.stream().allMatch(answer -> "ASSISTANT".equals(answer.getRole())
                && original.getId().equals(answer.getReplyToMessageId()) && "TEXT".equals(answer.getMessageType())));
        var calls = ArgumentCaptor.forClass(AssistantToolCall.class);
        verify(tools, times(3)).insert(calls.capture());
        assertEquals(versions.stream().map(AssistantMessage::getId).toList(),
                calls.getAllValues().stream().map(AssistantToolCall::getMessageId).toList());
        verify(history, times(3)).loadBefore(7L, 42L, original.getId());
    }

    @Test
    void updateMessageFeedbackValidatesRoleAndValueAndPersists() {
        AssistantMessage assistantMsg = saved(201L);
        when(messages.selectOne(any())).thenReturn(assistantMsg);

        var liked = service(Runnable::run).updateMessageFeedback(7L, 42L, 201L, "up");
        assertEquals("UP", liked.getFeedback());
        assertNotNull(liked.getFeedbackAt());

        var cleared = service(Runnable::run).updateMessageFeedback(7L, 42L, 201L, "  ");
        assertNull(cleared.getFeedback());
        assertNull(cleared.getFeedbackAt());

        assertThrows(BusinessException.class,
                () -> service(Runnable::run).updateMessageFeedback(7L, 42L, 201L, "LOVE"));

        AssistantMessage userMsg = saved(202L);
        userMsg.setRole("USER");
        when(messages.selectOne(any())).thenReturn(userMsg);
        assertThrows(BusinessException.class,
                () -> service(Runnable::run).updateMessageFeedback(7L, 42L, 202L, "DOWN"));
    }

    @Test
    void streamPersistsToolStepsAndTotalDurationEvenWithoutThinkingText() throws Exception {
        doAnswer(invocation -> {
            Consumer<AssistantAgentOrchestrator.ToolStepEvent> listener = invocation.getArgument(5);
            listener.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                    "r0-plan", "plan", "分析问题与规划步骤", "RUNNING", "正在分析…", 0));
            listener.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                    "r0-plan", "plan", "分析问题与规划步骤", "SUCCESS", "已识别为：资料问答", 0));
            listener.accept(new AssistantAgentOrchestrator.ToolStepEvent(
                    "r2-study_resource.recommend-1", "study_resource.recommend", "搜索公共资源库", "SUCCESS", "已找到 2 份教材", 2));
            return prepared(false);
        }).when(orchestrator).prepare(eq(7L), same(session), eq("那n乘2是多少？"), eq("test-model"), same(previous), any());

        service(Runnable::run).streamMessage(7L, 42L, request());

        var reasoning = new ObjectMapper().readTree(inserted.get(1).getReasoningJson());
        assertFalse(reasoning.has("thinkingText"));
        assertTrue(reasoning.has("totalDurationMs"));
        assertTrue(reasoning.path("totalDurationMs").asLong() >= 0L);
        assertEquals(2, reasoning.path("toolSteps").size());
        assertEquals("SUCCESS", reasoning.path("toolSteps").get(0).path("status").asText());
        assertEquals(2, reasoning.path("toolSteps").get(1).path("round").asInt());
    }

    @Test
    void concurrentPendingStateIsNotOverwrittenAfterLockFreePrepare() {
        AssistantSession freshSession = new AssistantSession();
        freshSession.setId(42L);
        freshSession.setUserId(7L);
        freshSession.setTitle("上下文会话");
        freshSession.setPendingActionType("ACTION_CONFIRMATION");
        freshSession.setPendingActionPayloadJson("{\"actionId\":\"newer-request\"}");

        when(sessions.selectOne(any()))
                .thenReturn(session)
                .thenReturn(freshSession);
        doAnswer(invocation -> {
            AssistantSession working = invocation.getArgument(1);
            working.setPendingActionType("MATERIAL_SELECTION");
            working.setPendingActionPayloadJson("{\"actionId\":\"stale-prepare\"}");
            return prepared(false);
        }).when(orchestrator).prepare(eq(7L), same(session), eq("那n乘2是多少？"), eq("test-model"), same(previous), any());

        service(Runnable::run).streamMessage(7L, 42L, request());

        verify(sessions, times(2)).selectOne(any());
        assertEquals("ACTION_CONFIRMATION", freshSession.getPendingActionType());
        assertEquals("{\"actionId\":\"newer-request\"}", freshSession.getPendingActionPayloadJson());
    }

    private AssistantServiceImpl service(Executor executor) {
        return service(executor, null);
    }

    private AssistantServiceImpl service(Executor executor, AssistantWebSearchService web) {
        return new AssistantServiceImpl(sessions, messages, tools, chat, orchestrator, history, mock(AssistantContextBinder.class), mock(AssistantActionService.class), new ObjectMapper(), executor, web);
    }

    private AssistantPreparedResult prepared(boolean useModel) {
        return new AssistantPreparedResult(useModel, "system", "结合资料回答：那n乘2是多少？", "请确认使用哪份资料",
                "{}", "{}", "test-model", List.of(), List.of(), withCurrent);
    }

    private AssistantMessageSendRequest request() {
        AssistantMessageSendRequest request = new AssistantMessageSendRequest();
        request.setContentText("  那n乘2是多少？  ");
        request.setModelName("test-model");
        return request;
    }

    private AssistantMessage saved(Long id) {
        AssistantMessage message = new AssistantMessage();
        message.setId(id);
        message.setSessionId(42L);
        message.setUserId(7L);
        message.setRole("ASSISTANT");
        message.setMessageType("TEXT");
        message.setContentText("test");
        message.setCreatedAt(LocalDateTime.of(2026, 10, 29, 12, 0));
        return message;
    }
}
