package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.plan.StudyPlanGenerateRequest;
import com.aiassistant.learning.dto.plan.StudyPlanTaskStatusRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyPlan;
import com.aiassistant.learning.entity.StudyPlanTask;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyPlanMapper;
import com.aiassistant.learning.mapper.StudyPlanTaskMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.LearningAnalyticsService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.aiassistant.learning.vo.analytics.LearningAnalyticsOverviewVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.plan.StudyPlanDetailVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StudyPlanServiceImplTest {

    @Mock
    private StudyPlanMapper planMapper;
    @Mock
    private StudyPlanTaskMapper taskMapper;
    @Mock
    private StudyMaterialService studyMaterialService;
    @Mock
    private MaterialSegmentMapper materialSegmentMapper;
    @Mock
    private KnowledgeMasteryService knowledgeMasteryService;
    @Mock
    private WrongQuestionService wrongQuestionService;
    @Mock
    private LearningAnalyticsService learningAnalyticsService;
    @Mock
    private AiConfigService aiConfigService;
    @Mock
    private AiChatService aiChatService;

    private StudyPlanServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new StudyPlanServiceImpl(
                planMapper,
                taskMapper,
                studyMaterialService,
                materialSegmentMapper,
                knowledgeMasteryService,
                wrongQuestionService,
                learningAnalyticsService,
                aiConfigService,
                aiChatService,
                new ObjectMapper()
        );
    }

    @Test
    void generatePlanRejectsPastExamDate() {
        StudyPlanGenerateRequest req = new StudyPlanGenerateRequest();
        req.setTargetExamDate(LocalDate.now().minusDays(1));
        assertThrows(BusinessException.class, () -> service.generatePlan(7L, req));
    }

    @Test
    void generatePlanUsesChaptersWeakPointsAndWrongQuestionsInMockMode() {
        StudyMaterial material = new StudyMaterial();
        material.setId(20L);
        material.setUserId(7L);
        material.setTitle("操作系统期末复习");
        when(studyMaterialService.getOne(any())).thenReturn(material);

        MaterialSegment seg1 = new MaterialSegment();
        seg1.setSectionTitle("第1章 进程与线程");
        MaterialSegment seg2 = new MaterialSegment();
        seg2.setSectionTitle("第2章 内存分页与虚拟存储");
        when(materialSegmentMapper.selectList(any())).thenReturn(List.of(seg1, seg2));

        KnowledgeMasteryItemVO weakKp = KnowledgeMasteryItemVO.builder()
                .knowledgePoint("死锁预防与避免")
                .masteryPercent(55)
                .wrongCount(3)
                .build();
        when(knowledgeMasteryService.overview(eq(7L), any()))
                .thenReturn(KnowledgeMasteryOverviewVO.builder()
                        .page(PageVO.<KnowledgeMasteryItemVO>builder().records(List.of(weakKp)).total(1L).build())
                        .build());
        when(wrongQuestionService.pageWrongQuestions(eq(7L), any()))
                .thenReturn(PageVO.<WrongQuestionVO>builder().records(List.of()).total(10L).build());
        when(learningAnalyticsService.overview(eq(7L), any()))
                .thenReturn(LearningAnalyticsOverviewVO.builder().averageAccuracyRate(new BigDecimal("68")).build());
        when(aiConfigService.getConfig(7L)).thenReturn(AiConfigVO.builder().enabled(true).mockMode(true).build());
        when(planMapper.selectList(any())).thenReturn(List.of());

        AtomicLong planIds = new AtomicLong(100);
        when(planMapper.insert(any(StudyPlan.class))).thenAnswer(inv -> {
            StudyPlan p = inv.getArgument(0);
            p.setId(planIds.getAndIncrement());
            return 1;
        });
        AtomicLong taskIds = new AtomicLong(1000);
        List<StudyPlanTask> savedTasks = new ArrayList<>();
        when(taskMapper.insert(any(StudyPlanTask.class))).thenAnswer(inv -> {
            StudyPlanTask t = inv.getArgument(0);
            t.setId(taskIds.getAndIncrement());
            savedTasks.add(t);
            return 1;
        });

        StudyPlanGenerateRequest req = new StudyPlanGenerateRequest();
        req.setMaterialId(20L);
        req.setTargetExamDate(LocalDate.now().plusDays(6));
        req.setDailyMinutes(90);

        StudyPlanDetailVO detail = service.generatePlan(7L, req);

        assertEquals("MOCK", detail.getPlan().getGenerationMode());
        assertEquals(7 * 3, savedTasks.size());
        assertEquals(1, detail.getWeeks().size());
        assertEquals(7, detail.getWeeks().get(0).getDays().size());
        assertTrue(savedTasks.stream().anyMatch(t -> StudyPlanServiceImpl.TASK_READ_CHAPTER.equals(t.getTaskType())));
        assertTrue(savedTasks.stream().anyMatch(t -> StudyPlanServiceImpl.TASK_WRONG_REVIEW.equals(t.getTaskType())));
        assertTrue(savedTasks.stream().anyMatch(t -> StudyPlanServiceImpl.TASK_TOPIC_QUIZ.equals(t.getTaskType())
                && "死锁预防与避免".equals(t.getKnowledgePoint())));
    }

    @Test
    void generatePlanUsesLiveAiJsonWhenEnabled() {
        when(knowledgeMasteryService.overview(eq(7L), any())).thenReturn(null);
        when(wrongQuestionService.pageWrongQuestions(eq(7L), any())).thenReturn(null);
        when(learningAnalyticsService.overview(eq(7L), any())).thenReturn(null);
        when(planMapper.selectList(any())).thenReturn(List.of());
        when(aiConfigService.getConfig(7L))
                .thenReturn(AiConfigVO.builder().enabled(true).mockMode(false).defaultModel("deepseek-chat").build());
        when(aiChatService.chat(anyString(), anyString(), eq("deepseek-chat"), any())).thenReturn("""
                {
                  "strategySummary": "优先夯实图论与动态规划，最后两天全真模拟。",
                  "days": [
                    {
                      "dayOffset": 0,
                      "tasks": [
                        {"taskType": "READ_CHAPTER", "title": "精读最短路径算法", "detail": "重点对比 Dijkstra 与 Floyd", "estimatedMinutes": 25, "knowledgePoint": "最短路径"},
                        {"taskType": "TOPIC_QUIZ", "title": "刷 6 道图论专项题", "detail": "限时 20 分钟完成", "estimatedMinutes": 20, "knowledgePoint": "最短路径"}
                      ]
                    }
                  ]
                }
                """);
        when(planMapper.insert(any(StudyPlan.class))).thenAnswer(inv -> {
            ((StudyPlan) inv.getArgument(0)).setId(201L);
            return 1;
        });
        AtomicLong ids = new AtomicLong(1);
        when(taskMapper.insert(any(StudyPlanTask.class))).thenAnswer(inv -> {
            ((StudyPlanTask) inv.getArgument(0)).setId(ids.getAndIncrement());
            return 1;
        });

        StudyPlanGenerateRequest req = new StudyPlanGenerateRequest();
        req.setTitle("算法突击计划");
        req.setTargetExamDate(LocalDate.now().plusDays(3));
        req.setDailyMinutes(60);

        StudyPlanDetailVO detail = service.generatePlan(7L, req);

        assertEquals("LIVE", detail.getPlan().getGenerationMode());
        assertEquals("优先夯实图论与动态规划，最后两天全真模拟。", detail.getPlan().getStrategySummary());
        assertEquals("精读最短路径算法", detail.getTodayTasks().get(0).getTitle());
    }

    @Test
    void updateTaskStatusMarksPlanCompletedWhenAllTasksDone() {
        StudyPlanTask task = new StudyPlanTask();
        task.setId(501L);
        task.setPlanId(300L);
        task.setUserId(7L);
        task.setPlanDate(LocalDate.now());
        task.setStatus(StudyPlanServiceImpl.TASK_STATUS_PENDING);

        StudyPlan plan = new StudyPlan();
        plan.setId(300L);
        plan.setUserId(7L);
        plan.setStatus(StudyPlanServiceImpl.PLAN_STATUS_ACTIVE);

        when(taskMapper.selectOne(any())).thenReturn(task);
        when(planMapper.selectById(300L)).thenReturn(plan);
        when(taskMapper.selectList(any())).thenReturn(List.of(task));

        StudyPlanTaskStatusRequest req = new StudyPlanTaskStatusRequest();
        req.setStatus("COMPLETED");
        StudyPlanTaskVO result = service.updateTaskStatus(7L, 501L, req);

        assertEquals("COMPLETED", result.getStatus());
        assertNotNull(result.getCompletedAt());
        assertEquals(StudyPlanServiceImpl.PLAN_STATUS_COMPLETED, plan.getStatus());
        verify(planMapper).updateById(plan);
    }
}
