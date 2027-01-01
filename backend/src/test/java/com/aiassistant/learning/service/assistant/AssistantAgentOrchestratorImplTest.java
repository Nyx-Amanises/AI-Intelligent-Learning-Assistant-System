package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AssistantMemoryService;
import com.aiassistant.learning.service.QuestionSetService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.assistant.tool.MaterialChapterOutlineAssistantTool;
import com.aiassistant.learning.service.assistant.tool.MaterialSearchAssistantTool;
import com.aiassistant.learning.service.assistant.tool.QuestionGenerateTaskAssistantTool;
import com.aiassistant.learning.service.assistant.tool.SummaryTaskAssistantTool;
import com.aiassistant.learning.vo.material.MaterialPageVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

/**
 * AssistantAgentOrchestratorImpl 的单元测试。
 *
 * <p>编排器是智能助手的“大脑入口”：它决定当前消息要不要查资料、要不要创建任务、是否需要追问用户。</p>
 */
class AssistantAgentOrchestratorImplTest {

    /** 模拟长期记忆服务。 */
    private final AssistantMemoryService assistantMemoryService = Mockito.mock(AssistantMemoryService.class);
    /** 模拟 AI 配置服务，提供测试用模型配置。 */
    private final AiConfigService aiConfigService = Mockito.mock(AiConfigService.class);
    /** 模拟 AI 聊天服务，避免真实调用模型。 */
    private final AiChatService aiChatService = Mockito.mock(AiChatService.class);
    /** 模拟学习资料服务（供真实的资料搜索工具使用）。 */
    private final StudyMaterialService studyMaterialService = Mockito.mock(StudyMaterialService.class);
    /** 模拟题集服务。 */
    private final QuestionSetService questionSetService = Mockito.mock(QuestionSetService.class);
    /** 模拟结构化意图抽取器。 */
    private final AssistantStructuredIntentExtractor structuredIntentExtractor = Mockito.mock(AssistantStructuredIntentExtractor.class);
    /** 模拟工具规划器。 */
    private AssistantToolPlanner toolPlanner = Mockito.mock(AssistantToolPlanner.class);
    /** 模拟 pending 状态决策器。 */
    private final AssistantPendingDecisionPlanner pendingDecisionPlanner = Mockito.mock(AssistantPendingDecisionPlanner.class);
    /** 模拟章节目录工具。 */
    private final MaterialChapterOutlineAssistantTool materialChapterOutlineAssistantTool = Mockito.mock(MaterialChapterOutlineAssistantTool.class);
    /** 模拟总结任务工具。 */
    private final SummaryTaskAssistantTool summaryTaskAssistantTool = Mockito.mock(SummaryTaskAssistantTool.class);
    /** 模拟出题任务工具。 */
    private final QuestionGenerateTaskAssistantTool questionGenerateTaskAssistantTool = Mockito.mock(QuestionGenerateTaskAssistantTool.class);
    private final AssistantActionService actionService = Mockito.mock(AssistantActionService.class);
    /** JSON 工具，用于构造和解析 pendingActionPayload。 */
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 真实的任务意图解析器，用来覆盖规则解析逻辑。 */
    private final AssistantTaskIntentParser taskIntentParser = new AssistantTaskIntentParser();

