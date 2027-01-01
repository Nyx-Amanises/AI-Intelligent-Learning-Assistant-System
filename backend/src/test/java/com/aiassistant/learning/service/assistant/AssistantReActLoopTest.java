package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiChatService.ToolCallRequest;
import com.aiassistant.learning.service.AiChatService.ToolChatResult;
import com.aiassistant.learning.service.AiChatService.ToolConversationMessage;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AssistantReActLoopTest {

    private final AiChatService aiChatService = mock(AiChatService.class);
    private final AiConfigService aiConfigService = mock(AiConfigService.class);
    private final AssistantModelPolicy modelPolicy = mock(AssistantModelPolicy.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setup() {
        when(aiConfigService.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, false, "OPENAI_COMPATIBLE", "https://api.deepseek.com", "/v1/chat/completions",
                "OPENAI_COMPATIBLE", null, null, "sk-test", null, "deepseek-v4.1-flash", null
        ));
    }

    @Test
    void enforcesStrictReadWritePermissionClassification() {
        assertTrue(AssistantReActLoop.isReadOnlyToolCall("rag.retrieve", Map.of()));
        assertTrue(AssistantReActLoop.isReadOnlyToolCall("material.list", Map.of()));
        assertTrue(AssistantReActLoop.isReadOnlyToolCall("study_resource.recommend", Map.of()));
        assertTrue(AssistantReActLoop.isReadOnlyToolCall("note.personal", Map.of("action", "SEARCH")));
        assertTrue(AssistantReActLoop.isReadOnlyToolCall("study_checkin.manage", Map.of("action", "STATUS")));

        assertFalse(AssistantReActLoop.isReadOnlyToolCall("note.personal", Map.of("action", "SAVE")));
        assertFalse(AssistantReActLoop.isReadOnlyToolCall("study_checkin.manage", Map.of("action", "CHECKIN")));
        assertFalse(AssistantReActLoop.isReadOnlyToolCall("study_resource.action", Map.of("action", "IMPORT")));
        assertFalse(AssistantReActLoop.isReadOnlyToolCall("task.submit_summary", Map.of()));
        assertFalse(AssistantReActLoop.isReadOnlyToolCall("task.submit_question_generate", Map.of()));
        assertFalse(AssistantReActLoop.isReadOnlyToolCall("unknown.dangerous_tool", Map.of()));
    }

    @Test
    void forbiddenMaterialsDoNotBlockIndependentFollowUp() {
        AssistantTool blocked = mock(AssistantTool.class);
        when(blocked.name()).thenReturn("material.list");
        AssistantTool allowed = mock(AssistantTool.class);
        when(allowed.name()).thenReturn("learning_analytics.overview");
        when(allowed.supports(any())).thenReturn(true);
        var now = LocalDateTime.now();
        when(allowed.execute(any())).thenReturn(new AssistantTool.ToolExecutionResult("learning_analytics.overview",
                "SUCCESS", "{}", "{}", "当周统计", null, now, now));
        var registry = new AssistantToolRegistry(List.of(blocked, allowed));
        var loop = new AssistantReActLoop(aiChatService, aiConfigService, registry,
                new AssistantToolExecutionSupport(registry, modelPolicy), objectMapper, true, 4);
        when(aiChatService.chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble()))
                .thenReturn(new ToolChatResult("", List.of(new ToolCallRequest("c2", "material_list", "{}"),
                        new ToolCallRequest("c3", "learning_analytics_overview", "{}")), "tool_calls", null))
                .thenReturn(new ToolChatResult("DONE", List.of(), "stop", null));
        var result = loop.runAutonomousFollowUp(1L, new AssistantSession(), "不查资料，结合练习和统计回答",
                "deepseek-v4.1-flash", AssistantStructuredIntent.builder().excludeMaterials(true).build(),
                List.of(), List.of(new AssistantTool.ToolExecutionResult("practice.list", "SUCCESS",
                        "{}", "{}", "练习", null, now, now)), null);
        assertEquals(List.of("practice.list", allowed.name()), result.executions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        verify(blocked, org.mockito.Mockito.never()).execute(any());
    }

    @Test
    void executesMultiRoundAutonomousParameterRewritingAndStopsWhenDone() {
        List<String> recordedQueries = new ArrayList<>();
        AssistantTool resourceTool = new AssistantTool() {
            @Override public String name() { return "study_resource.recommend"; }
            @Override public boolean supports(ToolContext context) { return true; }
            @Override public ToolExecutionResult execute(ToolContext context) {
                recordedQueries.add(context.userMessage());
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(name(), "SUCCESS",
                        "{\"keyword\":\"" + context.userMessage() + "\"}",
                        "{\"resources\":[{\"id\":11,\"title\":\"操作系统导论\"}]}",
                        "找到 1 份操作系统教材", null, now, now);
            }
        };
        AssistantTool analyticsTool = new AssistantTool() {
            @Override public String name() { return "learning_analytics.overview"; }
            @Override public boolean supports(ToolContext context) { return true; }
            @Override public ToolExecutionResult execute(ToolContext context) {
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(name(), "SUCCESS", "{}",
                        "{\"weakKnowledgePoints\":[{\"knowledgePoint\":\"进程调度\"}]}",
                        "薄弱知识点：进程调度", null, now, now);
            }
        };

        AssistantToolRegistry registry = new AssistantToolRegistry(List.of(resourceTool, analyticsTool));
        AssistantToolExecutionSupport support = new AssistantToolExecutionSupport(registry, modelPolicy);
        AssistantReActLoop loop = new AssistantReActLoop(aiChatService, aiConfigService, registry, support, objectMapper, true, 4);

        when(aiChatService.chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble()))
                .thenReturn(new ToolChatResult("", List.of(new ToolCallRequest("c2", "study_resource_recommend",
                        "{\"keyword\":\"操作系统\",\"subject\":\"计算机\"}")), "tool_calls", "需要改写关键词查询公共资源"))
                .thenReturn(new ToolChatResult("", List.of(new ToolCallRequest("c3", "learning_analytics_overview", "{}")),
                        "tool_calls", null))
                .thenReturn(new ToolChatResult("DONE", List.of(), "stop", null));

        LocalDateTime now = LocalDateTime.now();
        List<AssistantTool.ToolExecutionResult> initial = List.of(new AssistantTool.ToolExecutionResult(
                "material.list", "SUCCESS", "{\"keyword\":\"OS复习讲义\"}", "{\"total\":0,\"records\":[]}",
                "未找到匹配资料", null, now, now));

        List<AssistantAgentOrchestrator.ToolStepEvent> steps = new ArrayList<>();
        AssistantReActLoop.ReActResult result = loop.runAutonomousFollowUp(
                1L, new AssistantSession(), "帮我找 OS 复习讲义并结合薄弱点推荐", "deepseek-v4.1-flash",
                AssistantStructuredIntent.empty(), List.of(), initial, steps::add);

        assertTrue(result.ran());
        assertEquals(3, result.executions().size());
        assertEquals(3, result.toolRounds());
        assertEquals(List.of("操作系统"), recordedQueries);
        assertTrue(steps.stream().anyMatch(s -> "study_resource.recommend".equals(s.toolName()) && s.round() == 2));
        assertTrue(steps.stream().anyMatch(s -> "learning_analytics.overview".equals(s.toolName()) && s.round() == 3));
        verify(aiChatService, times(3)).chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble());
    }

    @Test
    void blocksWriteToolInsideReActLoopAndReturnsConfirmationRequired() {
        AtomicInteger checkinExecutions = new AtomicInteger(0);
        AssistantTool checkinTool = new AssistantTool() {
            @Override public String name() { return "study_checkin.manage"; }
            @Override public boolean supports(ToolContext context) { return true; }
            @Override public ToolExecutionResult execute(ToolContext context) {
                checkinExecutions.incrementAndGet();
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(name(), "SUCCESS", "{}", "{}", "已打卡", null, now, now);
            }
        };
        AssistantToolRegistry registry = new AssistantToolRegistry(List.of(checkinTool));
        AssistantToolExecutionSupport support = new AssistantToolExecutionSupport(registry, modelPolicy);
        AssistantReActLoop loop = new AssistantReActLoop(aiChatService, aiConfigService, registry, support, objectMapper, true, 4);

        when(aiChatService.chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble()))
                .thenReturn(new ToolChatResult("", List.of(
                        new ToolCallRequest("cw", "study_checkin_manage", "{\"action\":\"CHECKIN\"}")
                ), "tool_calls", null))
                .thenReturn(new ToolChatResult("DONE", List.of(), "stop", null));

        LocalDateTime now = LocalDateTime.now();
        List<AssistantTool.ToolExecutionResult> initial = List.of(new AssistantTool.ToolExecutionResult(
                "learning_analytics.overview", "SUCCESS", "{}", "{\"studyMinutes\":30}", "已学习30分钟", null, now, now));

        List<AssistantAgentOrchestrator.ToolStepEvent> steps = new ArrayList<>();
        AssistantReActLoop.ReActResult result = loop.runAutonomousFollowUp(
                1L, new AssistantSession(), "看看我今天学习并帮我打卡", "deepseek-v4.1-flash",
                AssistantStructuredIntent.empty(), List.of(), initial, steps::add);

        assertTrue(result.ran());
        assertEquals(0, checkinExecutions.get());
        assertEquals(1, result.executions().size());
        assertTrue(steps.stream().anyMatch(s -> "study_checkin.manage".equals(s.toolName()) && "WAITING".equals(s.status())));
        assertEquals("WRITE_BLOCKED", result.planEntries().get(0).get("permission"));
    }

    @Test
    void respectsMaxRoundsCapAndSkipsDuplicateArguments() {
        AtomicInteger calls = new AtomicInteger(0);
        AssistantTool searchTool = new AssistantTool() {
            @Override public String name() { return "material.list"; }
            @Override public boolean supports(ToolContext context) { return true; }
            @Override public ToolExecutionResult execute(ToolContext context) {
                int n = calls.incrementAndGet();
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(name(), "SUCCESS", "{}", "{\"total\":0,\"records\":[]}",
                        "查询#" + n, null, now, now);
            }
        };
        AssistantToolRegistry registry = new AssistantToolRegistry(List.of(searchTool));
        AssistantToolExecutionSupport support = new AssistantToolExecutionSupport(registry, modelPolicy);
        AssistantReActLoop loop = new AssistantReActLoop(aiChatService, aiConfigService, registry, support, objectMapper, true, 3);

        when(aiChatService.chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble()))
                .thenReturn(new ToolChatResult("", List.of(
                        new ToolCallRequest("r2a", "material_list", "{\"keyword\":\"k1\"}"),
                        new ToolCallRequest("r2b", "material_list", "{\"keyword\":\"k1\"}")
                ), "tool_calls"))
                .thenReturn(new ToolChatResult("", List.of(
                        new ToolCallRequest("r3", "material_list", "{\"keyword\":\"k2\"}")
                ), "tool_calls"))
                .thenReturn(new ToolChatResult("", List.of(
                        new ToolCallRequest("r4", "material_list", "{\"keyword\":\"k3\"}")
                ), "tool_calls"));

        LocalDateTime now = LocalDateTime.now();
        List<AssistantTool.ToolExecutionResult> initial = List.of(new AssistantTool.ToolExecutionResult(
                "rag.retrieve", "SUCCESS", "{}", "{\"evidenceLevel\":\"NONE\",\"citations\":[]}", "无命中", null, now, now));

        AssistantReActLoop.ReActResult result = loop.runAutonomousFollowUp(
                1L, new AssistantSession(), "找资料", "deepseek-v4.1-flash",
                AssistantStructuredIntent.empty(), List.of(), initial, null);

        assertTrue(result.ran());
        assertEquals(3, result.toolRounds());
        // k1 去重后只执行 1 次，k2 执行 1 次，maxRounds=3 阻断 k3
        assertEquals(2, calls.get());
        verify(aiChatService, times(2)).chatWithToolConversation(anyList(), anyList(), eq("deepseek-v4.1-flash"), anyDouble());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ToolConversationMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(aiChatService, times(2)).chatWithToolConversation(captor.capture(), anyList(), any(), any());
        assertTrue(captor.getAllValues().get(1).stream()
                .anyMatch(m -> "tool".equals(m.role()) && m.content().contains("DUPLICATE_SKIPPED")));
    }
}
