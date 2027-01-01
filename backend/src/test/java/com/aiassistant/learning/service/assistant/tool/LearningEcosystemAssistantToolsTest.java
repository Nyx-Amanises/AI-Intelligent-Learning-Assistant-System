package com.aiassistant.learning.service.assistant.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.note.PersonalNoteCreateRequest;
import com.aiassistant.learning.dto.note.PersonalNotePageQuery;
import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.PersonalNoteService;
import com.aiassistant.learning.service.QuestionSetService;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.service.assistant.AssistantInteractionMode;
import com.aiassistant.learning.service.assistant.AssistantInteractionModeResolver;
import com.aiassistant.learning.service.assistant.AssistantPendingDecision;
import com.aiassistant.learning.service.assistant.AssistantSessionStateSupport;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser;
import com.aiassistant.learning.service.assistant.AssistantTool;
import com.aiassistant.learning.service.assistant.AssistantToolPlan;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.note.PersonalNoteVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionKnowledgePointVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

/**
 * 个人笔记 / 错题本 / 学习资源库 Agent 工具及意图路由单元测试。
 */
class LearningEcosystemAssistantToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void personalNoteToolShouldSearchUserNotesByKeyword() {
        PersonalNoteService noteService = Mockito.mock(PersonalNoteService.class);
        AssistantMessageMapper messageMapper = Mockito.mock(AssistantMessageMapper.class);
        PersonalNoteTool tool = new PersonalNoteTool(noteService, messageMapper, objectMapper);

