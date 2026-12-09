package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.StudyCheckinService;
import com.aiassistant.learning.service.StudyPlanService;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.assistant.tool.AppNavigateTool;
import com.aiassistant.learning.service.assistant.tool.StudyCheckinTool;
import com.aiassistant.learning.service.assistant.tool.StudyPlanTool;
import com.aiassistant.learning.service.assistant.tool.StudyResourceActionTool;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import com.aiassistant.learning.vo.plan.StudyPlanSummaryVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.plan.StudyPlanTodayOverviewVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantEcosystemAndClarificationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void plannerProducesStructuredClarificationViaFunctionCalling() {
        AiChatService aiChatService = mock(AiChatService.class);
        AiConfigService aiConfigService = mock(AiConfigService.class);
        AssistantToolRegistry registry = new AssistantToolRegistry(List.of());

        when(aiConfigService.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, false, true, true, "DEEPSEEK", "https://api.deepseek.com", "/chat/completions",
                "OPENAI_COMPATIBLE", "https://api.openai.com", "/v1/embeddings",
                "sk-test", "sk-emb", "deepseek-chat", "text-embedding-3-small"
        ));
        when(aiChatService.chatWithTools(anyString(), anyList(), anyList(), anyString(), anyDouble()))
                .thenReturn(new AiChatService.ToolChatResult(
                        null,
                        List.of(new AiChatService.ToolCallRequest(
                                "call_clarify_1",
                                "ask_user_clarification",
                                """
                                {
                                  "question": "你想找哪个方向的资料？可以多选：",
                                  "description": "选好后我会同时在个人资料库与找资料中为你检索",
                                  "selectionMode": "multiple",
                                  "allowCustomInput": true,
                                  "confirmLabel": "开始筛选",
                                  "options": [
                                    {"id": "py", "label": "Python 编程", "description": "入门与实战教材", "badge": "热门"},
                                    {"id": "algo", "label": "数据结构与算法", "description": "树、图与动态规划"},
                                    {"id": "os", "label": "操作系统", "description": "进程调度与虚拟内存"}
                                  ]
                                }
                                """
                        )),
                        "tool_calls"
                ));

        AssistantToolPlanner planner = new AssistantToolPlanner(aiChatService, aiConfigService, registry, objectMapper);
        AssistantToolPlan plan = planner.plan(new AssistantSession(), "帮我找点学习资料", null, AssistantStructuredIntent.empty());

        assertTrue(plan.hasUsablePlan());
        assertEquals("ASK_CLARIFICATION", plan.getReplyStrategy());
        assertNotNull(plan.getClarification());
        assertEquals("multiple", plan.getClarification().getSelectionMode());
        assertEquals(3, plan.getClarification().getOptions().size());
        assertEquals("开始筛选", plan.getClarification().getConfirmLabel());
    }

    @Test
    void modeResolverGuardsDestructiveAndSensitiveActions() {
        AssistantSessionStateSupport stateSupport = new AssistantSessionStateSupport(objectMapper, null);
        AssistantInteractionModeResolver resolver = new AssistantInteractionModeResolver(new AssistantTaskIntentParser(), stateSupport);

        for (String dangerous : List.of("帮我删除所有资料", "帮我清空笔记", "帮我修改密码", "帮我修改AI配置")) {
            AssistantStructuredIntent intent = AssistantStructuredIntent.empty();
            AssistantInteractionMode mode = resolver.resolve(new AssistantSession(), dangerous, intent, AssistantToolPlan.empty(), AssistantPendingDecision.unknown());
            assertEquals(AssistantInteractionMode.UNSUPPORTED, mode, "Should block: " + dangerous);
        }
    }

    @Test
    void materialBrowsePlansBothPersonalLibraryAndPublicResources() {
        AssistantToolExecutionSupport executionSupport = new AssistantToolExecutionSupport(
                new AssistantToolRegistry(List.of()),
                mock(AssistantModelPolicy.class)
        );
        List<AssistantToolExecutionSupport.PlannedTool> planned = executionSupport.planTools(
                new AssistantSession(), "帮我找 Python 相关资料", AssistantInteractionMode.MATERIAL_BROWSE);

        List<String> names = planned.stream().map(AssistantToolExecutionSupport.PlannedTool::toolName).toList();
        assertTrue(names.contains("material.list"));
        assertTrue(names.contains("study_resource.recommend"));
    }

    @Test
    void studyResourceActionImportsPublicResourceIntoLibrary() {
        StudyResourceService resourceService = mock(StudyResourceService.class);
        when(resourceService.detail(7L, 12L)).thenReturn(ResourceVO.builder()
                .id(12L).title("Think Python").subject("计算机").build());
        when(resourceService.importMaterial(7L, 12L)).thenReturn(88L);

        StudyResourceActionTool tool = new StudyResourceActionTool(resourceService, objectMapper);
        AssistantStructuredIntent intent = AssistantStructuredIntent.builder()
                .resourceAction("IMPORT").resourceId(12L).build();
        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "把资源 #12 导入资料库", null, intent));

        assertEquals("SUCCESS", result.status());
        assertTrue(result.summaryText().contains("Think Python"));
        assertTrue(result.toolResultJson().contains("\"materialId\":88"));
        verify(resourceService).importMaterial(7L, 12L);
    }

    @Test
    void studyCheckinToolExecutesTodayCheckin() {
        StudyCheckinService checkinService = mock(StudyCheckinService.class);
        when(checkinService.checkInToday(eq(7L), any())).thenReturn(DailyCheckinOverviewVO.builder()
                .today(java.time.LocalDate.of(2026, 12, 9)).checkedInToday(true).currentStreak(5).longestStreak(8).totalDays(12)
                .todayMoodTag("专注").todayStudyNote("完成链表复习").build());

        StudyCheckinTool tool = new StudyCheckinTool(checkinService, objectMapper);
        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "帮我今天打卡，状态专注", null, AssistantStructuredIntent.empty()));

        assertEquals("SUCCESS", result.status());
        assertTrue(result.summaryText().contains("连续打卡 5 天"));
        assertTrue(result.toolResultJson().contains("\"checkedInToday\":true"));
    }

    @Test
    void studyPlanAndNavigateToolsReturnStructuredPayloads() {
        StudyPlanService planService = mock(StudyPlanService.class);
        when(planService.getTodayOverview(7L, null, null)).thenReturn(StudyPlanTodayOverviewVO.builder()
                .activePlan(StudyPlanSummaryVO.builder().id(3L).title("期末冲刺").daysRemaining(7).progressPercent(40).build())
                .todayTotalTasks(2).todayCompletedTasks(1).streakDays(4)
                .todayTasks(List.of(StudyPlanTaskVO.builder().id(101L).title("精读第 3 章").status("PENDING").estimatedMinutes(25).build()))
                .build());

        StudyPlanTool planTool = new StudyPlanTool(planService, objectMapper);
        AssistantTool.ToolExecutionResult planRes = planTool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "看看今天的学习计划", null, AssistantStructuredIntent.empty()));
        assertEquals("SUCCESS", planRes.status());
        assertTrue(planRes.toolResultJson().contains("精读第 3 章"));

        AppNavigateTool navTool = new AppNavigateTool(objectMapper);
        AssistantTool.ToolExecutionResult navRes = navTool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "打开错题本", null, AssistantStructuredIntent.empty()));
        assertEquals("SUCCESS", navRes.status());
        assertTrue(navRes.toolResultJson().contains("/wrong-questions"));

        AssistantTool.ToolExecutionResult blockedNav = navTool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "跳去后台", null,
                AssistantStructuredIntent.builder().navigateTarget("ai_config").build()));
        assertFalse("SUCCESS".equals(blockedNav.status()));
    }
}
