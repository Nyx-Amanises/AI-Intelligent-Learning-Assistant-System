package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantPreparedResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.ToolStepEvent;
import com.aiassistant.learning.service.assistant.AssistantWebSearchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AssistantReplyGeneratorTest {
    private static final String QUESTION = "请联网核实最新版本";
    private final ObjectMapper mapper = new ObjectMapper();
    private final AiChatService chat = mock(AiChatService.class);
    private final AssistantWebSearchService web = mock(AssistantWebSearchService.class);
    private final AssistantReplyGenerator generator = new AssistantReplyGenerator(chat, web, mapper);
    private final AiChatService.ChatMessage previous = new AiChatService.ChatMessage("user", "上轮问题");
    private final List<AiChatService.ChatMessage> messages = List.of(
            previous, new AiChatService.ChatMessage("user", "当前问题与补充资料"));

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nativeSearchRecordsOneFinalSourceAndCollapsesProgress(boolean streaming) throws Exception {
        var events = streaming ? mock(AssistantStreamEvents.class) : null;
        var prepared = prepared("{}");
        var turn = turn(prepared, events);
        var item = new AiChatService.NativeWebSearchItem("更新公告", "https://example.org", "新版", "官网", "", true);
        var trace = new AiChatService.NativeWebSearchTrace(List.of("版本"), List.of(item), 1, 1, "DeepSeek");
        when(chat.supportsNativeWebSearch("model")).thenReturn(true);
        when(chat.streamChatWithOptions(eq("system"), eq(messages), eq("model"), eq(0.3), any(), any(), any()))
                .thenAnswer(invocation -> {
                    AiChatService.StreamChatOptions options = invocation.getArgument(6);
                    assertTrue(options.enableNativeWebSearch());
                    assertEquals("medium", options.thinkingEffort());
                    assertEquals(streaming, options.onNativeWebSearchUpdate() != null);
                    if (streaming) options.onNativeWebSearchUpdate().accept(trace);
                    Consumer<String> output = invocation.getArgument(4);
                    output.accept("已核实");
                    return trace;
                });

        var result = turn.completed(generator.generate(prepared, request(), turn));
        assertEquals("已核实", result.assistantReply());
        assertEquals(1, result.toolExecutions().size());
        var tool = result.toolExecutions().get(0);
        assertEquals("web.search", tool.toolName());
        assertEquals("更新公告", mapper.readTree(tool.toolResultJson()).at("/items/0/title").asText());
        var steps = mapper.readTree(result.reasoningJson()).path("toolSteps");
        assertEquals(1, steps.size());
        assertEquals("SUCCESS", steps.get(0).path("status").asText());
        if (streaming) verify(events).delta("已核实");
        verifyNoInteractions(web);
    }

    @Test
    void unsupportedNativeSearchReplansWithOriginalQuestionAndOnlyPriorHistory() throws Exception {
        var prepared = prepared("{}");
        var turn = turn(prepared, null);
        when(chat.supportsNativeWebSearch("model")).thenReturn(true);
        when(chat.streamChatWithOptions(anyString(), anyList(), eq("model"), eq(0.3), any(), any(), any()))
                .thenThrow(new AiChatService.NativeWebSearchUnsupportedException("unsupported"));
        when(web.planQuery(QUESTION, List.of(previous), "model")).thenReturn("检索词");
        var outcome = new AssistantWebSearchService.WebSearchOutcome("检索词", "test", List.of(), null);
        when(web.search("检索词", QUESTION, "model")).thenReturn(outcome);
        when(web.formatForPrompt(outcome)).thenReturn("没有可靠来源");
        doAnswer(invocation -> {
            Consumer<String> output = invocation.getArgument(4);
            output.accept("无法核实");
            return null;
        }).when(chat).streamChat(eq("system\n\n没有可靠来源"), eq(messages), eq("model"), eq(0.3), any(), any(), eq(true));

        var result = turn.completed(generator.generate(prepared, request(), turn));
        assertEquals("无法核实", result.assistantReply());
        assertEquals("EMPTY", mapper.readTree(result.reasoningJson()).at("/toolSteps/0/status").asText());
        verify(web).search("检索词", QUESTION, "model");
    }

    @Test
    void restrictedTurnNeverContactsEitherSearchProviderEvenWithExplicitWebRequest() throws Exception {
        var prepared = prepared("{\"restrictSearch\":true}");
        var turn = turn(prepared, null);
        var request = request();
        request.setDeepThinking(false);
        doAnswer(invocation -> {
            Consumer<String> output = invocation.getArgument(4);
            output.accept("仅根据资料作答");
            return null;
        }).when(chat).streamChat(eq("system"), eq(messages), eq("model"), eq(0.3), any(), isNull(), eq(false));

        var result = turn.completed(generator.generate(prepared, request, turn));
        assertTrue(mapper.readTree(result.reasoningJson()).path("restrictSearch").asBoolean());
        verify(chat, never()).supportsNativeWebSearch(any());
        verifyNoInteractions(web);
    }

    @Test
    void interruptedTurnRetainsOnlyDeliveredTextAndDoesNotLeakStepsToNextTurn() throws Exception {
        var events = mock(AssistantStreamEvents.class);
        var turn = turn(prepared("{}"), events);
        turn.step(new ToolStepEvent("plan", "plan", "分析", "RUNNING", null, 0));
        turn.appendAnswer("第一段");
        doThrow(new AiStreamAbortedException("closed")).when(events).delta("第二段");
        assertThrows(AiStreamAbortedException.class, () -> turn.appendAnswer("第二段"));

        var stopped = turn.interrupted();
        assertEquals("第一段\n\n（回答已停止）", stopped.assistantReply());
        assertEquals("SKIPPED", mapper.readTree(stopped.reasoningJson()).at("/toolSteps/0/status").asText());
        var next = turn(prepared("{}"), null);
        next.appendAnswer("新回答");
        assertEquals("新回答", next.completeAnswer());
        assertFalse(mapper.readTree(next.completed(next.completeAnswer()).reasoningJson()).has("toolSteps"));
    }

    private AssistantReplyTurn turn(AssistantPreparedResult prepared, AssistantStreamEvents events) {
        var turn = new AssistantReplyTurn(mapper, "model", System.currentTimeMillis(), events);
        turn.prepared(prepared);
        return turn;
    }

    private AssistantPreparedResult prepared(String reasoning) {
        return new AssistantPreparedResult(true, "system", "当前问题", "fallback", reasoning,
                "{}", "model", List.of(), List.of(), messages);
    }

    private AssistantMessageSendRequest request() {
        var request = new AssistantMessageSendRequest();
        request.setContentText(QUESTION);
        request.setWebSearch(true);
        request.setThinkingEffort("medium");
        return request;
    }
}