    /**
     * 每个测试默认不返回相关记忆，并配置一个可用的测试模型。
     */
    AssistantAgentOrchestratorImplTest() {
        when(actionService.createPreview(Mockito.anyLong(), Mockito.any(), Mockito.anyLong(), Mockito.anyList()))
                .thenAnswer(inv -> {
                    AssistantSession session = inv.getArgument(1);
                    session.setPendingActionType("ACTION_CONFIRMATION");
                    return com.aiassistant.learning.vo.assistant.AssistantActionVO.builder().actionId("preview-test")
                            .status("PENDING").tasks(inv.getArgument(3)).build();
                });
        when(assistantMemoryService.findRelevantMemories(Mockito.anyLong(), Mockito.any(), Mockito.anyString(), Mockito.anyInt()))
                .thenReturn(List.of());
        when(aiConfigService.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true,
                false,
                "OPENAI_COMPATIBLE",
                "https://example.com",
                "/v1/chat/completions",
                "OPENAI_COMPATIBLE",
                null,
                null,
                "test-key",
                null,
                "gpt-test",
                null
        ));
    }

    @ParameterizedTest
    @ValueSource(strings = {"用三句话解释什么是时间复杂度 O(n log n)", "什么是时间复杂度？", "用简单的例子讲讲递归", "什么是二分查找？", "请解释什么是二分查找"})
    void unboundKnowledgeQuestionsDoNotNeedToSelectAMaterial(String question) {
        var search = new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeRagTool())), search);
        var session = new AssistantSession();
        when(structuredIntentExtractor.extract(question, "gpt-test")).thenReturn(
                AssistantStructuredIntent.builder().interactionMode("STUDY_QA").build());

        var prepared = orchestrator.prepare(1L, session, question, "gpt-test");

        assertTrue(prepared.toolExecutions().isEmpty(), prepared.fallbackReply());
        assertTrue(prepared.useModel());
        assertTrue(prepared.reasoningJson().contains("\"interactionMode\":\"CHAT\""));
        assertTrue(prepared.userPrompt().contains(question));
        assertNull(session.getPendingActionType());
        verifyNoInteractions(studyMaterialService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"三句话", "时间复杂度"})
    void aPlannedSearchCannotTurnAFormatOrConceptIntoAMaterialName(String keyword) {
        var session = new AssistantSession();
        var search = new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeSuccessTool("material.list", "资料列表"))), search);
        String question = "用三句话解释什么是时间复杂度 O(n log n)";
        when(toolPlanner.plan(session, question, "gpt-test", null)).thenReturn(searchPlan("STUDY_QA", keyword));
        var prepared = orchestrator.prepare(1L, session, question, "gpt-test");
        assertTrue(prepared.toolExecutions().isEmpty(), prepared.fallbackReply());
        assertTrue(prepared.useModel());
        verifyNoInteractions(studyMaterialService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"用三句话解释什么是时间复杂度 O(n log n)，请直接用你的知识回答，不需要搜索资料",
            "不要查资料，解释一下什么是哈希表", "直接用你自己的知识回答，什么是二分查找？"})
    void explicitOptOutOverridesBoundMaterialsAndPlannerWithoutUnbinding(String question) {
        var search = new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeRagTool(), fakeSuccessTool("material.list", "资料列表"))), search);
        var group = new AssistantSession();
        group.setCurrentContextType("MATERIALS");
        group.setCurrentMaterialIds("7,12");
        var single = materialSession(7L);
        for (var session : List.of(single, group, new AssistantSession())) {
            when(toolPlanner.plan(session, question, "gpt-test", null)).thenReturn(searchPlan("MATERIAL_BROWSE", "三句话"));
            var prepared = orchestrator.prepare(1L, session, question, "gpt-test");
            assertTrue(prepared.toolExecutions().isEmpty(), prepared.fallbackReply());
            assertTrue(prepared.useModel());
            assertTrue(prepared.reasoningJson().contains("\"interactionMode\":\"CHAT\""));
            assertFalse(prepared.userPrompt().contains("请区分各份附件"));
        }
        assertEquals(7L, single.getCurrentMaterialId());
        assertEquals(List.of(7L, 12L), group.boundMaterialIds());
        verifyNoInteractions(studyMaterialService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDY_QA", "CHAPTER_BROWSE", "MATERIAL_BROWSE"})
    void chapterQuestionStaysWithTheBoundBookDespiteWrongPlanner(String mode) {
        var search = new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeRagTool(),
                fakeSuccessTool("material.detail", "全书介绍"), fakeSuccessTool("material.list", "资料列表"))), search);
        var session = materialSession(88L);
        String question = "这本书第一章主要讲什么？";
        when(toolPlanner.plan(session, question, "gpt-test", null)).thenReturn(searchPlan(mode, "当前资料"));

        var prepared = orchestrator.prepare(1L, session, question, "gpt-test");

        assertEquals(List.of("rag.retrieve"), prepared.toolExecutions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertTrue(prepared.toolExecutions().get(0).toolArgsJson().contains("\"materialId\":88"));
        assertTrue(prepared.userPrompt().contains(question));
        assertTrue(prepared.useModel());
        assertEquals(88L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
        verifyNoInteractions(studyMaterialService);
    }

    @Test
    void emptyChapterDoesNotPromptAnotherSearchOrAnUngroundedAnswer() {
        var rag = Mockito.mock(AssistantTool.class);
        when(rag.name()).thenReturn("rag.retrieve");
        when(rag.supports(Mockito.any())).thenReturn(true);
        LocalDateTime now = LocalDateTime.now();
        when(rag.execute(Mockito.any())).thenReturn(new AssistantTool.ToolExecutionResult("rag.retrieve", "SUCCESS",
                "{}", "{\"evidenceLevel\":\"NONE\",\"citations\":[]}", "没有片段", null, now, now));
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(rag, fakeSuccessTool(
                "study_resource.recommend", "新教材"))), Mockito.mock(MaterialSearchAssistantTool.class));
        var prepared = orchestrator.prepare(1L, materialSession(88L), "这本书第九十章讲了什么？", "gpt-test");
        assertFalse(prepared.useModel());
        assertTrue(prepared.fallbackReply().contains("正文"));
        assertEquals(1, prepared.toolExecutions().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"根据《算法导论》用三句话解释时间复杂度", "“算法导论”第一章主要讲什么？", "\"算法导论\"的第 1 章讲了什么？", "「算法导论」第一章主要讲什么？"})
    void namedMaterialStillOverridesTheBindingAndAPronounWithoutABindingStillNeedsClarification(String question) {
        var search = new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeRagTool())), search);
        var session = materialSession(7L);
        when(studyMaterialService.searchAssistantMaterials(1L, "算法导论", 5)).thenReturn(List.of(material(88L, "算法导论")));
        when(toolPlanner.plan(session, question, "gpt-test", null)).thenReturn(searchPlan("STUDY_QA", "当前资料"));
        var prepared = orchestrator.prepare(1L, session, question, "gpt-test");
        assertEquals(List.of("material.search", "rag.retrieve"), prepared.toolExecutions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertEquals(88L, session.getCurrentMaterialId());
        var unbound = orchestrator.prepare(1L, new AssistantSession(), "这本书第一章主要讲什么？", "gpt-test");
        assertFalse(unbound.useModel());
        assertEquals("WAITING", unbound.toolExecutions().get(0).status());
    }

    private AssistantToolPlan searchPlan(String mode, String keyword) {
        return AssistantToolPlan.builder().planned(true).interactionMode(mode).replyStrategy("EXECUTE_TOOLS")
                .toolCalls(List.of(AssistantToolPlan.ToolCall.builder().toolName("material.search")
                                .arguments(Map.of("queryText", keyword)).build(),
                        AssistantToolPlan.ToolCall.builder().toolName("material.list")
                                .arguments(Map.of("keyword", keyword)).build())).build();
    }

    @Test
    void unavailableGroupRetrievalFailsTheTurnWithoutFallback() {
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of()), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = new AssistantSession();
        session.setCurrentContextType("MATERIALS");
        session.setCurrentMaterialIds("7,12");
        org.junit.jupiter.api.Assertions.assertThrows(com.aiassistant.learning.common.exception.BusinessException.class,
                () -> orchestrator.prepare(1L, session, "请比较", "gpt-test"));
        verifyNoInteractions(structuredIntentExtractor);
    }

    @Test
    void multiAttachmentQuestionsStayInScopeAndRunOneRetrieval() {
        var search = Mockito.mock(MaterialSearchAssistantTool.class);
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(fakeRagTool())), search);
        AssistantSession session = new AssistantSession();
        session.setCurrentContextType("MATERIALS");
        session.setCurrentMaterialIds("7,12");
        for (String question : List.of("请比较上传的两本书", "它们的差异是什么？")) {
            var prepared = orchestrator.prepare(1L, session, question, "gpt-test");
            assertTrue(prepared.useModel());
            assertEquals(1, prepared.toolExecutions().size());
            assertEquals("rag.retrieve", prepared.toolExecutions().get(0).toolName());
            assertEquals(List.of(7L, 12L), session.boundMaterialIds());
        }
        verifyNoInteractions(search, structuredIntentExtractor);
    }

    /**
     * 验证“带我学习资料”应被当成资料问答，而不是误创建总结任务。
     */
    @Test
    void shouldTreatLearningRequestAsStudyQaInsteadOfCreatingSummaryTask() {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(7L);
        String userMessage = "你能带我学习一下Java核心知识全面梳理这个资料里面的知识吗";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("STUDY_QA")
                .requestedTaskTypes(List.of("SUMMARY"))
                .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(0).toolName());
        verifyNoInteractions(summaryTaskAssistantTool);
        verifyNoInteractions(questionGenerateTaskAssistantTool);
    }

    /**
     * 验证用户问“核心要点”时，即使 planner 误判为总结任务，也会回到资料问答流程。
     */
    @Test
    void shouldTreatCoreKnowledgeRequestAsStudyQaEvenWhenPlannerSuggestsSummaryTask() {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(7L);
        String userMessage = "整理全量的核心要点";
        when(toolPlanner.plan(Mockito.any(), eq(userMessage), eq("gpt-test"), Mockito.any()))
                .thenReturn(AssistantToolPlan.builder()
                        .planned(true)
                        .interactionMode("TASK_CREATE")
                        .replyStrategy("EXECUTE_TOOLS")
                        .toolCalls(List.of(AssistantToolPlan.ToolCall.builder()
                                .toolName("task.submit_summary")
                                .arguments(Map.of())
                                .reason("模型误判为总结任务")
                                .build()))
                        .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(0).toolName());
        verifyNoInteractions(summaryTaskAssistantTool);
        verifyNoInteractions(questionGenerateTaskAssistantTool);
    }

    /**
     * 验证普通打招呼不会触发资料检索。
     */
    @Test
    void shouldNotRetrieveMaterialWhenUserIsJustGreeting() {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(7L);
        String userMessage = "你好";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("CHAT")
                .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertTrue(preparedResult.useModel());
        assertTrue(preparedResult.toolExecutions().isEmpty());
    }

    /**
     * 验证资料问答遇到多份同名资料时，会让用户选择具体资料。
     */
    @Test
    void shouldRequireClarificationForDuplicateMaterialDuringStudyQa() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = new MaterialSearchAssistantTool(
                studyMaterialService,
                taskIntentParser,
                objectMapper
        );
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        String userMessage = "你能带我学习一下Java核心知识全面梳理这个资料里面的知识吗";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("STUDY_QA")
                .materialQuery("Java核心知识全面梳理")
                .build());
        when(studyMaterialService.searchAssistantMaterials(1L, "Java核心知识全面梳理", 5))
                .thenReturn(List.of(
                        material(7L, "Java核心知识全面梳理"),
                        material(6L, "Java核心知识全面梳理")
                ));

        AssistantSession session = new AssistantSession();
        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertFalse(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("material.search", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        AssistantPendingActionPayload payload = objectMapper.readValue(
                session.getPendingActionPayloadJson(),
                AssistantPendingActionPayload.class
        );
        assertEquals("STUDY_QA", payload.getFollowUpActionType());
        assertEquals(userMessage, payload.getFollowUpUserMessage());
    }

    /**
     * 验证用户选择资料候选后，助手能继续之前的资料问答。
     */
    @Test
    void shouldContinueStudyQaAfterUserSelectsMaterialCandidate() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = new AssistantSession();
        session.setPendingActionType("MATERIAL_SELECTION");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .promptText("请选择资料")
                .materialQuery("Java核心知识全面梳理")
                .followUpActionType("STUDY_QA")
                .followUpUserMessage("你能带我学习一下Java核心知识全面梳理这个资料里面的知识吗")
                .materialCandidates(List.of(
                        AssistantMaterialCandidate.builder().id(7L).title("Java核心知识全面梳理").build(),
                        AssistantMaterialCandidate.builder().id(6L).title("Java核心知识全面梳理").build()
                ))
                .build()));
        when(structuredIntentExtractor.extract("7", "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("MATERIAL_SELECTION")
                .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, "7", "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(2, preparedResult.toolExecutions().size());
        assertEquals("material.select", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(1).toolName());
        assertEquals(7L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
    }

    /**
     * 验证用户用自然语言选择资料时，结构化意图也能帮助完成候选选择。
     */
    @Test
    void shouldContinueStudyQaAfterUserSelectsMaterialCandidateViaStructuredIntent() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = new AssistantSession();
        session.setPendingActionType("MATERIAL_SELECTION");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .promptText("请选择资料")
                .materialQuery("Java")
                .followUpActionType("STUDY_QA")
                .followUpUserMessage("带我学习 Java 核心知识全面梳理里的知识")
                .materialCandidates(List.of(
                        AssistantMaterialCandidate.builder().id(7L).title("Java核心知识全面梳理").build(),
                        AssistantMaterialCandidate.builder().id(8L).title("Docker入门").build()
                ))
                .build()));
        String userMessage = "就学 Java 那份吧";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("MATERIAL_SELECTION")
                .materialQuery("Java核心知识全面梳理")
                .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(2, preparedResult.toolExecutions().size());
        assertEquals("material.select", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(1).toolName());
        assertEquals(7L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
    }

    /**
     * 验证完成资料选择后，会继续回答原始知识问题，而不是只停在选择动作。
     */
    @Test
    void shouldContinueOriginalKnowledgeQuestionAfterMaterialSelection() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool(), fakeSuccessTool("material.detail", "资料详情"))),
                materialSearchAssistantTool
        );

        AssistantSession session = new AssistantSession();
        session.setPendingActionType("MATERIAL_SELECTION");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .promptText("请选择资料")
                .materialQuery("Java核心知识全面梳理")
                .followUpActionType("STUDY_QA")
                .followUpUserMessage("在Java核心知识全面梳理这份资料中有哪些重要的，核心的知识点？")
                .materialCandidates(List.of(
                        AssistantMaterialCandidate.builder().id(7L).title("Java核心知识全面梳理").build(),
                        AssistantMaterialCandidate.builder().id(6L).title("Java核心知识全面梳理").build()
                ))
                .build()));
        when(structuredIntentExtractor.extract("7", "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("MATERIAL_SELECTION")
                .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, "7", "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(2, preparedResult.toolExecutions().size());
        assertEquals("material.select", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(1).toolName());
        assertEquals(7L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
    }

    /**
     * 验证等待题型配置时，结构化意图可以直接补齐出题数量并提交任务。
     */
    @Test
    void shouldUseStructuredIntentForPendingQuestionConfigReply() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(7L);
        session.setPendingActionType("QUESTION_CONFIG");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .materialId(7L)
                .promptText("题型数量我还需要你确认一下。")
                .tasks(List.of(AssistantPlannedTask.builder()
                        .taskType("QUESTION_GENERATE")
                        .questionCount(5)
                        .singleCount(3)
                        .judgeCount(1)
                        .shortAnswerCount(1)
                        .difficultyLevel(3)
                        .knowledgePoints(List.of("事务", "索引"))
                        .requiresQuestionTypeConfirmation(true)
                        .build()))
                .build()));
        AssistantAgentOrchestrator.AssistantPreparedResult scopeReply =
                orchestrator.prepare(1L, session, "知识点：HashMap", "gpt-test");
        assertFalse(scopeReply.useModel());
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
        AssistantPendingActionPayload updatedPayload = objectMapper.readValue(
                session.getPendingActionPayloadJson(), AssistantPendingActionPayload.class);
        assertEquals(List.of("HashMap"), updatedPayload.getTasks().get(0).getKnowledgePoints());

        String userMessage = "十个，全部做成选择";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("TASK_CONFIG_REPLY")
                .questionConfigReply(true)
                .questionCount(10)
                .exclusiveQuestionType("SINGLE")
                .build());
        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        ArgumentCaptor<List<AssistantPlannedTask>> previewCaptor = ArgumentCaptor.forClass(List.class);
        verify(actionService).createPreview(eq(1L), eq(session), eq(7L), previewCaptor.capture());
        AssistantPlannedTask preview = previewCaptor.getValue().get(0);
        assertEquals(10, preview.getQuestionCount());
        assertEquals(10, preview.getSingleCount());
        assertEquals(0, preview.getJudgeCount());
        assertEquals(0, preview.getShortAnswerCount());
        assertEquals(List.of("HashMap"), preview.getKnowledgePoints());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
        assertEquals("WAITING", preparedResult.toolExecutions().get(0).status());
        verifyNoInteractions(questionGenerateTaskAssistantTool);
    }

    /**
     * 验证任务请求缺少明确资料时，资料消歧优先于 planner 的普通追问。
     */
    @Test
    void shouldPreferTaskWorkflowOverPlannerClarificationWhenMaterialMustBeDisambiguated() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = new MaterialSearchAssistantTool(
                studyMaterialService,
                taskIntentParser,
                objectMapper
        );
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        String userMessage = "帮我用Java核心知识全面梳理出一套题";
        when(toolPlanner.plan(Mockito.any(), eq(userMessage), eq("gpt-test"), Mockito.any()))
                .thenReturn(AssistantToolPlan.builder()
                        .planned(true)
                        .interactionMode("TASK_CREATE")
                        .replyStrategy("ASK_CLARIFICATION")
                        .missingSlots(List.of("questionCount", "questionDistribution"))
                        .clarificationPrompt("请问你需要生成多少道题目？")
                        .toolCalls(List.of(AssistantToolPlan.ToolCall.builder()
                                .toolName("task.submit_question_generate")
                                .arguments(Map.of("materialQuery", "Java核心知识全面梳理"))
                                .reason("用户要基于 Java 资料出题")
                                .build()))
                        .build());
        when(studyMaterialService.searchAssistantMaterials(1L, "Java核心知识全面梳理", 5))
                .thenReturn(List.of(
                        material(7L, "Java核心知识全面梳理"),
                        material(6L, "Java核心知识全面梳理")
                ));

        AssistantSession session = new AssistantSession();
        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertFalse(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("material.search", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        assertTrue(preparedResult.fallbackReply().contains("#7"));
        assertTrue(preparedResult.fallbackReply().contains("#6"));
        AssistantPendingActionPayload payload = objectMapper.readValue(
                session.getPendingActionPayloadJson(),
                AssistantPendingActionPayload.class
        );
        assertEquals(1, payload.getTasks().size());
        assertEquals("QUESTION_GENERATE", payload.getTasks().get(0).getTaskType());
        assertTrue(Boolean.TRUE.equals(payload.getTasks().get(0).getRequiresQuestionTypeConfirmation()));
    }

    /**
     * 验证等待题型配置时，如果用户补充资料名但仍有重名资料，不会擅自猜测资料 ID。
     */
    @Test
    void shouldResolveMaterialTitleWhileWaitingForQuestionConfigWithoutGuessingMaterialId() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = new MaterialSearchAssistantTool(
                studyMaterialService,
                taskIntentParser,
                objectMapper
        );
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = new AssistantSession();
        session.setPendingActionType("QUESTION_CONFIG");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .promptText("题型数量我还需要你确认一下。")
                .tasks(List.of(AssistantPlannedTask.builder()
                        .taskType("QUESTION_GENERATE")
                        .questionCount(10)
                        .singleCount(5)
                        .judgeCount(3)
                        .shortAnswerCount(2)
                        .difficultyLevel(3)
                        .requiresQuestionTypeConfirmation(false)
                        .build()))
                .build()));
        String userMessage = "《Java核心知识全面梳理》呀";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("MATERIAL_SELECTION")
                .materialQuery("Java核心知识全面梳理")
                .build());
        when(studyMaterialService.searchAssistantMaterials(1L, "Java核心知识全面梳理", 5))
                .thenReturn(List.of(
                        material(7L, "Java核心知识全面梳理"),
                        material(6L, "Java核心知识全面梳理")
                ));

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertFalse(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("material.search", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        AssistantPendingActionPayload payload = objectMapper.readValue(
                session.getPendingActionPayloadJson(),
                AssistantPendingActionPayload.class
        );
        assertEquals(2, payload.getMaterialCandidates().size());
        assertEquals(1, payload.getTasks().size());
        assertNull(session.getCurrentMaterialId());
    }

    /**
     * 验证等待出题配置时，用户切换到另一份资料出题会打断旧 pending 并重新进入新任务流程。
     */
    @Test
    void shouldInterruptPendingQuestionConfigWhenUserStartsQuestionTaskForAnotherMaterial() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = new MaterialSearchAssistantTool(
                studyMaterialService,
                taskIntentParser,
                objectMapper
        );
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(8L);
        session.setPendingActionType("QUESTION_CONFIG");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(AssistantPendingActionPayload.builder()
                .promptText("题型数量我还需要你确认一下。")
                .materialId(8L)
                .tasks(List.of(AssistantPlannedTask.builder()
                        .taskType("QUESTION_GENERATE")
                        .questionCount(1)
                        .singleCount(1)
                        .judgeCount(0)
                        .shortAnswerCount(0)
                        .difficultyLevel(3)
                        .requiresQuestionTypeConfirmation(true)
                        .build()))
                .build()));
        String userMessage = "根据普通高中教科书·生物学必修1分子与细胞这份资料出一套题";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("TASK_CREATE")
                .requestedTaskTypes(List.of("QUESTION_GENERATE"))
                .materialQuery("普通高中教科书·生物学必修1分子与细胞")
                .build());
        when(studyMaterialService.searchAssistantMaterials(1L, "普通高中教科书·生物学必修1分子与细胞", 5))
                .thenReturn(List.of(material(9L, "普通高中教科书·生物学必修1 分子与细胞")));

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test");

        assertFalse(preparedResult.useModel());
        assertEquals(2, preparedResult.toolExecutions().size());
        assertEquals("material.search", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("task.submit_question_generate", preparedResult.toolExecutions().get(1).toolName());
        assertEquals(9L, session.getCurrentMaterialId());
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
        AssistantPendingActionPayload payload = objectMapper.readValue(
                session.getPendingActionPayloadJson(),
                AssistantPendingActionPayload.class
        );
        assertEquals(9L, payload.getMaterialId());
        assertEquals(5, payload.getTasks().get(0).getQuestionCount());
        assertEquals(3, payload.getTasks().get(0).getSingleCount());
        assertEquals(1, payload.getTasks().get(0).getJudgeCount());
        assertEquals(1, payload.getTasks().get(0).getShortAnswerCount());
        verifyNoInteractions(questionGenerateTaskAssistantTool);
    }

    /**
     * 验证 planner 已经给出可执行工具计划时，编排器会优先执行 planner 的结果。
     */
    @Test
    void shouldExecutePlannerProvidedToolPlanBeforeRuleFallback() {
        AssistantTool materialListTool = fakeSuccessTool("material.list", "我先帮你列出当前资料。");
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(materialListTool)),
                materialSearchAssistantTool
        );

        String userMessage = "查一下已经向量化的资料";
        when(toolPlanner.plan(Mockito.any(), eq(userMessage), eq("gpt-test"), Mockito.any()))
                .thenReturn(AssistantToolPlan.builder()
                        .planned(true)
                        .interactionMode("MATERIAL_BROWSE")
                        .replyStrategy("EXECUTE_TOOLS")
                        .toolCalls(List.of(AssistantToolPlan.ToolCall.builder()
                                .toolName("material.list")
                                .reason("用户要查看已向量化资料")
                                .arguments(Map.of("embeddingReadyOnly", true))
                                .build()))
                        .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, new AssistantSession(), userMessage, "gpt-test");

        assertTrue(preparedResult.useModel());
        assertEquals(1, preparedResult.toolExecutions().size());
        assertEquals("material.list", preparedResult.toolExecutions().get(0).toolName());
        assertTrue(preparedResult.toolPlanJson().contains("planner"));
        verifyNoInteractions(structuredIntentExtractor);
    }

    /**
     * 验证用户只说“帮我出一套题”时，会保存待选择资料状态并提醒用户补充资料。
     */
    @Test
    void shouldSavePendingMaterialSelectionWhenTaskRequestLacksMaterial() throws Exception {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(fakeRagTool())),
                materialSearchAssistantTool
        );

        String userMessage = "帮我出一套题";
        when(toolPlanner.plan(Mockito.any(), eq(userMessage), eq("gpt-test"), Mockito.any()))
                .thenReturn(AssistantToolPlan.builder()
                        .planned(true)
                        .interactionMode("TASK_CREATE")
                        .replyStrategy("ASK_CLARIFICATION")
                        .missingSlots(List.of("materialQuery"))
                        .clarificationPrompt("我需要先知道你想基于哪份资料出题。")
                        .build());

        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, new AssistantSession(), userMessage, "gpt-test");

        assertFalse(preparedResult.useModel());
        assertTrue(preparedResult.fallbackReply().contains("请先告诉我资料标题"));
        assertEquals(1, preparedResult.toolExecutions().size());
        verifyNoInteractions(structuredIntentExtractor);
    }

    @Test
    void prepareSharesOneHistorySnapshotAcrossPlannerFallbackAndPendingDecision() {
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of()), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setId(42L);
        String current = "刚才第二点能再具体说明吗";
        List<ChatMessage> history = new ArrayList<>(twoCompletedTurns());
        List<ChatMessage> originalHistory = List.copyOf(history);
        AssistantStructuredIntent intent = AssistantStructuredIntent.builder().interactionMode("CHAT").build();
        when(toolPlanner.planWithContext(eq(session), eq(current), eq("gpt-test"), isNull(), Mockito.anyList(), Mockito.anyList()))
                .thenReturn(AssistantToolPlan.empty());
        when(structuredIntentExtractor.extract(eq(current), eq("gpt-test"), Mockito.anyList())).thenReturn(intent);
        when(pendingDecisionPlanner.decide(eq(session), isNull(), eq(current), eq(intent), Mockito.any(),
                eq("gpt-test"), Mockito.anyList())).thenReturn(AssistantPendingDecision.unknown());
        when(assistantMemoryService.findRelevantMemories(1L, 42L, current, 3)).thenReturn(List.of(
                new AssistantMemoryService.MemorySnippet(8L, "PREFERENCE", "RESPONSE_STYLE", "偏好", "喜欢例子", "喜欢例子")));

        var prepared = orchestrator.prepare(1L, session, current, "gpt-test", history);

        ArgumentCaptor<List<ChatMessage>> plannerHistory = chatMessagesCaptor();
        verify(toolPlanner).planWithContext(eq(session), eq(current), eq("gpt-test"), isNull(), plannerHistory.capture(),
                Mockito.argThat(memories -> memories.size() == 1 && "喜欢例子".equals(memories.get(0).summaryText())));
        verify(structuredIntentExtractor).extract(eq(current), eq("gpt-test"), Mockito.same(plannerHistory.getValue()));
        verify(pendingDecisionPlanner).decide(eq(session), isNull(), eq(current), eq(intent), Mockito.any(),
                eq("gpt-test"), Mockito.same(plannerHistory.getValue()));
        verify(assistantMemoryService).findRelevantMemories(1L, 42L, current, 3);
        assertEquals(originalHistory, plannerHistory.getValue());
        assertTrue(prepared.useModel());
        assertEquals(5, prepared.messages().size());
        assertEquals(originalHistory, prepared.messages().subList(0, 4));
        assertEquals(List.of("user", "assistant", "user", "assistant", "user"),
                prepared.messages().stream().map(ChatMessage::role).toList());
        assertEquals(prepared.userPrompt(), prepared.messages().get(4).content());
        assertTrue(prepared.userPrompt().contains("materialId=7"));
        assertTrue(prepared.userPrompt().contains("喜欢例子"));
        assertCurrentAppearsOnce(prepared.messages(), current);
        history.clear();
        assertEquals(originalHistory, plannerHistory.getValue(), "调用方后续修改列表不能改变已准备的会话历史");
        assertEquals(originalHistory, prepared.messages().subList(0, 4));
        assertThrows(UnsupportedOperationException.class, () -> prepared.messages().add(new ChatMessage("user", "修改")));
        verifyNoInteractions(aiChatService);
    }

    @Test
    void directPlannerReplyUsesHistoryWithoutCallingTheFinalModelAgain() {
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of()), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setId(43L);
        String current = "把刚才的答案缩成一句话";
        List<ChatMessage> history = twoCompletedTurns();
        AssistantToolPlan plan = AssistantToolPlan.builder().planned(true).interactionMode("CHAT")
                .replyStrategy("DIRECT_REPLY").directReply("HashMap 先定位桶，再比较键。").build();
        when(toolPlanner.plan(eq(session), eq(current), eq("gpt-test"), isNull(), Mockito.anyList())).thenReturn(plan);

        var reply = orchestrator.respond(1L, session, current, "gpt-test", history);

        ArgumentCaptor<List<ChatMessage>> plannerHistory = chatMessagesCaptor();
        verify(toolPlanner).plan(eq(session), eq(current), eq("gpt-test"), isNull(), plannerHistory.capture());
        assertEquals(history, plannerHistory.getValue());
        verify(pendingDecisionPlanner).decide(eq(session), isNull(), eq(current), Mockito.any(), Mockito.same(plan),
                eq("gpt-test"), Mockito.same(plannerHistory.getValue()));
        assertEquals(plan.getDirectReply(), reply.assistantReply());
        verify(assistantMemoryService).findRelevantMemories(1L, 43L, current, 3);
        verify(assistantMemoryService).captureConversationMemory(1L, session, current, plan.getDirectReply());
        verifyNoInteractions(structuredIntentExtractor, aiChatService);
    }

    @Test
    void respondSendsHistoricalRolesAndOneEnhancedCurrentMessageToTheListChatApi() {
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of()), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setId(44L);
        String current = "上一个例子再展开一点";
        List<ChatMessage> history = twoCompletedTurns();
        AssistantToolPlan plan = AssistantToolPlan.builder().planned(true).interactionMode("CHAT")
                .replyStrategy("USE_MODEL").build();
        when(toolPlanner.plan(eq(session), eq(current), eq("gpt-test"), isNull(), Mockito.anyList())).thenReturn(plan);
        when(aiChatService.chat(Mockito.anyString(), Mockito.<ChatMessage>anyList(), eq("gpt-test"), eq(0.3)))
                .thenReturn("沿用刚才的碰撞示例，接下来比较键是否相等。");

        var reply = orchestrator.respond(1L, session, current, "gpt-test", history);

        ArgumentCaptor<List<ChatMessage>> finalMessages = chatMessagesCaptor();
        verify(aiChatService).chat(Mockito.anyString(), finalMessages.capture(), eq("gpt-test"), eq(0.3));
        assertEquals(history, finalMessages.getValue().subList(0, 4));
        assertEquals(5, finalMessages.getValue().size());
        assertEquals("assistant", finalMessages.getValue().get(3).role());
        assertSame(history.get(3), finalMessages.getValue().get(3));
        assertEquals("user", finalMessages.getValue().get(4).role());
        assertTrue(finalMessages.getValue().get(4).content().contains("用户消息："));
        assertCurrentAppearsOnce(finalMessages.getValue(), current);
        assertEquals("沿用刚才的碰撞示例，接下来比较键是否相等。", reply.assistantReply());
        verify(assistantMemoryService).findRelevantMemories(1L, 44L, current, 3);
        verify(assistantMemoryService).captureConversationMemory(1L, session, current, reply.assistantReply());
        verify(aiChatService, Mockito.never()).chat(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyDouble());
        verifyNoInteractions(structuredIntentExtractor);
    }

    @Test
    void legacyPrepareWithoutHistoryKeepsExistingPlannerCallsAndAllowsAnUnsetSessionId() {
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of()), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        when(structuredIntentExtractor.extract("你好", "gpt-test"))
                .thenReturn(AssistantStructuredIntent.builder().interactionMode("CHAT").build());

        var prepared = orchestrator.prepare(1L, session, "你好", "gpt-test");

        verify(assistantMemoryService).findRelevantMemories(1L, null, "你好", 3);
        verify(toolPlanner).plan(session, "你好", "gpt-test", null);
        verify(structuredIntentExtractor).extract("你好", "gpt-test");
        verify(toolPlanner, Mockito.never()).plan(Mockito.any(), Mockito.anyString(), Mockito.anyString(), Mockito.any(), Mockito.anyList());
        assertTrue(prepared.useModel());
        assertEquals(List.of(new ChatMessage("user", prepared.userPrompt())), prepared.messages());
        assertCurrentAppearsOnce(prepared.messages(), "你好");
    }

    @Test
    void followUpUsesResolvedHistoryQueryForRetrievalWhileKeepingTheCurrentWordsInFinalPrompt() {
        AssistantTool rag = Mockito.mock(AssistantTool.class);
        when(rag.name()).thenReturn("rag.retrieve");
        when(rag.supports(Mockito.any())).thenReturn(true);
        LocalDateTime now = LocalDateTime.now();
        when(rag.execute(Mockito.any())).thenReturn(new AssistantTool.ToolExecutionResult(
                "rag.retrieve", "SUCCESS", "{}", "{}", "找到散列碰撞的说明", null, now, now));
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(rag)), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setId(45L);
        String current = "它为什么还要比较键？";
        String resolved = "HashMap 发生散列碰撞后为什么还要通过 equals 比较键？";
        List<ChatMessage> history = twoCompletedTurns();
        AssistantToolPlan plan = AssistantToolPlan.builder().planned(true).interactionMode("STUDY_QA")
                .replyStrategy("EXECUTE_TOOLS")
                .toolCalls(List.of(AssistantToolPlan.ToolCall.builder().toolName("rag.retrieve")
                        .arguments(Map.of("queryText", resolved)).build())).build();
        when(toolPlanner.plan(eq(session), eq(current), eq("gpt-test"), isNull(), Mockito.anyList())).thenReturn(plan);

        var prepared = orchestrator.prepare(1L, session, current, "gpt-test", history);

        ArgumentCaptor<AssistantTool.ToolContext> toolContext = ArgumentCaptor.forClass(AssistantTool.ToolContext.class);
        verify(rag).execute(toolContext.capture());
        assertEquals(resolved, toolContext.getValue().userMessage());
        assertEquals(resolved, toolContext.getValue().structuredIntent().getStudyQuery());
        assertEquals(7L, toolContext.getValue().session().getCurrentMaterialId());
        assertEquals(history, prepared.messages().subList(0, history.size()));
        assertCurrentAppearsOnce(prepared.messages(), current);
        assertTrue(prepared.userPrompt().contains("找到散列碰撞的说明"));
        assertTrue(prepared.useModel());
    }

    private List<ChatMessage> twoCompletedTurns() {
        return List.of(new ChatMessage("user", "HashMap 怎样查找键？"),
                new ChatMessage("assistant", "第一步定位桶，第二步比较键。"),
                new ChatMessage("user", "请举个散列碰撞的例子。"),
                new ChatMessage("assistant", "键甲和键乙进入同一个桶，再通过 equals 区分。"));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ArgumentCaptor<List<ChatMessage>> chatMessagesCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    private void assertCurrentAppearsOnce(List<ChatMessage> messages, String current) {
        assertEquals(1L, messages.stream().filter(item -> item.content().contains(current)).count());
        String prompt = messages.get(messages.size() - 1).content();
        assertEquals(prompt.indexOf(current), prompt.lastIndexOf(current));
    }

    /**
     * 构造一个测试用编排器。
     */
    @Test
    void practiceReviewWinsOverGenericQaAndClearsObsoletePending() {
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(
                fakeRagTool(), fakeSuccessTool("practice.detail", "用户答案 B，正确答案 A"))),
                Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setCurrentPracticeSessionId(25L);
        session.setPendingActionType("QUESTION_CONFIG");
        session.setPendingActionPayloadJson("{}");
        String message = "这次练习第1题为什么错";
        when(structuredIntentExtractor.extract(message, "gpt-test"))
                .thenReturn(AssistantStructuredIntent.builder().interactionMode("STUDY_QA").build());
        var result = orchestrator.prepare(1L, session, message, "gpt-test");
        assertEquals(List.of("practice.detail"), result.toolExecutions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertNull(session.getPendingActionType());
        verifyNoInteractions(summaryTaskAssistantTool, questionGenerateTaskAssistantTool);
    }

    @Test
    void unboundPracticeReviewOffersOwnedHistory() {
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(
                fakeSuccessTool("practice.list", "练习 #25"))), Mockito.mock(MaterialSearchAssistantTool.class));
        var result = orchestrator.prepare(1L, materialSession(7L), "请复盘这次练习", "gpt-test");
        assertEquals(List.of("practice.list"), result.toolExecutions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
    }

    @Test
    void explicitMaterialQuestionDoesNotReadOldPracticeEvenWhenPlannerSuggestsIt() {
        var orchestrator = newOrchestrator(new AssistantToolRegistry(List.of(
                fakeRagTool(), fakeSuccessTool("practice.detail", "旧练习"))), Mockito.mock(MaterialSearchAssistantTool.class));
        AssistantSession session = materialSession(7L);
        session.setCurrentPracticeSessionId(25L);
        String message = "请解释这份资料里的 TCP 握手原理";
        when(structuredIntentExtractor.extract(message, "gpt-test"))
                .thenReturn(AssistantStructuredIntent.builder().interactionMode("PRACTICE_QA").practiceSessionId(25L).build());
        var result = orchestrator.prepare(1L, session, message, "gpt-test");
        assertEquals(List.of("rag.retrieve"), result.toolExecutions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
    }

    /** 只替换模型网络层，经过真实的函数解析、计划校验、执行器和工作流。 */
    private AssistantAgentOrchestratorImpl semantic(String json, AssistantTool... tools) {
        var registry = new AssistantToolRegistry(List.of(tools));
        toolPlanner = new AssistantToolPlanner(aiChatService, aiConfigService, registry, objectMapper);
        when(aiChatService.chatWithTools(Mockito.anyString(), Mockito.anyList(), Mockito.anyList(),
                Mockito.anyString(), Mockito.anyDouble())).thenReturn(new AiChatService.ToolChatResult(null, List.of(
                new AiChatService.ToolCallRequest("plan", "dispatch_assistant_plan", json)), "tool_calls"));
        return newOrchestrator(registry, registry.findTool("material.search") instanceof MaterialSearchAssistantTool search
                ? search : Mockito.mock(MaterialSearchAssistantTool.class));
    }

    private AssistantSession group() {
        AssistantSession session = new AssistantSession();
        session.setCurrentContextType("MATERIALS");
        session.setCurrentMaterialIds("7,12");
        return session;
    }

    @ParameterizedTest
    @ValueSource(strings = {"不用查资料，帮我看看最近的练习记录", "我想看看最近的练习记录，不用查资料",
            "书先放一边，让我瞅瞅上几回刷题的情况"})
    void materialExclusionIsLocalEvenWithAConflictingPlan(String question) {
        var agent = semantic("""
                {"interactionMode":"PRACTICE_BROWSE","replyStrategy":"EXECUTE_TOOLS","excludeMaterials":true,
                 "toolCalls":[{"toolName":"rag.retrieve"},{"toolName":"practice.list"}]}
                """, fakeRagTool(), fakeSuccessTool("practice.list", "练习记录"));
        var session = group();
        var result = agent.prepare(1L, session, question, "gpt-test");
        assertEquals(List.of("practice.list"), result.toolExecutions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertFalse(result.userPrompt().contains("请区分各份附件"));
        assertEquals(List.of(7L, 12L), session.boundMaterialIds());
        assertTrue(result.reasoningJson().contains("\"restrictSearch\":true"));
        verifyNoInteractions(structuredIntentExtractor, pendingDecisionPlanner);
    }

    @ParameterizedTest
    @ValueSource(strings = {"不用查资料，帮我看看最近的练习记录", "我想看看最近的练习记录，不用查资料"})
    void offlinePracticeStillWorksWithMaterialExclusion(String question) {
        var agent = newOrchestrator(new AssistantToolRegistry(List.of(fakeSuccessTool("practice.list", "练习记录"),
                fakeRagTool())), Mockito.mock(MaterialSearchAssistantTool.class));
        for (var session : List.of(group(), new AssistantSession(), materialSession(7L))) {
            var result = agent.prepare(1L, session, question, "gpt-test");
            assertEquals(List.of("practice.list"), result.toolExecutions().stream()
                    .map(AssistantTool.ToolExecutionResult::toolName).toList());
        }
    }

    @Test
    void plannerOutageStillReturnsPracticeHistoryWithoutAdditionalModelCalls() {
        var registry = new AssistantToolRegistry(List.of(fakeSuccessTool("practice.list", "本周有三次练习")));
        toolPlanner = new AssistantToolPlanner(aiChatService, aiConfigService, registry, objectMapper);
        when(aiChatService.chatWithTools(Mockito.anyString(), Mockito.anyList(), Mockito.anyList(),
                Mockito.anyString(), Mockito.anyDouble())).thenThrow(new IllegalStateException("timeout"));
        var agent = newOrchestrator(registry, Mockito.mock(MaterialSearchAssistantTool.class));
        var reply = agent.respond(1L, new AssistantSession(), "查一下最近的练习记录", "gpt-test");
        assertTrue(reply.assistantReply().contains("本周有三次练习"));
        assertTrue(reply.reasoningJson().contains("\"plannerUnavailable\":true"));
        verify(aiChatService).chatWithTools(Mockito.anyString(), Mockito.anyList(), Mockito.anyList(),
                Mockito.anyString(), Mockito.anyDouble());
        Mockito.verifyNoMoreInteractions(aiChatService);
        verifyNoInteractions(structuredIntentExtractor, pendingDecisionPlanner);
    }

    @Test
    void conceptWordsDoNotOverrideThePlannedCourseSearch() {
        var agent = semantic("""
                {"interactionMode":"RESOURCE_RECOMMEND","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                 {"toolName":"study_resource.recommend","arguments":{"keyword":"二分查找"}}]}
                """, fakeSuccessTool("study_resource.recommend", "算法入门课"));
        var result = agent.prepare(1L, new AssistantSession(), "哪里能听人讲讲二分查找的原理？", "gpt-test");
        assertEquals(List.of("study_resource.recommend"),
                result.toolExecutions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
    }

    @Test
    void attachmentScopeDoesNotOverrideAnIndependentPracticeRequest() {
        var agent = semantic("""
                {"interactionMode":"PRACTICE_BROWSE","replyStrategy":"EXECUTE_TOOLS",
                 "toolCalls":[{"toolName":"practice.list"}]}
                """, fakeRagTool(), fakeSuccessTool("practice.list", "练习记录"));
        var result = agent.prepare(1L, group(), "把我上几次做的卷子翻出来", "gpt-test");
        assertEquals(List.of("practice.list"), result.toolExecutions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
    }

    @Test
    void groupComparisonAndPracticeRunTogetherWithoutSearchingOutsideBoundIds() {
        var agent = semantic("""
                {"interactionMode":"STUDY_QA","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                  {"toolName":"practice.list"},{"toolName":"material.list"},
                  {"toolName":"rag.retrieve","arguments":{"queryText":"对比两份讲义的排序章节"}},
                  {"toolName":"rag.retrieve","arguments":{"queryText":"重复检索"}}]}
                """, fakeRagTool(), fakeSuccessTool("material.list", "全库"), fakeSuccessTool("practice.list", "练习记录"));
        var session = group();
        var result = agent.prepare(1L, session, "比较两份讲义，再帮我查最近的练习记录", "gpt-test");
        assertEquals(List.of("practice.list", "rag.retrieve"), result.toolExecutions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertTrue(result.userPrompt().contains("请区分各份附件"));
        assertEquals(List.of(7L, 12L), session.boundMaterialIds());
        verifyNoInteractions(structuredIntentExtractor, pendingDecisionPlanner);
    }

    @ParameterizedTest
    @ValueSource(strings = {"不要考试重点，分层列一列，也别存", "确认前改成提纲，不要保存笔记"})
    void singlePlanCarriesPendingEditsWithoutReparsingNegatedOptions(String phrase) {
        var agent = semantic("""
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS",
                 "pendingDecision":"CONTINUE","confidence":0.95,"toolCalls":[
                 {"toolName":"task.submit_summary","arguments":{"summaryType":"OUTLINE","saveAsNote":false}}]}
                """, fakeSuccessTool("task.submit_summary", "禁止直接提交"));
        var session = materialSession(7L);
        session.setPendingActionType("ACTION_CONFIRMATION");
        session.setPendingActionPayloadJson("""
                {"actionId":"private-id","materialId":7,"tasks":[{"taskType":"SUMMARY","summaryType":"EXAM",
                 "temperature":0.2,"saveAsNote":true,"modelName":"original"}]}
                """);
        var result = agent.prepare(1L, session, phrase, "gpt-test");
        assertEquals("action.confirm", result.toolExecutions().get(0).toolName());
        verify(actionService).createPreview(eq(1L), eq(session), eq(7L), Mockito.argThat(tasks -> {
            var task = tasks.get(0);
            return "OUTLINE".equals(task.getSummaryType()) && !task.getSaveAsNote() && task.getTemperature() == 0.2;
        }));
        verify(aiChatService).chatWithTools(Mockito.anyString(), Mockito.argThat(messages -> {
            String input = messages.get(0).content();
            return input.contains("EXAM") && !input.contains("private-id");
        }), Mockito.anyList(), Mockito.anyString(), Mockito.anyDouble());
        verifyNoInteractions(pendingDecisionPlanner, structuredIntentExtractor);
    }

    /** 用语料标注模拟模型已提取的改动，验证后端执行契约；不衡量线上模型的识别准确率。 */
    static List<Arguments> cardEditCases() throws Exception {
        List<Arguments> cases = new ArrayList<>();
        int groups = 0;
        try (var input = AssistantAgentOrchestratorImplTest.class.getResourceAsStream("/assistant/intent-zh.json")) {
            for (JsonNode group : new ObjectMapper().readTree(input)) {
                if (!List.of("SUMMARY_CARD", "QUESTION_CARD").contains(group.path("context").asText())
                        || !"TASK_CONFIG_REPLY".equals(group.path("mode").asText())
                        || !"EXECUTE_TOOLS".equals(group.path("strategy").asText())) continue;
                groups++;
                for (JsonNode phrase : group.path("phrases")) {
                    cases.add(Arguments.of(group.path("group").asText(), phrase.asText(), group.path("calls").get(0)));
                }
            }
        }
        assertEquals(11, groups);
        assertEquals(35, cases.size());
        return cases;
    }

    private AssistantSession pendingCard(AssistantPlannedTask task) throws Exception {
        var session = materialSession(7L);
        session.setPendingActionType("ACTION_CONFIRMATION");
        session.setPendingActionPayloadJson(objectMapper.writeValueAsString(Map.of(
                "actionId", "original", "materialId", 7, "materialTitle", "Hello 算法", "tasks", List.of(task))));
        return session;
    }

    private AssistantPlannedTask originalQuestionTask() {
        return AssistantPlannedTask.builder().taskType("QUESTION_GENERATE").modelName("original-model")
                .questionCount(10).singleCount(10).multipleCount(0).judgeCount(0).shortAnswerCount(0)
                .difficultyLevel(3).knowledgePoints(List.of("链表")).requiresQuestionTypeConfirmation(false).build();
    }

    @Test
    void successiveQuestionEditsMergeAgainstLatestPreviewAndAConflictPreservesIt() throws Exception {
        var session = pendingCard(originalQuestionTask());
        Mockito.doAnswer(inv -> {
            var tasks = inv.<List<AssistantPlannedTask>>getArgument(3);
            String id = "preview-" + tasks.get(0).getQuestionCount();
            session.setPendingActionType("ACTION_CONFIRMATION");
            session.setPendingActionPayloadJson(objectMapper.writeValueAsString(Map.of(
                    "actionId", id, "materialId", 7, "materialTitle", "Hello 算法", "tasks", tasks)));
            return com.aiassistant.learning.vo.assistant.AssistantActionVO.builder().actionId(id).tasks(tasks).build();
        }).when(actionService).createPreview(eq(1L), eq(session), eq(7L), Mockito.anyList());
        String edit = """
                {"interactionMode":"TASK_CONFIG_REPLY","replyStrategy":"EXECUTE_TOOLS","selectedMaterialId":7,
                 "toolCalls":[{"toolName":"task.submit_question_generate","arguments":%s}]}
                """;
        var tool = fakeSuccessTool("task.submit_question_generate", "禁止直接提交");
        semantic(edit.formatted("{\"difficultyLevel\":4}"), tool)
                .prepare(1L, session, "有点简单，往上加一级，题量题型都别动。", "gpt-test");
        assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
        assertEquals(4, objectMapper.readTree(session.getPendingActionPayloadJson()).at("/tasks/0/difficultyLevel").asInt());
        semantic(edit.formatted("{\"questionCount\":12}"), tool)
                .prepare(1L, session, "我想多练五题，哦不，多练两题就够了，其他照旧。", "gpt-test");
        var second = objectMapper.readValue(session.getPendingActionPayloadJson(), AssistantPendingActionPayload.class);
        var updated = second.getTasks().get(0);
        assertEquals(12, updated.getSingleCount());
        assertEquals(4, updated.getDifficultyLevel());
        assertEquals(List.of("链表"), updated.getKnowledgePoints());
        String beforeConflict = session.getPendingActionPayloadJson();
        var conflict = semantic(edit.formatted("{\"questionCount\":10,\"singleCount\":8,\"judgeCount\":6}"), tool)
                .prepare(1L, session, "总数必须是十道，必须包含八道单选和六道判断。", "gpt-test");
        assertEquals("INVALID_TASK_ARGUMENTS", objectMapper.readTree(conflict.reasoningJson()).path("validationReason").asText());
        assertEquals(beforeConflict, session.getPendingActionPayloadJson());
        assertTrue(conflict.toolExecutions().isEmpty());
        verify(actionService, Mockito.times(2)).createPreview(eq(1L), eq(session), eq(7L), Mockito.anyList());
        Mockito.verifyNoMoreInteractions(actionService);
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("cardEditCases")
    void editsWithEchoedMaterialAndMissingDecisionOnlyRefreshThePreview(
            String group, String phrase, JsonNode labeledCall) throws Exception {
        var expected = group.startsWith("summary_")
                ? AssistantPlannedTask.builder().taskType("SUMMARY").modelName("original-model")
                        .summaryType("summary_standard".equals(group) ? "OUTLINE" : "EXAM")
                        .temperature(0.7).saveAsNote(true).build()
                : originalQuestionTask();
        var session = pendingCard(expected);
        switch (group) {
            case "summary_outline" -> expected.setSummaryType("OUTLINE");
            case "summary_standard" -> expected.setSummaryType("STANDARD");
            case "summary_no_note" -> expected.setSaveAsNote(false);
            case "summary_temperature" -> expected.setTemperature(0.2);
            case "summary_two_changes" -> { expected.setSummaryType("OUTLINE"); expected.setSaveAsNote(false); }
            case "question_count" -> { expected.setQuestionCount(16); expected.setSingleCount(16); }
            case "question_exclusive" -> { expected.setSingleCount(0); expected.setMultipleCount(10); }
            case "question_difficulty" -> expected.setDifficultyLevel(4);
            case "question_scope" -> expected.setKnowledgePoints(List.of("栈", "队列"));
            case "question_whole_book" -> expected.setKnowledgePoints(List.of());
            case "question_mix" -> { expected.setSingleCount(6); expected.setJudgeCount(4); }
            default -> throw new AssertionError(group);
        }
        JsonNode call = labeledCall.deepCopy();
        ((ObjectNode) call.path("arguments")).put("materialQuery", "Hello 算法");
        var agent = semantic(objectMapper.writeValueAsString(Map.of(
                "interactionMode", "TASK_CONFIG_REPLY", "replyStrategy", "EXECUTE_TOOLS",
                "selectedMaterialId", 7, "toolCalls", List.of(call))),
                fakeSuccessTool(call.path("toolName").asText(), "禁止直接提交"));

        var result = agent.prepare(1L, session, phrase, "gpt-test");

        assertFalse(result.useModel());
        assertEquals(1, result.toolExecutions().size(), result.fallbackReply());
        var execution = result.toolExecutions().get(0);
        assertEquals("action.confirm", execution.toolName());
        assertEquals("WAITING", execution.status());
        assertEquals("preview-test", objectMapper.readTree(execution.toolArgsJson()).path("actionId").asText());
        assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
        verify(actionService).createPreview(1L, session, 7L, List.of(expected));
        Mockito.verifyNoMoreInteractions(actionService);
        verifyNoInteractions(structuredIntentExtractor, pendingDecisionPlanner, studyMaterialService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"确认执行", "好，就照这张卡来", "设置没问题，确认吧", "取消", "先不做了，取消吧",
            "取消这次总结", "这张总结卡不用执行了"})
    void textDecisionShowsTheOriginalCardWithoutConsultingTheModel(String phrase) throws Exception {
        var session = pendingCard(originalQuestionTask());
        var payload = session.getPendingActionPayloadJson();
        var agent = semantic("""
                {"interactionMode":"CHAT","replyStrategy":"ASK_CLARIFICATION","clarificationPrompt":"请具体说明"}
                """, fakeSuccessTool("task.submit_question_generate", "禁止直接提交"));

        var result = agent.prepare(1L, session, phrase, "gpt-test");

        assertFalse(result.useModel());
        assertEquals(1, result.toolExecutions().size(), result.fallbackReply());
        var execution = result.toolExecutions().get(0);
        assertEquals("action.confirm", execution.toolName());
        assertEquals("WAITING", execution.status());
        assertEquals("original", objectMapper.readTree(execution.toolArgsJson()).path("actionId").asText());
        assertEquals("TASK_CONFIG_REPLY", objectMapper.readTree(result.reasoningJson()).path("interactionMode").asText());
        assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
        assertEquals(payload, session.getPendingActionPayloadJson());
        verifyNoInteractions(aiChatService, actionService, structuredIntentExtractor, pendingDecisionPlanner, studyMaterialService);
    }

    @Test
    void wrongPointsAreTakenFromTheActualToolBeforeQuestionPreview() {
        var wrong = Mockito.mock(AssistantTool.class);
        when(wrong.name()).thenReturn("wrong_question.analyze");
        when(wrong.supports(Mockito.any())).thenReturn(true);
        var now = LocalDateTime.now();
        when(wrong.execute(Mockito.any())).thenReturn(new AssistantTool.ToolExecutionResult("wrong_question.analyze",
                "SUCCESS", "{}", """
                {"topKnowledgePoints":[{"knowledgePoint":"动态规划"},{"knowledgePoint":"二分查找"},{"knowledgePoint":"排序"}]}
                """, "错因分析", null, now, now));
        var agent = semantic("""
                {"interactionMode":"WRONG_QUESTION_ANALYSIS","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                  {"toolName":"wrong_question.analyze"},{"toolName":"task.submit_question_generate",
                   "arguments":{"wrongPointCount":2,"questionCount":10,"exclusiveQuestionType":"JUDGE"}}]}
                """, wrong, fakeSuccessTool("task.submit_question_generate", "禁止直接提交"));
        var session = materialSession(7L);
        var result = agent.prepare(1L, session, "查我最常错的两个点，出十道判断", "gpt-test");
        assertEquals(List.of("wrong_question.analyze", "action.confirm"), result.toolExecutions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        verify(actionService).createPreview(eq(1L), eq(session), eq(7L), Mockito.argThat(tasks ->
                tasks.get(0).getJudgeCount() == 10 && List.of("动态规划", "二分查找").equals(tasks.get(0).getKnowledgePoints())));
        assertFalse(result.useModel());
    }

    @Test
    void noEvidenceCannotSilentlyBecomeWholeBookPractice() {
        var agent = semantic("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                  {"toolName":"task.submit_question_generate","arguments":{"wrongPointCount":3,"singleCount":5}}]}
                """, fakeSuccessTool("task.submit_question_generate", "禁止直接提交"));
        var result = agent.prepare(1L, materialSession(7L), "只考我做错的知识点", "gpt-test");
        assertTrue(result.fallbackReply().contains("没有查到"));
        verifyNoInteractions(actionService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.4", "2", "-1"})
    void invalidConfidenceDoesNotTouchTheCardOrRunTools(String confidence) {
        var agent = semantic("""
                {"interactionMode":"TASK_CREATE","replyStrategy":"EXECUTE_TOOLS","pendingDecision":"INTERRUPT",
                 "confidence":%s,"toolCalls":[{"toolName":"task.submit_summary"}]}
                """.formatted(confidence), fakeSuccessTool("task.submit_summary", "禁止直接提交"));
        var session = materialSession(7L);
        session.setPendingActionType("ACTION_CONFIRMATION");
        session.setPendingActionPayloadJson("{\"actionId\":\"original\"}");
        var result = agent.prepare(1L, session, "也许再改改？", "gpt-test");
        assertFalse(result.useModel());
        assertEquals("{\"actionId\":\"original\"}", session.getPendingActionPayloadJson());
        verifyNoInteractions(actionService, pendingDecisionPlanner, structuredIntentExtractor);
    }

    @Test
    void learningAndSavingTheNewReplyCannotReuseOldContent() {
        var agent = semantic("""
                {"interactionMode":"STUDY_QA","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                 {"toolName":"rag.retrieve","arguments":{"queryText":"二分查找"}},
                 {"toolName":"note.personal","arguments":{"action":"SAVE"}}]}
                """, fakeRagTool(), fakeSuccessTool("note.personal", "不应直接写入"));
        var result = agent.prepare(1L, materialSession(7L), "讲解本书的二分查找，再把讲解存为笔记", "gpt-test",
                List.of(new ChatMessage("user", "排序"), new ChatMessage("assistant", "上次的排序讲解")));
        assertTrue(result.useModel());
        assertTrue(result.fallbackReply().contains("笔记尚未保存"));
        assertTrue(result.toolExecutions().stream().anyMatch(e -> "note.personal".equals(e.toolName()) && "WAITING".equals(e.status())));
        verifyNoInteractions(actionService);
    }

    @Test
    void locatingOneMaterialPreservesCandidatesForTheNextTurn() {
        var search = Mockito.mock(MaterialSearchAssistantTool.class);
        when(search.name()).thenReturn("material.search");
        var agent = semantic("""
                {"interactionMode":"MATERIAL_BROWSE","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                 {"toolName":"material.search","arguments":{"queryText":"算法"}}]}
                """, search);
        var now = LocalDateTime.now();
        when(search.search(1L, "算法")).thenReturn(new AssistantTool.ToolExecutionResult("material.search",
                "SUCCESS", "{}", """
                {"candidates":[{"materialId":7,"title":"算法上"},{"materialId":12,"title":"算法下"}]}
                """, "请选择", null, now, now));
        var session = new AssistantSession();
        agent.prepare(1L, session, "定位到我的算法讲义", "gpt-test");
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        assertTrue(session.getPendingActionPayloadJson().contains("算法下"));
    }

    @Test
    void searchOffersCandidatesBeforeAskingWhichMaterialToUse() throws Exception {
        var agent = semantic("""
                {"interactionMode":"MATERIAL_BROWSE","replyStrategy":"EXECUTE_TOOLS",
                 "missingSlots":["目标资料（需从检索结果中选定一份）"],
                 "toolCalls":[{"toolName":"material.search","arguments":{"queryText":"计算机"}}]}
                """, new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper));
        when(studyMaterialService.searchAssistantMaterials(1L, "计算机", 5))
                .thenReturn(List.of(material(7L, "计算机网络"), material(12L, "计算机组成原理")));
        var session = new AssistantSession();

        var result = agent.prepare(1L, session, "帮我定位到计算机那份资料", "gpt-test");

        verify(studyMaterialService).searchAssistantMaterials(1L, "计算机", 5);
        assertFalse(result.useModel());
        assertEquals(1, result.toolExecutions().size(), result.fallbackReply());
        assertEquals("material.search", result.toolExecutions().get(0).toolName());
        assertTrue(result.fallbackReply().contains("计算机网络"));
        assertTrue(result.fallbackReply().contains("计算机组成原理"));
        assertNull(session.getCurrentMaterialId());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        var payload = objectMapper.readValue(session.getPendingActionPayloadJson(), AssistantPendingActionPayload.class);
        assertEquals(List.of(7L, 12L), payload.getMaterialCandidates().stream().map(AssistantMaterialCandidate::getId).toList());
    }

    @Test
    void searchDoesNotIgnoreAnUnrelatedMissingSlot() {
        var agent = semantic("""
                {"interactionMode":"MATERIAL_BROWSE","replyStrategy":"EXECUTE_TOOLS",
                 "missingSlots":["目标资料（需从检索结果中选定一份）","unknownRequiredSlot"],
                 "toolCalls":[{"toolName":"material.search","arguments":{"queryText":"计算机"}}]}
                """, new MaterialSearchAssistantTool(studyMaterialService, taskIntentParser, objectMapper));
        var session = new AssistantSession();

        var result = agent.prepare(1L, session, "帮我定位到计算机那份资料", "gpt-test");

        assertFalse(result.useModel());
        assertTrue(result.toolExecutions().isEmpty());
        assertNull(session.getPendingActionType());
        assertNull(session.getCurrentMaterialId());
        verifyNoInteractions(studyMaterialService);
    }

    @Test
    void plannerCanOnlyPreviewACheckinAndNoOtherToolSeesItsWriteAction() {
        var checkin = Mockito.mock(AssistantTool.class);
        when(checkin.name()).thenReturn("study_checkin.manage");
        var agent = semantic("""
                {"interactionMode":"CHECKIN_ACTION","replyStrategy":"EXECUTE_TOOLS","toolCalls":[
                  {"toolName":"study_checkin.manage","arguments":{"action":"CHECKIN","moodTag":"复习"}}]}
                """, checkin);
        var session = new AssistantSession();
        when(actionService.previewWrite(eq(1L), eq(session), Mockito.any(), Mockito.anyList()))
                .thenReturn(com.aiassistant.learning.vo.assistant.AssistantActionVO.builder().actionId("card").build());
        var result = agent.prepare(1L, session, "今天复习了，签个到", "gpt-test");
        assertFalse(result.useModel());
        assertEquals("action.confirm", result.toolExecutions().get(0).toolName());
        verify(checkin, Mockito.never()).execute(Mockito.any());
        verify(actionService).previewWrite(eq(1L), eq(session), Mockito.argThat(i ->
                "CHECKIN".equals(i.getCheckinAction()) && "复习".equals(i.getCheckinMoodTag())), Mockito.anyList());
    }

    @Test
    void missingActionCannotInheritWriteAccessDuringFollowUp() {
        var checkin = Mockito.mock(AssistantTool.class);
        when(checkin.name()).thenReturn("study_checkin.manage");
        when(checkin.supports(Mockito.any())).thenReturn(true);
        var support = new AssistantToolExecutionSupport(new AssistantToolRegistry(List.of(checkin)), new AssistantModelPolicy(aiConfigService));
        var intent = AssistantStructuredIntent.builder().checkinAction("CHECKIN").build();
        support.executeToolWithArguments("study_checkin.manage", Map.of(), 1L, new AssistantSession(),
                "帮我打卡", "gpt-test", intent, null, 2, "followup");
        verify(checkin).execute(Mockito.argThat(c -> "STATUS".equals(c.structuredIntent().getCheckinAction())));
        assertEquals("CHECKIN", intent.getCheckinAction());
    }

    private AssistantAgentOrchestratorImpl newOrchestrator(
            AssistantToolRegistry toolRegistry,
            MaterialSearchAssistantTool materialSearchAssistantTool
    ) {
        AssistantSessionStateSupport sessionState = new AssistantSessionStateSupport(objectMapper, questionSetService);
        AssistantModelPolicy modelPolicy = new AssistantModelPolicy(aiConfigService);
        AssistantInteractionModeResolver modeResolver = new AssistantInteractionModeResolver(taskIntentParser, sessionState);
        AssistantToolExecutionSupport toolExecution = new AssistantToolExecutionSupport(toolRegistry, modelPolicy);
        AssistantTaskWorkflowExecutor taskWorkflowExecutor = new AssistantTaskWorkflowExecutor(
                taskIntentParser,
                sessionState,
                materialSearchAssistantTool,
                actionService
        );
        AssistantPendingActionHandler pendingActionHandler = new AssistantPendingActionHandler(
                taskIntentParser,
                sessionState,
                modeResolver,
                toolExecution,
                taskWorkflowExecutor,
                modelPolicy,
                materialSearchAssistantTool,
                materialChapterOutlineAssistantTool
        );
        AssistantStudyQaWorkflowHandler studyQaWorkflowHandler = new AssistantStudyQaWorkflowHandler(
                taskIntentParser,
                sessionState,
                modeResolver,
                toolExecution,
                modelPolicy,
                materialSearchAssistantTool
        );
        return new AssistantAgentOrchestratorImpl(
                assistantMemoryService,
                aiChatService,
                structuredIntentExtractor,
                toolPlanner,
                pendingDecisionPlanner,
                modeResolver,
                pendingActionHandler,
                taskWorkflowExecutor,
                studyQaWorkflowHandler,
                toolExecution,
                new AssistantPromptBuilder(),
                modelPolicy,
                sessionState
        );
    }

    /**
     * 构造一个已经绑定当前资料的助手会话。
     */
    private AssistantSession materialSession(Long materialId) {
        AssistantSession session = new AssistantSession();
        session.setCurrentMaterialId(materialId);
        session.setCurrentContextType("MATERIAL");
        session.setCurrentContextId(materialId);
        return session;
    }

    /**
     * 构造一个假的 RAG 检索工具。
     */
    private AssistantTool fakeRagTool() {
        return new AssistantTool() {
            /**
             * 返回工具名。
             */
            @Override
            public String name() {
                return "rag.retrieve";
            }

            /**
             * 只有会话已经绑定资料时，才允许执行 RAG 检索。
             */
            @Override
            public boolean supports(ToolContext context) {
                return context.session() != null && (context.session().getCurrentMaterialId() != null
                        || !context.session().boundMaterialIds().isEmpty());
            }

            /**
             * 返回固定的检索摘要，避免单元测试依赖真实向量库。
             */
            @Override
            public ToolExecutionResult execute(ToolContext context) {
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(
                        "rag.retrieve",
                        "SUCCESS",
                        "{\"materialId\":" + context.session().getCurrentMaterialId() + "}",
                        "{\"segments\":[]}",
                        "检索到以下资料依据：1. 第 1 页 · 段落#1 · Java 是一门面向对象语言。",
                        null,
                        now,
                        now
                );
            }
        };
    }

    /**
     * 构造一个始终执行成功的假工具。
     */
    private AssistantTool fakeSuccessTool(String toolName, String summaryText) {
        return new AssistantTool() {
            /**
             * 返回工具名。
             */
            @Override
            public String name() {
                return toolName;
            }

            /**
             * 测试工具始终支持执行。
             */
            @Override
            public boolean supports(ToolContext context) {
                return true;
            }

            /**
             * 返回固定成功结果。
             */
            @Override
            public ToolExecutionResult execute(ToolContext context) {
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(
                        toolName,
                        "SUCCESS",
                        "{}",
                        "{}",
                        summaryText,
                        null,
                        now,
                        now
                );
            }
        };
    }

    /**
     * 验证首轮 rag.retrieve 返回空结果时，会触发有界的第 2 轮 study_resource.recommend 补调并推送步骤事件。
     */
    @Test
    void shouldRunBoundedRoundTwoFollowUpWhenRagReturnsEmpty() {
        MaterialSearchAssistantTool materialSearchAssistantTool = Mockito.mock(MaterialSearchAssistantTool.class);
        AssistantTool emptyRagTool = new AssistantTool() {
            @Override
            public String name() {
                return "rag.retrieve";
            }

            @Override
            public boolean supports(ToolContext context) {
                return true;
            }

            @Override
            public ToolExecutionResult execute(ToolContext context) {
                LocalDateTime now = LocalDateTime.now();
                return new ToolExecutionResult(
                        "rag.retrieve",
                        "SUCCESS",
                        "{}",
                        "{\"evidenceLevel\":\"NONE\",\"citations\":[]}",
                        "未检索到相关资料依据。",
                        null,
                        now,
                        now
                );
            }
        };
        AssistantTool recommendTool = fakeSuccessTool("study_resource.recommend", "已找到 2 份推荐教材");
        AssistantAgentOrchestratorImpl orchestrator = newOrchestrator(
                new AssistantToolRegistry(List.of(emptyRagTool, recommendTool)),
                materialSearchAssistantTool
        );

        AssistantSession session = materialSession(7L);
        String userMessage = "帮我讲讲傅里叶变换";
        when(structuredIntentExtractor.extract(userMessage, "gpt-test")).thenReturn(AssistantStructuredIntent.builder()
                .interactionMode("STUDY_QA")
                .build());

        List<AssistantAgentOrchestrator.ToolStepEvent> steps = new ArrayList<>();
        AssistantAgentOrchestrator.AssistantPreparedResult preparedResult =
                orchestrator.prepare(1L, session, userMessage, "gpt-test", List.of(), steps::add);

        assertEquals(2, preparedResult.toolExecutions().size());
        assertEquals("rag.retrieve", preparedResult.toolExecutions().get(0).toolName());
        assertEquals("study_resource.recommend", preparedResult.toolExecutions().get(1).toolName());
        assertTrue(preparedResult.reasoningJson().contains("\"toolRounds\":2"));
        assertTrue(steps.stream().anyMatch(s -> "plan".equals(s.toolName()) && "SUCCESS".equals(s.status())));
        assertTrue(steps.stream().anyMatch(s -> "rag.retrieve".equals(s.toolName()) && "EMPTY".equals(s.status()) && s.round() == 1));
        assertTrue(steps.stream().anyMatch(s -> "study_resource.recommend".equals(s.toolName()) && "SUCCESS".equals(s.status()) && s.round() == 2));
    }

    /**
     * 构造测试用资料列表项。
     */
    private MaterialPageVO material(Long id, String title) {
        return MaterialPageVO.builder()
                .id(id)
                .title(title)
                .materialType("PDF")
                .parseStatus("SUCCESS")
                .difficultyLevel(3)
                .build();
    }
}
