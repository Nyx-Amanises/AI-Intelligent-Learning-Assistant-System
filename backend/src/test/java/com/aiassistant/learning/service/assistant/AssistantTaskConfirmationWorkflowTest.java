package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.QuestionSetService;
import com.aiassistant.learning.service.assistant.tool.MaterialChapterOutlineAssistantTool;
import com.aiassistant.learning.service.assistant.tool.MaterialSearchAssistantTool;
import com.aiassistant.learning.service.assistant.tool.QuestionGenerateTaskAssistantTool;
import com.aiassistant.learning.service.assistant.tool.SummaryTaskAssistantTool;
import com.aiassistant.learning.vo.assistant.AssistantActionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AssistantTaskConfirmationWorkflowTest {
    private final ObjectMapper json = new ObjectMapper();
    private final AssistantTaskIntentParser parser = spy(new AssistantTaskIntentParser());
    private final AssistantSessionStateSupport state = new AssistantSessionStateSupport(json, mock(QuestionSetService.class));
    private final MaterialSearchAssistantTool search = mock(MaterialSearchAssistantTool.class);
    private final AssistantActionService actions = mock(AssistantActionService.class);
    private final AssistantTaskWorkflowExecutor workflow = new AssistantTaskWorkflowExecutor(parser, state, search, actions);
    private final AssistantInteractionModeResolver modes = mock(AssistantInteractionModeResolver.class);
    private final AssistantPendingActionHandler pending = new AssistantPendingActionHandler(parser, state, modes,
            mock(AssistantToolExecutionSupport.class), workflow, mock(AssistantModelPolicy.class), search,
            mock(MaterialChapterOutlineAssistantTool.class));
    private final AssistantSession session = new AssistantSession();

    @BeforeEach
    void setup() {
        session.setId(42L);
        session.setUserId(7L);
        session.setCurrentMaterialId(9L);
        doReturn("请补充出题题型与数量").when(parser).buildQuestionConfigPrompt(any());
        when(actions.createPreview(eq(7L), same(session), eq(9L), anyList())).thenAnswer(call -> {
            List<AssistantPlannedTask> tasks = call.getArgument(3);
            state.savePendingAction(session, "ACTION_CONFIRMATION", AssistantPendingActionPayload.builder()
                    .actionId("new-preview").materialId(9L).materialTitle("Hello 算法").tasks(tasks).build());
            return AssistantActionVO.builder().actionId("new-preview").sessionId(42L).revision(1L).status("PENDING")
                    .materialId(9L).tasks(tasks).build();
        });
    }

    @Test
    void completeMixedTasksCreateOnePreviewWithoutSubmittingEitherTask() {
        List<AssistantPlannedTask> tasks = List.of(summary(), question(false));
        AssistantWorkflowResolution result = workflow.executePlannedTasks(7L, session, 9L, tasks, new ArrayList<>(), new ArrayList<>());
        verify(actions).createPreview(7L, session, 9L, tasks);
        assertFalse(result.useModel());
        assertEquals(List.of("action.confirm"), result.executions().stream().map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertEquals("WAITING", result.executions().get(0).status());
        assertTrue(result.replyText().contains("确认前不会创建任务"));
        assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
        assertEquals(2, state.readPendingActionPayload(session).getTasks().size());
    }

    @Test
    void missingQuestionConfigurationDefersSummaryAndPreservesAllTasksRegardlessOfOrder() {
        for (List<AssistantPlannedTask> tasks : List.of(List.of(summary(), question(true)), List.of(question(true), summary()))) {
            AssistantWorkflowResolution result = workflow.executePlannedTasks(7L, session, 9L, tasks, new ArrayList<>(), new ArrayList<>());
            assertFalse(result.useModel());
            assertEquals("QUESTION_CONFIG", session.getPendingActionType());
            assertEquals(tasks, state.readPendingActionPayload(session).getTasks());
            assertEquals(1, result.executions().size());
            assertEquals("WAITING", result.executions().get(0).status());
        }
        verifyNoInteractions(actions);
    }

    @Test
    void completingQuestionConfigurationRetainsTheSummaryBeforeCreatingPreview() {
        AssistantPlannedTask incomplete = question(true);
        state.savePendingAction(session, "QUESTION_CONFIG", AssistantPendingActionPayload.builder()
                .materialId(9L).tasks(List.of(summary(), incomplete)).build());
        AssistantPlannedTask completed = question(false);
        when(parser.resolveQuestionConfigReply(eq("五道多选题"), eq(incomplete), any()))
                .thenReturn(new AssistantTaskIntentParser.QuestionConfigResolution(true, completed, null));

        var result = resolve("五道多选题", AssistantInteractionMode.TASK_CONFIG_REPLY);

        assertEquals("action.confirm", result.executions().get(0).toolName());
        ArgumentCaptor<List<AssistantPlannedTask>> tasks = taskCaptor();
        verify(actions).createPreview(eq(7L), same(session), eq(9L), tasks.capture());
        assertEquals(List.of(summary(), completed), tasks.getValue());
    }

    @Test
    void incompleteEditRetainsOtherTasksAndInvalidatesTheOldPreviewPointer() {
        saveAction(List.of(summary(), question(false)));
        when(parser.resolveQuestionConfigReply(eq("调整一下题型"), any(), any()))
                .thenReturn(new AssistantTaskIntentParser.QuestionConfigResolution(false, question(true), "请补充题型"));

        var result = resolve("调整一下题型", AssistantInteractionMode.TASK_CONFIG_REPLY);

        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
        var payload = state.readPendingActionPayload(session);
        assertNull(payload.getActionId());
        assertEquals(2, payload.getTasks().size());
        assertEquals("SUMMARY", payload.getTasks().get(0).getTaskType());
        assertTrue(payload.getTasks().get(1).getRequiresQuestionTypeConfirmation());
        assertFalse(result.useModel());
        verifyNoInteractions(actions);
    }

    @Test
    void invalidMergedQuestionCountKeepsTheEntireOriginalPreview() {
        var task = question(false);
        task.setQuestionCount(10);
        task.setSingleCount(10);
        task.setMultipleCount(0);
        saveAction(List.of(summary(), task));
        String original = session.getPendingActionPayloadJson();
        for (int total : List.of(0, 55)) {
            var edit = AssistantStructuredIntent.builder().semanticPlan(true).summaryType("OUTLINE").difficultyLevel(4);
            if (total == 0) edit.singleCount(0);
            else edit.multipleCount(45);
            var result = semanticReply("总结改成提纲，再调整一下题型和难度", edit.build(), "CONTINUE");
            assertTrue(result.replyText().contains("合计 " + total + " 道"), result.replyText());
            assertTrue(result.replyText().contains("原确认卡已保留"));
            assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
            assertEquals(original, session.getPendingActionPayloadJson());
        }
        verifyNoInteractions(actions, search);
    }

    @Test
    void completeEditCreatesANewPreviewWithAllTasks() {
        saveAction(List.of(summary(), question(false)));
        AssistantPlannedTask changed = question(false);
        changed.setQuestionCount(8);
        changed.setMultipleCount(8);
        when(parser.resolveQuestionConfigReply(eq("改为八道多选题"), any(), any()))
                .thenReturn(new AssistantTaskIntentParser.QuestionConfigResolution(true, changed, null));

        var result = resolve("改为八道多选题", AssistantInteractionMode.TASK_CREATE);

        assertEquals("action.confirm", result.executions().get(0).toolName());
        assertEquals("new-preview", state.readPendingActionPayload(session).getActionId());
        ArgumentCaptor<List<AssistantPlannedTask>> tasks = taskCaptor();
        verify(actions).createPreview(eq(7L), same(session), eq(9L), tasks.capture());
        assertEquals(List.of(summary(), changed), tasks.getValue());
    }

    @Test
    void textualConfirmOrCancelOnlyRemindsTheButtonsEvenWhenPlannerSaysTaskCreate() {
        for (String message : List.of("确认", "确认执行", "好的", "开始执行吧", "取消", "不用了", "取消执行")) {
            saveAction(List.of(summary()));
            var maliciousIntent = AssistantStructuredIntent.builder().interactionMode("TASK_CREATE")
                    .requestedTaskTypes(List.of("SUMMARY", "QUESTION_GENERATE")).materialQuery("另一份资料").build();
            var result = pending.resolve(7L, session, message, maliciousIntent, AssistantInteractionMode.TASK_CREATE,
                    AssistantPendingDecision.unknown());
            assertTrue(result.handled(), message);
            assertFalse(result.useModel(), message);
            assertTrue(result.replyText().contains("按钮"), message);
            assertEquals("ACTION_CONFIRMATION", session.getPendingActionType(), message);
            assertEquals("old-preview", state.readPendingActionPayload(session).getActionId(), message);
        }
        verifyNoInteractions(actions);
        verify(parser, never()).resolveQuestionConfigReply(anyString(), any(), any());
    }

    @Test
    void misclassifiedInterruptCannotInvalidateCardForTextualConfirmationOrCancellation() {
        saveAction(List.of(summary()));
        String original = session.getPendingActionPayloadJson();
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).summaryType("EXAM").build();
        for (String message : List.of("确认执行！", "请取消", "不用了。")) {
            var result = semanticReply(message, intent, "INTERRUPT");
            assertTrue(result.handled());
            assertEquals("action.confirm", result.executions().get(0).toolName());
            assertTrue(result.replyText().contains("按钮"));
            assertEquals("ACTION_CONFIRMATION", session.getPendingActionType());
            assertEquals(original, session.getPendingActionPayloadJson());
        }
        verifyNoInteractions(search, actions);
    }

    @Test
    void newTaskOrDifferentTopicClearsOldPreviewAndReturnsToTheMainRouter() {
        saveAction(List.of(summary(), question(false)));
        var newTask = resolve("另外创建一个总结任务", AssistantInteractionMode.TASK_CREATE);
        assertFalse(newTask.handled());
        assertNull(session.getPendingActionType());
        saveAction(List.of(summary()));
        var differentTopic = resolve("解释一下 TCP 三次握手", AssistantInteractionMode.STUDY_QA);
        assertFalse(differentTopic.handled());
        assertNull(session.getPendingActionPayloadJson());
        verifyNoInteractions(actions);
    }

    @Test
    void directToolExecutionCannotBypassTheActionConfirmationService() {
        AiTaskService taskService = mock(AiTaskService.class);
        var context = new AssistantTool.ToolContext(7L, session, "确认执行，生成总结并出题", "test", AssistantStructuredIntent.empty());
        assertEquals("FAILED", new SummaryTaskAssistantTool(taskService, parser, json).execute(context).status());
        assertEquals("FAILED", new QuestionGenerateTaskAssistantTool(taskService, parser, json).execute(context).status());
        verifyNoInteractions(taskService);
    }

    @Test
    void summaryOnlyEditChangesExplicitFieldsAndPreservesTheRest() {
        AssistantPlannedTask original = summary();
        original.setModelName("original-model");
        original.setTemperature(0.2);
        saveAction(List.of(original));

        var result = resolve("改成考试重点，不保存笔记", AssistantInteractionMode.TASK_CREATE);

        assertEquals("action.confirm", result.executions().get(0).toolName());
        ArgumentCaptor<List<AssistantPlannedTask>> tasks = taskCaptor();
        verify(actions).createPreview(eq(7L), same(session), eq(9L), tasks.capture());
        AssistantPlannedTask changed = tasks.getValue().get(0);
        assertEquals("EXAM", changed.getSummaryType());
        assertFalse(changed.getSaveAsNote());
        assertEquals("original-model", changed.getModelName());
        assertEquals(0.2, changed.getTemperature());
    }

    @Test
    void offlineSummaryCorrectionSkipsNegatedOption() {
        saveAction(List.of(summary()));
        resolve("不要考试重点，改成提纲", AssistantInteractionMode.TASK_CONFIG_REPLY);
        assertEquals("OUTLINE", state.readPendingActionPayload(session).getTasks().get(0).getSummaryType());
        resolve("不要提纲，改成标准总结", AssistantInteractionMode.TASK_CONFIG_REPLY);
        assertEquals("STANDARD", state.readPendingActionPayload(session).getTasks().get(0).getSummaryType());
    }

    @Test
    void semanticEditAppliesOnlySpecifiedChangesToMixedCard() {
        saveAction(List.of(summary(), question(false)));
        var intent = AssistantStructuredIntent.builder().semanticPlan(true)
                .summaryType("OUTLINE").saveAsNote(false).difficultyLevel(5).build();
        var result = semanticReply("不要考试重点，也不用把题改成单选，给我个层级结构，别记下来，题再有挑战一点", intent, "CONTINUE");
        assertTrue(result.handled());
        var payload = state.readPendingActionPayload(session);
        assertEquals("new-preview", payload.getActionId());
        assertEquals("OUTLINE", payload.getTasks().get(0).getSummaryType());
        assertFalse(payload.getTasks().get(0).getSaveAsNote());
        assertEquals(0.7, payload.getTasks().get(0).getTemperature());
        assertEquals(5, payload.getTasks().get(1).getMultipleCount());
        assertEquals(5, payload.getTasks().get(1).getDifficultyLevel());
        verify(actions).createPreview(anyLong(), any(), anyLong(), anyList());
        verifyNoMoreInteractions(actions);
    }

    @Test
    void repeatedTitleStillAllowsSuccessiveTemperatureAndSummaryEdits() {
        var original = summary();
        original.setSummaryType("EXAM");
        saveAction(List.of(original));

        semanticReply("总结的温度改成 0.2", AssistantStructuredIntent.builder().semanticPlan(true)
                .materialQuery("Hello 算法").temperature(0.2).summaryType("EXAM").saveAsNote(true).build(), "CONTINUE");
        var first = state.readPendingActionPayload(session);
        assertEquals("new-preview", first.getActionId());
        assertEquals(0.2, first.getTasks().get(0).getTemperature());

        semanticReply("刚刚选错了，应该是大纲，不是考试重点", AssistantStructuredIntent.builder().semanticPlan(true)
                .materialQuery("《Hello 算法》").summaryType("OUTLINE").build(), "CONTINUE");
        var second = state.readPendingActionPayload(session).getTasks().get(0);
        assertEquals("OUTLINE", second.getSummaryType());
        assertEquals(0.2, second.getTemperature());
        assertTrue(second.getSaveAsNote());
        assertEquals("test", second.getModelName());
        verify(actions, times(2)).createPreview(eq(7L), same(session), eq(9L), anyList());
        verifyNoMoreInteractions(actions);
        verifyNoInteractions(search);
    }

    @Test
    void repeatedTitleAllowsQuestionTypeEditWithoutChangingQuantityOrScope() {
        var task = question(false);
        task.setQuestionCount(10);
        task.setSingleCount(10);
        task.setMultipleCount(0);
        task.setKnowledgePoints(List.of("链表"));
        saveAction(List.of(task));

        semanticReply("题量照旧，给我全部换成多选题", AssistantStructuredIntent.builder().semanticPlan(true)
                .materialQuery("Hello 算法").exclusiveQuestionType("MULTIPLE").build(), "CONTINUE");

        var payload = state.readPendingActionPayload(session);
        assertEquals("new-preview", payload.getActionId());
        var updated = payload.getTasks().get(0);
        assertEquals(10, updated.getQuestionCount());
        assertEquals(10, updated.getMultipleCount());
        assertEquals(0, updated.getSingleCount());
        assertEquals(3, updated.getDifficultyLevel());
        assertEquals(List.of("链表"), updated.getKnowledgePoints());
        verify(actions).createPreview(eq(7L), same(session), eq(9L), anyList());
        verifyNoMoreInteractions(actions);
        verifyNoInteractions(search);
    }

    @Test
    void conflictingOrUnverifiedMaterialKeepsCardUntilAnExplicitSwitch() {
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).materialQuery("Hello 算法 第二版")
                .summaryType("OUTLINE").build();
        for (String title : new String[]{"Hello 算法", null}) {
            state.savePendingAction(session, "ACTION_CONFIRMATION", AssistantPendingActionPayload.builder()
                    .actionId("old-preview").materialId(9L).materialTitle(title).tasks(List.of(summary())).build());
            String original = session.getPendingActionPayloadJson();
            var reply = semanticReply("改为提纲", intent, "CONTINUE");
            assertTrue(reply.replyText().contains("换一份资料"));
            assertEquals(original, session.getPendingActionPayloadJson());
        }
        var switched = semanticReply("改用《Hello 算法 第二版》重新总结", intent, "INTERRUPT");
        assertFalse(switched.handled());
        assertNull(session.getPendingActionType());
        verifyNoInteractions(search, actions);
    }

    @Test
    void ambiguousReplyOrTextualDecisionCannotReplaceAnExistingCard() {
        saveAction(List.of(summary()));
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).summaryType("OUTLINE").build();
        for (String decision : List.of("CANCEL", "CLARIFY")) {
            var result = semanticReply("要不这份提纲还是算了？", intent, decision);
            assertTrue(result.handled());
            assertEquals("old-preview", state.readPendingActionPayload(session).getActionId());
        }
        var result = semanticReply("就照这个办", AssistantStructuredIntent.builder().semanticPlan(true).build(), "CONTINUE");
        assertTrue(result.replyText().contains("按钮"));
        assertEquals("old-preview", state.readPendingActionPayload(session).getActionId());
        verifyNoInteractions(actions);
    }

    @Test
    void cancellingDraftIsHandledButInterruptingWithNewTopicReturnsToRouter() {
        for (String kind : List.of("QUESTION_CONFIG", "MATERIAL_SELECTION")) {
            state.savePendingAction(session, kind, AssistantPendingActionPayload.builder().tasks(List.of(question(true))).build());
            var cancel = semanticReply("这件事先搁置", AssistantStructuredIntent.empty(), "CANCEL");
            assertTrue(cancel.handled());
            assertFalse(cancel.useModel());
            assertNull(session.getPendingActionType());
        }
        saveAction(List.of(summary()));
        var newTopic = semanticReply("不改提纲了，看看我的练习", AssistantStructuredIntent.empty(), "INTERRUPT");
        assertFalse(newTopic.handled());
        assertNull(session.getPendingActionType());
        verifyNoInteractions(actions);
    }

    @Test
    void unresolvedSelectionNeverBindsNegatedOrUnknownCandidate() {
        state.savePendingAction(session, "MATERIAL_SELECTION", AssistantPendingActionPayload.builder()
                .materialCandidates(List.of(AssistantMaterialCandidate.builder().id(7L).title("第一本").build(),
                        AssistantMaterialCandidate.builder().id(8L).title("第二本").build())).build());
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).selectedMaterialId(999L).materialQuery("第一本").build();
        var result = semanticReply("不要第一本，另一个呢", intent, "CONTINUE");
        assertTrue(result.handled());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        assertEquals(9L, session.getCurrentMaterialId());
        intent.setSelectedMaterialId(8L);
        semanticReply("不要第一本，另一个呢", intent, "CLARIFY");
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        semanticReply("不要第一本，另一个呢", intent, "CONTINUE");
        assertEquals(8L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
        verifyNoInteractions(search, actions);
    }

    @Test
    void excludedMaterialsBypassOldFollowUpsAndEditsWithoutConsumingThePracticeRequest() {
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).practiceList(true).excludeMaterials(true)
                .selectedMaterialId(7L).materialQuery("数据库").questionCount(10).exclusiveQuestionType("SINGLE").build();
        for (String kind : List.of("MATERIAL_SELECTION", "QUESTION_CONFIG", "ACTION_CONFIRMATION")) {
            var payload = AssistantPendingActionPayload.builder().materialId(7L).tasks(List.of(question(false)))
                    .materialCandidates(List.of(AssistantMaterialCandidate.builder().id(7L).title("数据库").build()))
                    .followUpActionType("STUDY_QA").studyQuery("解释数据库事务")
                    .actionId("ACTION_CONFIRMATION".equals(kind) ? "old-preview" : null).build();
            state.savePendingAction(session, kind, payload);
            String original = session.getPendingActionPayloadJson();
            var result = pending.resolve(7L, session, "不用查资料，帮我看看最近的练习记录", intent,
                    AssistantInteractionMode.PRACTICE_BROWSE, AssistantPendingDecision.builder().decision("CONTINUE").build());
            assertFalse(result.handled());
            assertTrue(result.executions().isEmpty());
            assertEquals(9L, session.getCurrentMaterialId());
            assertEquals(kind, session.getPendingActionType());
            assertEquals(original, session.getPendingActionPayloadJson());
        }
        verifyNoInteractions(search, actions);
        verify(parser, never()).resolveMaterialCandidateSelection(anyString(), anyList(), any());
        verify(parser, never()).resolveQuestionConfigReply(anyString(), any(), any());
    }

    @Test
    void selectingACandidateCanEditBothTaskConfigurationsInTheSameReply() {
        session.setCurrentMaterialId(null);
        var task = question(true);
        task.setKnowledgePoints(List.of("数据库事务"));
        state.savePendingAction(session, "MATERIAL_SELECTION", AssistantPendingActionPayload.builder()
                .tasks(List.of(summary(), task))
                .materialCandidates(List.of(AssistantMaterialCandidate.builder().id(7L).title("第一版").build(),
                        AssistantMaterialCandidate.builder().id(9L).title("第二版").build())).build());
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).selectedMaterialId(9L)
                .summaryType("OUTLINE").questionCount(10).exclusiveQuestionType("SINGLE").build();

        var result = semanticReply("选第二份，改成十道单选，总结用提纲", intent, "CONTINUE");

        assertEquals(List.of("material.select", "action.confirm"), result.executions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertEquals(9L, session.getCurrentMaterialId());
        var tasks = state.readPendingActionPayload(session).getTasks();
        assertEquals("OUTLINE", tasks.get(0).getSummaryType());
        assertTrue(tasks.get(0).getSaveAsNote());
        assertEquals(10, tasks.get(1).getQuestionCount());
        assertEquals(10, tasks.get(1).getSingleCount());
        assertEquals(0, tasks.get(1).getMultipleCount());
        assertEquals(3, tasks.get(1).getDifficultyLevel());
        assertEquals(List.of("数据库事务"), tasks.get(1).getKnowledgePoints());
        verifyNoInteractions(search);
    }

    @Test
    void editingDifficultyWhileWaitingForMaterialKeepsTheUnfinishedQuestionConfiguration() {
        state.savePendingAction(session, "MATERIAL_SELECTION", AssistantPendingActionPayload.builder()
                .tasks(List.of(question(true)))
                .materialCandidates(List.of(AssistantMaterialCandidate.builder().id(9L).title("教材").build())).build());
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).difficultyLevel(4).build();
        semanticReply("难度先改为四级", intent, "CONTINUE");
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        var result = semanticReply("第一份", AssistantStructuredIntent.builder().semanticPlan(true)
                .selectedMaterialId(9L).build(), "CONTINUE");
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
        assertEquals("WAITING", result.executions().get(1).status());
        assertEquals(4, state.readPendingActionPayload(session).getTasks().get(0).getDifficultyLevel());
        verifyNoInteractions(search, actions);
    }

    @Test
    void oneMessageCanChangeBothSummaryAndQuestionConfiguration() {
        saveAction(List.of(summary(), question(false)));
        var changedQuestion = question(false);
        changedQuestion.setQuestionCount(8);
        changedQuestion.setMultipleCount(8);
        String message = "总结改成考试重点，不保存笔记，题目改成八道多选";
        when(parser.resolveQuestionConfigReply(eq(message), any(), any()))
                .thenReturn(new AssistantTaskIntentParser.QuestionConfigResolution(true, changedQuestion, null));
        resolve(message, AssistantInteractionMode.TASK_CONFIG_REPLY);
        var tasks = taskCaptor();
        verify(actions).createPreview(eq(7L), same(session), eq(9L), tasks.capture());
        assertEquals("EXAM", tasks.getValue().get(0).getSummaryType());
        assertFalse(tasks.getValue().get(0).getSaveAsNote());
        assertEquals(8, tasks.getValue().get(1).getMultipleCount());
    }

    @Test
    void explicitSummaryModelAndTemperatureEditKeepsTypeAndSavePreference() {
        AssistantPlannedTask original = summary();
        original.setSummaryType("OUTLINE");
        original.setSaveAsNote(false);
        saveAction(List.of(original));

        resolve("模型改为gpt-test-v2，温度设为0.4", AssistantInteractionMode.TASK_CREATE);

        ArgumentCaptor<List<AssistantPlannedTask>> tasks = taskCaptor();
        verify(actions).createPreview(eq(7L), same(session), eq(9L), tasks.capture());
        AssistantPlannedTask changed = tasks.getValue().get(0);
        assertEquals("gpt-test-v2", changed.getModelName());
        assertEquals(0.4, changed.getTemperature());
        assertEquals("OUTLINE", changed.getSummaryType());
        assertFalse(changed.getSaveAsNote());
    }

    @Test
    void ordinalSelectionCannotBypassConflictingCandidateIdsOrShiftPositions() {
        session.setCurrentMaterialId(null);
        session.setPendingActionType("MATERIAL_SELECTION");
        session.setPendingActionPayloadJson("""
                {"materialCandidates":[{"id":2,"materialId":3,"title":"错误编号"},{"materialId":9,"title":"算法"}]}
                """);
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).build();
        semanticReply("第一份", intent, "CONTINUE");
        assertNull(session.getCurrentMaterialId());
        assertEquals("MATERIAL_SELECTION", session.getPendingActionType());
        semanticReply("第二份", intent, "CONTINUE");
        assertEquals(9L, session.getCurrentMaterialId());
        verifyNoInteractions(actions, search);
    }

    @Test
    void materialSelectionKeepsTheWholeMixedRequestUntilAConfirmationCardIsReady() {
        state.savePendingAction(session, "MATERIAL_SELECTION", AssistantPendingActionPayload.builder()
                .tasks(List.of(summary(), question(false)))
                .materialCandidates(List.of(AssistantMaterialCandidate.builder().id(9L).title("资料 A").build())).build());
        when(parser.resolveMaterialCandidateSelection(eq("第1份"), anyList(), any())).thenReturn(9L);
        var result = resolve("第1份", AssistantInteractionMode.MATERIAL_SELECTION);
        assertEquals(List.of("material.select", "action.confirm"), result.executions().stream()
                .map(AssistantTool.ToolExecutionResult::toolName).toList());
        assertEquals(2, state.readPendingActionPayload(session).getTasks().size());
    }

    private AssistantWorkflowResolution resolve(String message, AssistantInteractionMode mode) {
        return pending.resolve(7L, session, message, AssistantStructuredIntent.empty(), mode, AssistantPendingDecision.unknown());
    }

    private AssistantWorkflowResolution semanticReply(String message, AssistantStructuredIntent intent, String decision) {
        return pending.resolve(7L, session, message, intent, AssistantInteractionMode.TASK_CONFIG_REPLY,
                AssistantPendingDecision.builder().decision(decision).build());
    }

    private void saveAction(List<AssistantPlannedTask> tasks) {
        state.savePendingAction(session, "ACTION_CONFIRMATION", AssistantPendingActionPayload.builder()
                .actionId("old-preview").materialId(9L).materialTitle("Hello 算法").tasks(tasks).build());
    }

    private AssistantPlannedTask summary() {
        return AssistantPlannedTask.builder().taskType("SUMMARY").summaryType("STANDARD").saveAsNote(true)
                .temperature(0.7).modelName("test").build();
    }

    private AssistantPlannedTask question(boolean incomplete) {
        return AssistantPlannedTask.builder().taskType("QUESTION_GENERATE").questionCount(5).singleCount(0)
                .multipleCount(5).judgeCount(0).shortAnswerCount(0).difficultyLevel(3).modelName("test")
                .requiresQuestionTypeConfirmation(incomplete).build();
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<AssistantPlannedTask>> taskCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