        PersonalNoteVO note = new PersonalNoteVO();
        note.setId(18L);
        note.setTitle("TCP 三次握手与四次挥手");
        note.setNotebookName("计算机网络");
        note.setContentText("三次握手用于同步序列号并确认双方收发能力正常。");
        when(noteService.page(eq(7L), any(PersonalNotePageQuery.class))).thenReturn(
                PageVO.<PersonalNoteVO>builder().current(1L).size(8L).total(1L).pages(1L).records(List.of(note)).build()
        );

        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "帮我查找关于 TCP 的个人笔记", "gpt-test", AssistantStructuredIntent.empty()
        ));

        assertEquals("SUCCESS", result.status());
        assertEquals("note.personal", result.toolName());
        assertTrue(result.summaryText().contains("笔记 #18"));
        assertTrue(result.summaryText().contains("TCP 三次握手与四次挥手"));
        ArgumentCaptor<PersonalNotePageQuery> queryCaptor = ArgumentCaptor.forClass(PersonalNotePageQuery.class);
        verify(noteService).page(eq(7L), queryCaptor.capture());
        assertEquals("TCP", queryCaptor.getValue().getKeyword());
    }

    @Test
    void personalNoteToolShouldSaveLatestAssistantExplanationAsNote() {
        PersonalNoteService noteService = Mockito.mock(PersonalNoteService.class);
        AssistantMessageMapper messageMapper = Mockito.mock(AssistantMessageMapper.class);
        PersonalNoteTool tool = new PersonalNoteTool(noteService, messageMapper, objectMapper);

        AssistantSession session = new AssistantSession();
        session.setId(99L);
        session.setCurrentMaterialId(12L);

        AssistantMessage latest = new AssistantMessage();
        latest.setId(501L);
        latest.setRole("ASSISTANT");
        latest.setContentText("## 事务隔离级别\n脏读、不可重复读与幻读分别对应不同锁与 MVCC 机制。");
        when(messageMapper.selectOne(any())).thenReturn(latest);

        PersonalNoteVO created = new PersonalNoteVO();
        created.setId(42L);
        created.setTitle("事务隔离级别");
        created.setSourceType("MATERIAL");
        when(noteService.create(eq(7L), any(PersonalNoteCreateRequest.class))).thenReturn(created);

        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, session, "把刚才的讲解一键写入笔记", "gpt-test", AssistantStructuredIntent.empty()
        ));

        assertEquals("SUCCESS", result.status());
        assertTrue(result.summaryText().contains("个人笔记 #42"));
        ArgumentCaptor<PersonalNoteCreateRequest> captor = ArgumentCaptor.forClass(PersonalNoteCreateRequest.class);
        verify(noteService).create(eq(7L), captor.capture());
        assertEquals("事务隔离级别", captor.getValue().getTitle());
        assertEquals("MATERIAL", captor.getValue().getSourceType());
        assertEquals(12L, captor.getValue().getSourceId());
        assertNotNull(captor.getValue().getClientKey());
        assertTrue(captor.getValue().getContentJson().contains("\"type\":\"doc\""));
    }

    @Test
    void wrongQuestionToolShouldAnalyzeHighFrequencyMistakesAndRecommendResources() {
        WrongQuestionService wrongQuestionService = Mockito.mock(WrongQuestionService.class);
        StudyResourceService resourceService = Mockito.mock(StudyResourceService.class);
        WrongQuestionTool tool = new WrongQuestionTool(wrongQuestionService, resourceService, objectMapper);

        WrongQuestionVO wrong = WrongQuestionVO.builder()
                .answerId(301L)
                .questionId(88L)
                .sessionId(15L)
                .questionType("SINGLE")
                .knowledgePoint("B+树索引")
                .stemText("为什么 InnoDB 聚簇索引选用 B+ 树而不是 B 树？")
                .userAnswer("A")
                .correctAnswer("C")
                .reviewComment("混淆了非叶子节点是否存储行数据")
                .answerAnalysis("B+ 树非叶子节点只存索引键，扇出更大且叶子节点形成有序链表。")
                .build();
        when(wrongQuestionService.analyzeWrongQuestions(eq(7L), any(WrongQuestionPageQuery.class))).thenReturn(
                new WrongQuestionService.Analysis(
                        PageVO.<WrongQuestionVO>builder().current(1L).size(8L).total(6L).pages(1L).records(List.of(wrong)).build(),
                        List.of(new WrongQuestionKnowledgePointVO("并发控制", 2L),
                                new WrongQuestionKnowledgePointVO("B+树索引", 4L))));
        ResourceVO rec = ResourceVO.builder()
                .id(66L)
                .title("数据库系统概论（索引与查询优化）")
                .subject("数据库")
                .recommendationReason("知识点：B+树索引")
                .knowledgePoints(List.of("B+树索引", "聚簇索引"))
                .build();
        when(resourceService.recommendations(7L, "B+树索引", 4)).thenReturn(List.of(rec));

        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "分析我的高频错因并推荐对应课程资源", "gpt-test", AssistantStructuredIntent.empty()
        ));

        assertEquals("SUCCESS", result.status());
        assertEquals("wrong_question.analyze", result.toolName());
        assertTrue(result.summaryText().contains("B+树索引（4 道错题）"));
        assertTrue(result.summaryText().contains("数据库系统概论（索引与查询优化）"));
        assertTrue(result.toolResultJson().contains("\"focusKnowledgePoint\":\"B+树索引\""));
    }

    @Test
    void wrongQuestionAnalysisDoesNotBroadenAnEmptyTopicOrUseTheTaskTitle() throws Exception {
        WrongQuestionService service = Mockito.mock(WrongQuestionService.class);
        StudyResourceService resources = Mockito.mock(StudyResourceService.class);
        WrongQuestionTool tool = new WrongQuestionTool(service, resources, objectMapper);
        when(service.analyzeWrongQuestions(eq(7L), any(WrongQuestionPageQuery.class))).thenReturn(
                new WrongQuestionService.Analysis(PageVO.<WrongQuestionVO>builder()
                        .total(0L).records(List.of()).build(), List.of()));
        String message = "根据《数据结构》给我出几道高频错题";
        var intent = AssistantStructuredIntent.builder().semanticPlan(true).wrongQuestionKeyword("二叉树").build();
        var result = tool.execute(new AssistantTool.ToolContext(7L, new AssistantSession(), message, "gpt-test", intent));

        assertEquals("SUCCESS", result.status());
        assertTrue(result.summaryText().contains("没有找到与「二叉树」相关的错题"));
        var json = objectMapper.readTree(result.toolResultJson());
        assertEquals(0, json.get("totalWrongQuestions").asInt());
        assertTrue(json.get("topKnowledgePoints").isEmpty());
        assertTrue(json.get("recommendedResources").isEmpty());

        var allTopics = AssistantStructuredIntent.builder().semanticPlan(true).build();
        tool.execute(new AssistantTool.ToolContext(7L, new AssistantSession(), message, "gpt-test", allTopics));
        var queries = ArgumentCaptor.forClass(WrongQuestionPageQuery.class);
        verify(service, Mockito.times(2)).analyzeWrongQuestions(eq(7L), queries.capture());
        assertEquals("二叉树", queries.getAllValues().get(0).getKeyword());
        assertNull(queries.getAllValues().get(1).getKeyword());
        Mockito.verifyNoInteractions(resources);
    }

    @Test
    void studyResourceToolShouldRecommendTextbooksAndChaptersForWeakPoints() {
        StudyResourceService resourceService = Mockito.mock(StudyResourceService.class);
        KnowledgeMasteryService masteryService = Mockito.mock(KnowledgeMasteryService.class);
        StudyResourceTool tool = new StudyResourceTool(resourceService, masteryService, objectMapper);

        when(masteryService.overview(eq(7L), any(KnowledgeMasteryQuery.class))).thenReturn(
                KnowledgeMasteryOverviewVO.builder()
                        .weakestPoints(List.of(KnowledgeMasteryItemVO.builder()
                                .knowledgePoint("虚拟内存与页面置换")
                                .masteryPercent(42)
                                .assessmentEligible(true)
                                .build()))
                        .build()
        );
        ResourceVO summaryResource = ResourceVO.builder()
                .id(91L)
                .title("操作系统原理精讲教材")
                .subject("操作系统")
                .resourceKind("TEXTBOOK")
                .recommendationReason("薄弱知识点：虚拟内存与页面置换")
                .knowledgePoints(List.of("虚拟内存与页面置换", "分页机制"))
                .build();
        ResourceVO detailResource = ResourceVO.builder()
                .id(91L)
                .title("操作系统原理精讲教材")
                .contentText("# 第1章 进程管理\n内容...\n## 第4章 虚拟内存与页面置换\nLRU 与 Clock 算法。\n### 4.2 缺页中断处理\n流程。")
                .build();
        when(resourceService.recommendations(7L, null, 6)).thenReturn(List.of(summaryResource));
        when(resourceService.detail(7L, 91L, true, false)).thenReturn(detailResource);

        AssistantTool.ToolExecutionResult result = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "按我的薄弱知识点推荐资源库教材与章节", "gpt-test", AssistantStructuredIntent.empty()
        ));

        assertEquals("SUCCESS", result.status());
        assertEquals("study_resource.recommend", result.toolName());
        assertTrue(result.summaryText().contains("虚拟内存与页面置换"));
        assertTrue(result.summaryText().contains("操作系统原理精讲教材"));
        assertTrue(result.summaryText().contains("第4章 虚拟内存与页面置换"));
        verify(resourceService).recommendations(eq(7L), isNull(), eq(6));
    }

    @Test
    void studyResourceToolShouldNormalizeModifierPhrasesAndFallbackToCoreSubject() {
        StudyResourceService resourceService = Mockito.mock(StudyResourceService.class);
        KnowledgeMasteryService masteryService = Mockito.mock(KnowledgeMasteryService.class);
        StudyResourceTool tool = new StudyResourceTool(resourceService, masteryService, objectMapper);

        ResourceVO osBook = ResourceVO.builder()
                .id(108L)
                .title("现代操作系统")
                .subject("计算机科学")
                .coverUrl("/open-books/os/cover.webp")
                .resourceKind("TEXTBOOK")
                .build();
        when(resourceService.page(eq(7L), any())).thenAnswer(invocation -> {
            com.aiassistant.learning.dto.resource.ResourcePageQuery q = invocation.getArgument(1);
            if ("操作系统".equals(q.getKeyword()) && q.getSubject() == null) {
                return PageVO.<ResourceVO>builder()
                        .current(1L).size(6L).total(1L).pages(1L)
                        .records(List.of(osBook))
                        .build();
            }
            return PageVO.<ResourceVO>builder().current(1L).size(6L).total(0L).pages(0L).records(List.of()).build();
        });

        // 1) 自然语言带「考研复习资料」后缀应直接抽取核心主题「操作系统」
        AssistantTool.ToolExecutionResult naturalResult = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "我想找一份关于操作系统的考研复习资料", "gpt-test", AssistantStructuredIntent.empty()
        ));
        assertEquals("SUCCESS", naturalResult.status());
        assertTrue(naturalResult.summaryText().contains("现代操作系统"));
        assertTrue(naturalResult.toolResultJson().contains("/open-books/os/cover.webp"));

        // 2) 结构化意图带有多词关键词「操作系统 考研复习」且学科不匹配时应降级到核心词「操作系统」
        AssistantStructuredIntent multiTermIntent = AssistantStructuredIntent.builder()
                .resourceKeyword("操作系统 考研复习")
                .resourceSubject("计算机")
                .build();
        AssistantTool.ToolExecutionResult fallbackResult = tool.execute(new AssistantTool.ToolContext(
                7L, new AssistantSession(), "我想找一份关于操作系统的考研复习资料", "gpt-test", multiTermIntent
        ));
        assertEquals("SUCCESS", fallbackResult.status());
        assertTrue(fallbackResult.summaryText().contains("现代操作系统"));
    }

    @Test
    void modeResolverShouldRouteNoteWrongQuestionAndResourceQueries() {
        AssistantSessionStateSupport sessionState = new AssistantSessionStateSupport(
                objectMapper, Mockito.mock(QuestionSetService.class)
        );
        AssistantInteractionModeResolver resolver = new AssistantInteractionModeResolver(new AssistantTaskIntentParser(), sessionState);

        assertEquals(
                AssistantInteractionMode.NOTE_ACTION,
                resolver.resolve(new AssistantSession(), "把刚才的讲解写入个人笔记",
                        AssistantStructuredIntent.empty(), AssistantToolPlan.empty(), AssistantPendingDecision.unknown())
        );
        assertEquals(
                AssistantInteractionMode.WRONG_QUESTION_ANALYSIS,
                resolver.resolve(new AssistantSession(), "分析我的错题本高频错因",
                        AssistantStructuredIntent.empty(), AssistantToolPlan.empty(), AssistantPendingDecision.unknown())
        );
        assertEquals(
                AssistantInteractionMode.RESOURCE_RECOMMEND,
                resolver.resolve(new AssistantSession(), "按薄弱知识点从学习资源库推荐教材",
                        AssistantStructuredIntent.empty(), AssistantToolPlan.empty(), AssistantPendingDecision.unknown())
        );
    }
}
