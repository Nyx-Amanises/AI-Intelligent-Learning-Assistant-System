package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

/** 从模拟规划响应走到服务端校验，任何被拒绝的计划都不能带出可执行的工具或资料编号。 */
class AssistantPlanPolicyTest {
    private final AiChatService chat = mock(AiChatService.class);
    private final AssistantSession session = new AssistantSession();
    private final AssistantToolPlanner planner;

    AssistantPlanPolicyTest() {
        var config = mock(AiConfigService.class);
        when(config.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, false, "OPENAI_COMPATIBLE", "https://example.com", "/v1/chat/completions",
                "OPENAI_COMPATIBLE", null, null, "test-key", null, "test-model", null));
        var registry = mock(AssistantToolRegistry.class);
        when(registry.listToolNames()).thenReturn(List.of("task.submit_summary", "task.submit_question_generate",
                "material.search", "material.detail", "practice.list", "note.personal", "study_checkin.manage"));
        planner = new AssistantToolPlanner(chat, config, registry, new ObjectMapper());
    }

    private AssistantToolPlan plan(String json) {
        when(chat.chatWithTools(Mockito.anyString(), Mockito.anyList(), Mockito.anyList(), Mockito.anyString(),
                Mockito.anyDouble())).thenReturn(new AiChatService.ToolChatResult(json, List.of(), "stop"));
        return planner.plan(session, "继续", "test-model", null);
    }

    private static void rejected(AssistantToolPlan plan, String reason) {
        assertEquals("ASK_CLARIFICATION", plan.getReplyStrategy());
        assertEquals(reason, plan.getValidationReason());
        assertTrue(plan.isSemantic());
        assertTrue(plan.getToolCalls().isEmpty());
        assertNull(plan.getSelectedMaterialId());
        assertFalse(plan.getClarificationPrompt().isBlank());
    }

    private void candidates() {
        session.setPendingActionType("MATERIAL_SELECTION");
        session.setPendingActionPayloadJson("""
                {"materialCandidates":[{"id":7,"title":"算法"},{"materialId":12,"title":"数据结构"},
                 {"id":21,"materialId":22,"title":"冲突候选"}],"tasks":[{"taskType":"SUMMARY"}]}
                """);
    }

    private void draft() {
        session.setCurrentMaterialId(7L);
        session.setPendingActionType("QUESTION_CONFIG");
        session.setPendingActionPayloadJson("""
                {"materialId":7,"tasks":[{"taskType":"QUESTION_GENERATE","questionCount":10}]}
                """);
    }

    private AssistantToolPlan selection(String id) {
        return plan("""
                {"interactionMode":"MATERIAL_SELECTION","replyStrategy":"EXECUTE_TOOLS",
                 "pendingDecision":"CONTINUE","selectedMaterialId":%s}
                """.formatted(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "\"\"", "true", "1.2", "7.0", "0", "-1", "\"07\"", "9223372036854775808"})
    void invalidIdsCannotFallBackToTextSelection(String id) {
        candidates();
        rejected(selection(id), "INVALID_MATERIAL_ID");
    }

    @Test
    void candidateMustExistInThisSnapshotAndCannotConflictWithTheTitle() {
        candidates();
        assertEquals(7L, selection("7").getSelectedMaterialId());
        assertEquals(12L, selection("\"12\"").getSelectedMaterialId());
        for (String id : List.of("21", "22", "99")) rejected(selection(id), "INVALID_CANDIDATE");
        String response = """
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","pendingDecision":"CONTINUE",
                 "selectedMaterialId":12,"toolCalls":[{"toolName":"task.submit_summary",
                 "arguments":{"materialQuery":"%s","summaryType":"OUTLINE"}}]}
                """;
        var selected = plan(response.formatted("《数据结构》"));
        assertEquals("MATERIAL_SELECTION", selected.getInteractionMode());
        assertEquals(12L, selected.getSelectedMaterialId());
        assertEquals("OUTLINE", selected.getToolCalls().get(0).getArguments().get("summaryType"));
        rejected(plan(response.formatted("算法")), "CONFLICTING_MATERIALS");
        rejected(plan("""
                {"interactionMode":"MATERIAL_SELECTION","replyStrategy":"EXECUTE_TOOLS",
                 "pendingDecision":"INTERRUPT","selectedMaterialId":7}
                """), "INVALID_CANDIDATE");
    }

    @Test
    void redundantIdRequiresAnUnambiguousMatchingBinding() {
        String response = """
                {"interactionMode":"MATERIAL_BROWSE","replyStrategy":"EXECUTE_TOOLS",
                 "selectedMaterialId":7,"toolCalls":[{"toolName":"material.detail"}]}
                """;
        rejected(plan(response), "MATERIAL_MISMATCH");
        session.setCurrentMaterialId(9L);
        rejected(plan(response), "MATERIAL_MISMATCH");
        session.setCurrentMaterialId(7L);
        var ok = plan(response);
        assertEquals("EXECUTE_TOOLS", ok.getReplyStrategy());
        assertNull(ok.getSelectedMaterialId());
        assertNull(ok.getValidationReason());
        session.setCurrentContextType("MATERIALS");
        session.setCurrentMaterialIds("7,9");
        rejected(plan(response), "INVALID_MATERIAL_ID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"singleCount\":0}", "{\"knowledgePoints\":[]}", "{\"defaultChoice\":true}"})
    void draftEditsAreNotLostWhenDecisionIsMissing(String args) {
        draft();
        var edit = plan("""
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","selectedMaterialId":7,
                 "toolCalls":[{"toolName":"task.submit_question_generate","arguments":%s}]}
                """.formatted(args));
        assertEquals("CONTINUE", edit.getPendingDecision());
        assertNull(edit.getSelectedMaterialId());
        assertEquals(1, edit.getToolCalls().get(0).getArguments().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"toolName\":\"task.submit_summary\",\"arguments\":{\"saveAsNote\":false}}",
            "{\"toolName\":\"task.submit_question_generate\",\"arguments\":{}}",
            "{\"toolName\":\"task.submit_question_generate\",\"arguments\":{\"materialQuery\":\"算法\"}}",
            "{\"toolName\":\"note.personal\",\"arguments\":{\"action\":\"SAVE\"}}",
            "{\"toolName\":\"task.submit_question_generate\",\"arguments\":{\"difficultyLevel\":4}},{\"toolName\":\"practice.list\"}"
    })
    void missingDecisionIsNotInferredFromEmptyMismatchedOrMixedCalls(String calls) {
        draft();
        rejected(plan("""
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","toolCalls":[%s]}
                """.formatted(calls)), "INVALID_PENDING_DECISION");
    }

    @Test
    void pendingAndSessionMustReferToTheSameMaterial() {
        draft();
        session.setCurrentMaterialId(9L);
        for (String fields : List.of("", "\"selectedMaterialId\":9,")) {
            rejected(plan("""
                    {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS",%s
                     "toolCalls":[{"toolName":"task.submit_question_generate","arguments":{"difficultyLevel":2}}]}
                    """.formatted(fields)), "MATERIAL_MISMATCH");
        }
    }

    @Test
    void explicitDecisionsCannotTurnIntoEdits() {
        draft();
        for (String decision : List.of("CLARIFY", "CANCEL", "INTERRUPT")) {
            var result = plan("""
                    {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","pendingDecision":"%s",
                     "toolCalls":[{"toolName":"task.submit_question_generate","arguments":{"questionCount":5}}]}
                    """.formatted(decision));
            assertEquals("ASK_CLARIFICATION", result.getReplyStrategy());
            assertTrue(result.getToolCalls().isEmpty());
        }
        var interrupt = plan("""
                {"interactionMode":"PRACTICE_BROWSE","pendingDecision":"INTERRUPT","replyStrategy":"EXECUTE_TOOLS",
                 "toolCalls":[{"toolName":"practice.list"}]}
                """);
        assertEquals("INTERRUPT", interrupt.getPendingDecision());
        assertEquals("practice.list", interrupt.getToolCalls().get(0).getToolName());
    }

    @Test
    void taskCanResolveItsOwnMaterialFromThePendingSnapshotOrItsExplicitQuery() {
        var create = plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","missingSlots":["materialId"],
                 "toolCalls":[{"toolName":"task.submit_summary","arguments":{"materialQuery":"计算机网络"}}]}
                """);
        assertEquals("EXECUTE_TOOLS", create.getReplyStrategy());
        assertTrue(create.getMissingSlots().isEmpty());
        var unspecified = plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","missingSlots":["materialId"],
                 "toolCalls":[{"toolName":"task.submit_summary"}]}
                """);
        assertEquals(List.of("materialId"), unspecified.getMissingSlots());
        draft();
        session.setCurrentMaterialId(null);
        var edit = plan("""
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","missingSlots":["materialId"],
                 "toolCalls":[{"toolName":"task.submit_question_generate","arguments":{"difficultyLevel":4}}]}
                """);
        assertEquals("CONTINUE", edit.getPendingDecision());
        assertTrue(edit.getMissingSlots().isEmpty());
    }

    @Test
    void onlyResolvableSlotsAreRemovedAndExplicitQuestionsRemain() {
        session.setCurrentMaterialId(7L);
        var result = plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS",
                 "missingSlots":["materialId","题型分布","questionCount","指定章节"],
                 "toolCalls":[{"toolName":"task.submit_question_generate"}]}
                """);
        assertEquals(List.of("questionCount", "指定章节"), result.getMissingSlots());
        var ask = plan("""
                {"interactionMode":"CHAT","replyStrategy":"ASK_CLARIFICATION",
                 "missingSlots":["materialId"],"clarificationPrompt":"你是说之前那份资料吗？"}
                """);
        assertEquals("你是说之前那份资料吗？", ask.getClarificationPrompt());
        assertEquals(List.of("materialId"), ask.getMissingSlots());
        var excluded = plan("""
                {"interactionMode":"MATERIAL_BROWSE","replyStrategy":"EXECUTE_TOOLS","excludeMaterials":true,
                 "missingSlots":["materialId"],"toolCalls":[{"toolName":"material.search","arguments":{"queryText":"算法"}}]}
                """);
        assertEquals(List.of("materialId"), excluded.getMissingSlots());
        assertTrue(excluded.getExcludeMaterials());
    }

    @Test
    void lowConfidenceKeepsOnlySafeMetadata() {
        var result = plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","confidence":0.45,
                 "intent":"private","excludeMaterials":true,"toolCalls":[{"toolName":"task.submit_summary"}]}
                """);
        rejected(result, "LOW_CONFIDENCE");
        assertTrue(result.getExcludeMaterials());
        assertEquals(0.45, result.getConfidence());
        assertNull(result.getIntent());
    }

    @Test
    void anUnrecognizedSlotOrTaskFieldCannotBeSilentlyDiscarded() {
        rejected(plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","missingSlots":[{"name":"chapter"}],
                 "toolCalls":[{"toolName":"task.submit_summary"}]}
                """), "INVALID_RESPONSE");
        rejected(plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS",
                 "toolCalls":[{"toolName":"task.submit_summary","arguments":{"questionCount":12}}]}
                """), "INVALID_TASK_ARGUMENTS");
    }

    @Test
    void pendingTaskCannotUseExcludedMaterial() {
        draft();
        var result = plan("""
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","pendingDecision":"CONTINUE",
                 "excludeMaterials":true,"toolCalls":[{"toolName":"task.submit_question_generate","arguments":{"questionCount":12}}]}
                """);
        rejected(result, "MATERIALS_EXCLUDED");
        assertTrue(result.getExcludeMaterials());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"0.98\"", "{}", "-1", "2", "1e400"})
    void invalidConfidenceNeverAuthorizesOperations(String confidence) {
        rejected(plan("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","confidence":%s,
                 "toolCalls":[{"toolName":"task.submit_summary"}]}
                """.formatted(confidence)), "INVALID_CONFIDENCE");
    }

    @Test
    void badArgumentsUnknownDependenciesAndMultipleWritesAreNotTruncated() {
        String request = """
                {"interactionMode":"CHAT","replyStrategy":"EXECUTE_TOOLS","toolCalls":[%s]}
                """;
        rejected(plan(request.formatted("""
                {"toolName":"task.submit_question_generate","arguments":{"questionCount":10,"singleCount":8,"judgeCount":6}}
                """)), "INVALID_TASK_ARGUMENTS");
        rejected(plan(request.formatted("""
                {"toolName":"task.submit_summary","arguments":[]}
                """)), "INVALID_TOOL_ARGUMENTS");
        rejected(plan(request.formatted("""
                {"toolName":"unknown.read"},{"toolName":"task.submit_summary"}
                """)), "UNKNOWN_TOOL");
        rejected(plan(request.formatted("""
                {"toolName":"study_checkin.manage","arguments":{"action":"CHECKIN"}},
                {"toolName":"note.personal","arguments":{"action":"SAVE"}}
                """)), "CONFLICTING_WRITES");
        rejected(plan(request.formatted("""
                {"toolName":"practice.list"},{"toolName":"practice.list"},{"toolName":"practice.list"},
                {"toolName":"practice.list"},{"toolName":"task.submit_summary"}
                """)), "TOO_MANY_TOOLS");
    }
}
