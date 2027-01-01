package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.practice.PracticeAnswerRequest;
import com.aiassistant.learning.dto.practice.PracticeStartRequest;
import com.aiassistant.learning.dto.practice.PracticeSubmitRequest;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.ai.AiTaskDetailVO;
import com.aiassistant.learning.vo.practice.PracticeAnswerVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.practice.PracticeReviewStatusVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PracticeServiceImpl 单元测试：开始练习、提交判分、简答题 AI/规则评分、会话维护。
 */
class PracticeServiceImplTest {

    private static final long USER_ID = 7L;
    private static final long QUESTION_SET_ID = 91L;
    private static final long MATERIAL_ID = 42L;

    private final PracticeSessionMapper sessions = mock(PracticeSessionMapper.class);
    private final PracticeAnswerMapper answers = mock(PracticeAnswerMapper.class);
    private final QuestionSetMapper questionSets = mock(QuestionSetMapper.class);
    private final QuestionItemMapper questionItems = mock(QuestionItemMapper.class);
    private final AiConfigService aiConfigService = mock(AiConfigService.class);
    private final AiChatService aiChatService = mock(AiChatService.class);
    private final RetrievalService retrievalService = mock(RetrievalService.class);
    private final AiTaskService tasks = mock(AiTaskService.class);
    private final PracticeAssistantCleanup assistantCleanup = mock(PracticeAssistantCleanup.class);
    private final PracticeServiceImpl service = new PracticeServiceImpl(
            sessions,
            answers,
            questionSets,
            questionItems,
            aiConfigService,
            aiChatService,
            retrievalService,
            new ObjectMapper(),
            tasks,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            assistantCleanup
    );

    /** 模拟数据库中已保存的答案行。 */
    private final List<PracticeAnswer> storedAnswers = new ArrayList<>();
    private final AtomicLong answerIdSequence = new AtomicLong(1);

    @BeforeAll
    static void initializeTableMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "practice-service-test");
        TableInfoHelper.initTableInfo(assistant, PracticeSession.class);
        TableInfoHelper.initTableInfo(assistant, PracticeAnswer.class);
        TableInfoHelper.initTableInfo(assistant, QuestionSet.class);
        TableInfoHelper.initTableInfo(assistant, QuestionItem.class);
    }

    @BeforeEach
    void setUpMappers() {
        when(answers.insert(any(PracticeAnswer.class))).thenAnswer(invocation -> {
            PracticeAnswer answer = invocation.getArgument(0);
            answer.setId(answerIdSequence.getAndIncrement());
            storedAnswers.add(answer);
            return 1;
        });
        when(answers.selectList(any())).thenAnswer(invocation -> new ArrayList<>(storedAnswers));
        when(sessions.insert(any(PracticeSession.class))).thenAnswer(invocation -> {
            PracticeSession session = invocation.getArgument(0);
            session.setId(501L);
            return 1;
        });
        when(retrievalService.retrieveMaterialSegments(any(), any(), any(), any())).thenReturn(List.of());
        when(tasks.submitPracticeReviewTask(USER_ID, 501L)).thenReturn(AiTaskDetailVO.builder().id(74L).build());
    }

    @Test
    void startPracticeCreatesAnInProgressSessionWithScoreTotals() {
        QuestionSet source = questionSet("PUBLISHED");
        source.setGenerationMode("MOCK");
        when(questionSets.selectOne(any())).thenReturn(source);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5), judge(2L, "TRUE", 3)));
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(QUESTION_SET_ID);

        PracticeDetailVO detail = service.startPractice(USER_ID, request);

        ArgumentCaptor<PracticeSession> saved = ArgumentCaptor.forClass(PracticeSession.class);
        verify(sessions).insert(saved.capture());
        assertEquals("IN_PROGRESS", saved.getValue().getSessionStatus());
        assertEquals(2, saved.getValue().getTotalQuestions());
        assertEquals(8, saved.getValue().getTotalScore());
        assertEquals(MATERIAL_ID, saved.getValue().getMaterialId());
        assertEquals(501L, detail.getSessionId());
        assertEquals("MOCK", detail.getGenerationMode());
        assertEquals("MOCK", saved.getValue().getGenerationMode());
        assertEquals(MATERIAL_ID, detail.getMaterialId());
        assertNull(detail.getQuestionIds(), "整套练习不应被标识为专项重做");
        assertEquals(2, detail.getAnswers().size());
        assertNull(detail.getAnswers().get(0).getUserAnswer());
    }

    @Test
    void aQuestionEditedAfterStartCannotChangeGradesHistoryOrReassignKnowledgePoints() {
        QuestionItem original = single(1L, "A", 10);
        original.setKnowledgePoint("原知识点");
        original.setCreatedAt(LocalDateTime.now());
        when(questionSets.selectOne(any())).thenReturn(questionSet("PUBLISHED"));
        when(questionItems.selectList(any())).thenReturn(List.of(original));
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(QUESTION_SET_ID);
        service.startPractice(USER_ID, request);
        ArgumentCaptor<PracticeSession> saved = ArgumentCaptor.forClass(PracticeSession.class);
        verify(sessions).insert(saved.capture());
        when(sessions.selectOne(any())).thenReturn(saved.getValue());
        original.setCorrectAnswer("B");
        original.setScore(5);
        original.setKnowledgePoint("新知识点");
        original.setStemText("改过的题目");

        PracticeDetailVO result = service.submitPractice(USER_ID, submitRequest(answer(1L, "A")));
        PracticeDetailVO history = service.getPracticeDetail(USER_ID, result.getSessionId());

        assertTrue(history.isQuestionSnapshotAvailable());
        assertEquals(10, result.getTotalScore());
        assertEquals(10, history.getObtainedScore());
        assertEquals("A", history.getAnswers().get(0).getCorrectAnswer());
        assertEquals("题目 1", history.getAnswers().get(0).getStemText());
        assertEquals(10, storedAnswers.get(0).getScoreSnapshot());
        assertEquals("原知识点", storedAnswers.get(0).getKnowledgePointSnapshot());
        verify(questionItems).selectList(any());
        verifyNoInteractions(tasks, retrievalService);
    }

    @Test
    void anUnansweredShortQuestionDoesNotScheduleOrRetrieve() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "参考答案", 10)));
        PracticeDetailVO result = service.submitPractice(USER_ID, submitRequest(answer(3L, "")));
        assertNull(result.getReviewTaskId());
        verifyNoInteractions(tasks, retrievalService);
    }

    @Test
    void noReviewRunsForAnotherOwnerOrASupersededTask() {
        PracticeSession session = inProgressSession();
        session.setSessionStatus("SUBMITTED");
        session.setReviewTaskId(75L);
        when(sessions.selectOne(any())).thenReturn(null, session);
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.reviewPendingShortAnswersNow(USER_ID, 501L, 74L)).getCode());
        assertThrows(BusinessException.class, () -> service.reviewPendingShortAnswersNow(USER_ID, 501L, 74L));
        verifyNoInteractions(answers, questionItems, retrievalService, aiChatService);
    }

    @Test
    void reviewSourcesAreRetrievedOnceAndNeverReplacedByLaterLookups() {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "参考答案", 10)));
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"score\":7,\"correct\":true,\"comment\":\"基本正确\"}");
        when(retrievalService.retrieveMaterialSegments(any(), any(), any(), any()))
                .thenReturn(List.of(new RetrievedSegment(11L, 3, 6, "章节", "评分依据", "", 0.9)));

        PracticeDetailVO pending = service.submitPractice(USER_ID, submitRequest(answer(3L, "答案")));
        assertTrue(pending.getAnswers().get(0).getSourceSegments().isEmpty());
        verifyNoInteractions(retrievalService);
        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), pending.getReviewTaskId());
        for (int i = 0; i < 2; i++) {
            var sources = service.getPracticeDetail(USER_ID, session.getId()).getAnswers().get(0).getSourceSegments();
            assertEquals("评分依据", sources.get(0).getContentText());
            assertEquals(6, sources.get(0).getPageNo());
        }
        verify(retrievalService).retrieveMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyString(), any());
    }

    @Test
    void detailDistinguishesAnUnsubmittedPaperFromAnswersWaitingForReview() {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(
                single(1L, "A", 5), question(3L, "SHORT", "参考答案", 10)));

        var draft = service.getPracticeDetail(USER_ID, session.getId()).getAnswers();
        assertEquals("规则判定：待提交", draft.get(0).getReviewLabel());
        assertEquals("AI 判分：待提交", draft.get(1).getReviewLabel());
        assertNull(draft.get(1).getObtainedScore());
        assertTrue(draft.get(1).getSourceSegments().isEmpty());

        service.submitPractice(USER_ID, submitRequest(answer(1L, "a"), answer(3L, "学生答案")));
        when(sessions.selectPendingReviews(USER_ID, List.of(session.getId()))).thenReturn(List.of(
                new PracticeSessionMapper.PendingReview(session.getId(), 1, 74L, "FAILED")));
        PracticeDetailVO detail = service.getPracticeDetail(USER_ID, session.getId());

        assertEquals(5, detail.getObtainedScore());
        assertEquals("AI_PENDING", detail.getAnswers().get(1).getReviewMode());
        assertEquals("AI 评分中", detail.getAnswers().get(1).getReviewLabel());
        assertEquals(74L, detail.getReviewTaskId());
        assertEquals("FAILED", detail.getReviewTaskStatus());
        assertTrue(detail.isReviewRetryable());
        verify(tasks).submitPracticeReviewTask(USER_ID, session.getId());
        verifyNoInteractions(retrievalService, aiChatService, aiConfigService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"not-json", "[]", "[{\"contentText\":\"部分可读\"},null]"})
    void missingOrCorruptReviewEvidenceNeverTriggersANewSearch(String snapshot) {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        PracticeAnswer saved = storedAnswers.get(0);
        saved.setReviewMode("AI");
        saved.setObtainedScore(8);
        saved.setIsCorrect(1);
        saved.setReviewComment("原评语");
        saved.setSourceSegmentsJson(snapshot);

        PracticeAnswerVO answer = service.getPracticeDetail(USER_ID, session.getId()).getAnswers().get(0);

        assertTrue(answer.getSourceSegments().isEmpty());
        assertEquals("AI 判分：8/10", answer.getReviewLabel());
        assertEquals("原评语", answer.getReviewComment());
        verifyNoInteractions(retrievalService, aiChatService, aiConfigService, tasks);
    }

    @Test
    void invalidModelReplyKeepsTheSameRankedExcerptsWhenFallingBackToRules() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("光合作用", "光合作用");
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(retrievalService.retrieveMaterialSegments(any(), any(), any(), any())).thenReturn(List.of(
                new RetrievedSegment(11L, 1, 1, "目录", "附录索引", "", 0.99),
                new RetrievedSegment(12L, 2, 6, "概念", "光合作用的定义", "", 0.8),
                new RetrievedSegment(13L, 3, 7, "原理", "光合作用的过程", "", 0.8)));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"correct\":false,\"comment\":\"缺少分值\"}");

        assertTrue(service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L).isEmpty());
        PracticeAnswerVO answer = service.getPracticeDetail(USER_ID, session.getId()).getAnswers().get(0);

        assertEquals("RULE", answer.getReviewMode());
        assertEquals("规则评分：10/10", answer.getReviewLabel());
        assertTrue(answer.getReviewComment().contains("AI 判分失败"));
        var sources = answer.getSourceSegments();
        assertEquals(2, sources.size());
        assertEquals(12L, sources.get(0).getSegmentId());
        assertEquals(13L, sources.get(1).getSegmentId());
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(aiChatService).chat(anyString(), prompt.capture(), anyString(), anyDouble());
        assertTrue(prompt.getValue().contains(sources.get(0).getContentText()));
        assertTrue(prompt.getValue().contains(sources.get(1).getContentText()));
        assertFalse(prompt.getValue().contains("附录索引"));
        verify(retrievalService).retrieveMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyString(), any());
        verifyNoMoreInteractions(retrievalService);
    }

    @Test
    void unavailableEvidenceStillAllowsModelReviewWithoutSearchingAgainOnRead() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(retrievalService.retrieveMaterialSegments(any(), any(), any(), any()))
                .thenThrow(new BusinessException("检索暂不可用"));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"score\":6}");

        assertEquals(List.of("test-model"), service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L));
        PracticeAnswerVO answer = service.getPracticeDetail(USER_ID, session.getId()).getAnswers().get(0);

        assertEquals("AI 判分：6/10", answer.getReviewLabel());
        assertEquals(1, answer.getIsCorrect());
        assertTrue(answer.getSourceSegments().isEmpty());
        verify(retrievalService).retrieveMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyString(), any());
        verifyNoMoreInteractions(retrievalService);
    }

    @Test
    void startPracticeRejectsAQuestionSetWithoutQuestions() {
        when(questionSets.selectOne(any())).thenReturn(questionSet("PUBLISHED"));
        when(questionItems.selectList(any())).thenReturn(List.of());
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(QUESTION_SET_ID);

        assertThrows(BusinessException.class, () -> service.startPractice(USER_ID, request));

        verify(sessions, never()).insert(any(PracticeSession.class));
    }

    @Test
    void submitPracticeScoresObjectiveQuestionsAndParksShortAnswersForAi() {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(
                single(1L, "A", 5),
                judge(2L, "TRUE", 3),
                shortAnswer(3L, "光合作用把光能转化为化学能", 10)
        ));

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(
                answer(1L, "a"),
                answer(2L, "FALSE"),
                answer(3L, "把光能变成化学能")
        ));

        assertEquals("SUBMITTED", session.getSessionStatus());
        assertEquals(1, session.getCorrectCount());
        assertEquals(5, session.getObtainedScore());
        assertEquals(new BigDecimal("33.33"), session.getAccuracyRate());
        verify(answers).delete(any());
        verify(answers, times(3)).insert(any(PracticeAnswer.class));

        PracticeAnswerVO singleChoice = detail.getAnswers().get(0);
        assertEquals(1, singleChoice.getIsCorrect());
        assertEquals("RULE", singleChoice.getReviewMode());
        PracticeAnswerVO judgement = detail.getAnswers().get(1);
        assertEquals(0, judgement.getIsCorrect());
        assertEquals(0, judgement.getObtainedScore());
        PracticeAnswerVO pending = detail.getAnswers().get(2);
        assertEquals("AI_PENDING", pending.getReviewMode());
        assertEquals(0, pending.getObtainedScore());
        assertEquals(74L, detail.getReviewTaskId());
        verify(tasks).submitPracticeReviewTask(USER_ID, session.getId());
        verifyNoInteractions(aiChatService, retrievalService);
    }

    @ParameterizedTest
    @ValueSource(ints = {501, 5000})
    void submitPracticePreservesLongShortAnswersWithoutTrimming(int length) {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "参考答案", 10)));
        String userAnswer = " " + "答".repeat(length - 2) + "\n";

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(answer(3L, userAnswer)));

        assertEquals(length, userAnswer.length());
        assertEquals(userAnswer, storedAnswers.get(0).getUserAnswer());
        assertEquals(userAnswer, detail.getAnswers().get(0).getUserAnswer());
        assertEquals("AI_PENDING", storedAnswers.get(0).getReviewMode());
        assertEquals("SUBMITTED", session.getSessionStatus());
        verify(answers).insert(any(PracticeAnswer.class));
    }

    @Test
    void submitPracticePreservesSupplementaryUnicodeAtTheUtf16Limit() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "参考答案", 10)));
        String userAnswer = "😀".repeat(2500);

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(answer(3L, userAnswer)));

        assertEquals(5000, userAnswer.length());
        assertEquals(2500, userAnswer.codePointCount(0, userAnswer.length()));
        assertEquals(userAnswer, storedAnswers.get(0).getUserAnswer());
        assertEquals(userAnswer, detail.getAnswers().get(0).getUserAnswer());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ascii", "unicode"})
    void submitPracticeRejectsOverlongAnswerBeforeChangingAnyAnswerOrSession(String kind) {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5), shortAnswer(3L, "参考答案", 10)));
        PracticeAnswer previous = new PracticeAnswer();
        previous.setQuestionId(1L);
        previous.setUserAnswer("previous answer");
        storedAnswers.add(previous);
        String userAnswer = "unicode".equals(kind) ? "😀".repeat(2500) + "a" : "a".repeat(5001);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.submitPractice(USER_ID, submitRequest(answer(1L, "A"), answer(3L, userAnswer))));

        assertEquals(400, exception.getCode());
        assertTrue(exception.getMessage().contains("题目 ID 3"));
        assertTrue(exception.getMessage().contains("5000"));
        assertTrue(exception.getMessage().contains("5001"));
        assertEquals(List.of(previous), storedAnswers);
        assertEquals("previous answer", previous.getUserAnswer());
        assertEquals("IN_PROGRESS", session.getSessionStatus());
        assertNull(session.getSubmitTime());
        verifyNoInteractions(answers, aiChatService);
        verify(sessions, never()).updateById(any(PracticeSession.class));
    }

    @Test
    void aLaterDuplicateCannotHideAnOverlongAnswerFromValidation() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "参考答案", 10)));

        assertThrows(BusinessException.class, () -> service.submitPractice(USER_ID,
                submitRequest(answer(3L, "a".repeat(5001)), answer(3L, "替代答案"))));

        verifyNoInteractions(answers, aiChatService);
        verify(sessions, never()).updateById(any(PracticeSession.class));
    }

    @Test
    void reviewPendingShortAnswersFallsBackToRulesWhenAiIsInMockMode() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("光合作用把光能转化为化学能", "光合作用把光能转化为化学能");
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, true, "test-key"));

        assertEquals(List.of(), service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L));

        PracticeAnswer reviewed = storedAnswers.get(0);
        assertEquals("RULE", reviewed.getReviewMode());
        assertEquals(10, reviewed.getObtainedScore());
        assertEquals(1, reviewed.getIsCorrect());
        assertEquals(0, reviewed.getMarkedWrong());
        verify(answers).update(eq(reviewed), any());
        verifyNoInteractions(retrievalService);
        verify(sessions).updateById(session);
        assertEquals(10, session.getObtainedScore());
        assertEquals(1, session.getCorrectCount());
        assertEquals(new BigDecimal("100.00"), session.getAccuracyRate());
        verifyNoInteractions(aiChatService);
    }

    @ParameterizedTest
    @CsvSource({
            "光合作用的产物包括氧气和有机物, 的, 10, 0",
            "光合作用的产物包括氧气和有机物, 氧气。, 10, 0",
            "哈哈哈哈哈哈, 哈, 10, 0",
            "光合作用, 光合, 10, 4",
            "光合作用, 光合, 1, 0",
            "光合作用, 光合, 2, 0",
            "光能转化为化学能, 转化为化学能, 10, 7",
            "氧, 氧。, 10, 10",
            "42, 42, 10, 10",
            "E=mc², E = mc², 10, 10"
    })
    void ruleReviewScoresFragmentsByTheirShareOfTheReference(
            String reference, String response, int fullScore, int expectedScore
    ) {
        PracticeSession session = submittedSessionWithPendingShortAnswer(reference, response);
        session.setTotalScore(fullScore);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, reference, fullScore)));
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, true, "test-key"));

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);

        PracticeAnswer reviewed = storedAnswers.get(0);
        assertEquals("RULE", reviewed.getReviewMode());
        assertEquals(expectedScore, reviewed.getObtainedScore());
        boolean passed = expectedScore >= fullScore * 0.6;
        assertEquals(passed ? 1 : 0, reviewed.getIsCorrect());
        assertEquals(passed ? 0 : 1, reviewed.getMarkedWrong());
        assertEquals(expectedScore, session.getObtainedScore());
    }

    @Test
    void legacySingleQuestionKeepsTheOriginalMaximumForReviewAndHistory() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        session.setTotalScore(2);
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"score\":10,\"correct\":true,\"comment\":\"正确\"}");

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "改过的参考答案", 1)));
        PracticeDetailVO detail = service.getPracticeDetail(USER_ID, session.getId());

        assertFalse(detail.isQuestionSnapshotAvailable());
        assertEquals(2, detail.getTotalScore());
        assertEquals(2, detail.getObtainedScore());
        assertEquals(2, detail.getAnswers().get(0).getObtainedScore());
        assertEquals("AI 判分：2/2", detail.getAnswers().get(0).getReviewLabel());
    }

    @Test
    void legacyMultiQuestionHistoryDoesNotClaimCurrentScoresAreRecordedMaxima() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        session.setTotalQuestions(2);
        session.setObtainedScore(8);
        PracticeAnswer shortAnswer = storedAnswers.get(0);
        shortAnswer.setReviewMode("AI");
        shortAnswer.setObtainedScore(8);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, "新答案", 2), single(4L, "B", 5)));

        PracticeDetailVO detail = service.getPracticeDetail(USER_ID, session.getId());

        assertEquals("AI 判分：8 分", detail.getAnswers().get(0).getReviewLabel());
        assertEquals(8, detail.getObtainedScore());
        assertEquals(10, detail.getTotalScore());
        verifyNoInteractions(retrievalService, aiChatService);
    }

    @ParameterizedTest
    @CsvSource({"10,5,5", "8,2,5"})
    void legacyMultiQuestionReviewRejectsChangedTotalOrConflictingRecordedPoints(
            int currentShortScore, int currentObjectiveScore, int awardedObjectiveScore
    ) {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        session.setTotalQuestions(2);
        session.setObtainedScore(awardedObjectiveScore);
        PracticeAnswer objective = new PracticeAnswer();
        objective.setQuestionId(4L);
        objective.setReviewMode("RULE");
        objective.setObtainedScore(awardedObjectiveScore);
        storedAnswers.add(objective);
        when(questionItems.selectList(any())).thenReturn(List.of(
                shortAnswer(3L, "参考答案", currentShortScore), single(4L, "B", currentObjectiveScore)));

        assertThrows(BusinessException.class, () -> service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L));

        assertEquals(awardedObjectiveScore, session.getObtainedScore());
        assertEquals("AI_PENDING", storedAnswers.get(0).getReviewMode());
        verify(answers, never()).update(any(), any());
        verify(sessions, never()).updateById(any(PracticeSession.class));
        verifyNoInteractions(retrievalService, aiChatService, aiConfigService);
    }

    @Test
    void reviewPendingShortAnswersUsesTheModelVerdictWhenAiIsAvailable() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "学生答案");
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("```json\n{\"score\": 7, \"correct\": true, \"comment\": \"要点基本齐全\"}\n```");

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);

        PracticeAnswer reviewed = storedAnswers.get(0);
        assertEquals("AI", reviewed.getReviewMode());
        assertEquals(7, reviewed.getObtainedScore());
        assertEquals(1, reviewed.getIsCorrect());
        assertEquals("要点基本齐全", reviewed.getReviewComment());
        assertEquals(7, session.getObtainedScore());
    }

    @Test
    void reviewPendingShortAnswersFallsBackToRulesWhenTheModelCallFails() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "完全无关的内容");
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, false, "test-key"));
        when(aiChatService.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenThrow(new BusinessException(500, "调用 AI 接口失败"));

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);

        PracticeAnswer reviewed = storedAnswers.get(0);
        assertEquals("RULE", reviewed.getReviewMode());
        assertEquals(0, reviewed.getObtainedScore());
        assertEquals(0, reviewed.getIsCorrect());
        assertEquals(1, reviewed.getMarkedWrong());
        assertTrue(reviewed.getReviewComment().contains("AI 判分失败"));
    }

    @Test
    void reviewPendingShortAnswersDoesNothingWhenNothingIsPending() {
        PracticeSession session = inProgressSession();
        session.setSessionStatus("SUBMITTED");
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5)));
        PracticeAnswer ruleAnswer = new PracticeAnswer();
        ruleAnswer.setQuestionId(1L);
        ruleAnswer.setReviewMode("RULE");
        storedAnswers.add(ruleAnswer);

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);

        verify(answers, never()).update(any(), any());
        verify(sessions, never()).updateById(any(PracticeSession.class));
        verifyNoInteractions(aiConfigService, aiChatService);
    }

    @Test
    void waitForAiReviewReportsCompletionWhenNoAnswerIsPending() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(answers.selectCount(any())).thenReturn(0L);

        PracticeReviewStatusVO status = service.waitForAiReview(USER_ID, 501L, 1000L);

        assertTrue(status.getCompleted());
        assertFalse(status.getPending());
    }

    @Test
    void renamePracticeSessionValidatesTheName() {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);

        assertThrows(BusinessException.class, () -> service.renamePracticeSession(USER_ID, 501L, "   "));
        assertThrows(BusinessException.class, () -> service.renamePracticeSession(USER_ID, 501L, "x".repeat(201)));
        service.renamePracticeSession(USER_ID, 501L, "  期中复习  ");

        ArgumentCaptor<LambdaUpdateWrapper<PracticeSession>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(sessions).update(any(), update.capture());
        assertTrue(update.getValue().getSqlSet().contains("session_name="));
        assertFalse(update.getValue().getSqlSet().contains("session_status"));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("期中复习"));
        verify(sessions, never()).updateById(any(PracticeSession.class));
    }

    @Test
    void deletePracticeSessionRemovesAnswersBeforeTheSession() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());

        service.deletePracticeSession(USER_ID, 501L);

        verify(assistantCleanup).detach(USER_ID, null, List.of(501L));
        verify(answers).delete(any());
        verify(sessions).deleteById(501L);
    }

    @Test
    void sessionsOfOtherUsersAreReportedAsMissing() {
        when(sessions.selectOne(any())).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.getPracticeDetail(USER_ID, 501L));
        assertThrows(BusinessException.class, () -> service.deletePracticeSession(USER_ID, 501L));
        verify(assistantCleanup, never()).detach(any(), any(), any());
        assertThrows(BusinessException.class, () -> service.waitForAiReview(USER_ID, 501L, 1000L));
        verify(answers, never()).delete(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"A,C", "C,A", "ca", "c、a", "A C", "A,A,C"})
    void multipleChoiceScoresTheSameCompleteSetRegardlessOfOrder(String userAnswer) {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(question(1L, "MULTIPLE", "A,C", 5)));

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(answer(1L, userAnswer)));

        assertEquals(1, session.getCorrectCount());
        assertEquals(5, session.getObtainedScore());
        assertEquals("RULE", detail.getAnswers().get(0).getReviewMode());
        assertEquals(0, storedAnswers.get(0).getMarkedWrong());
        verifyNoInteractions(aiChatService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A", "A,B,C", "B,D", "A,C,E", "A,C?", "答案为 A,C", "A,C,"})
    void incompleteExtraOrMalformedMultipleAnswersReceiveNoPartialCredit(String userAnswer) {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(question(1L, "MULTIPLE", "A,C", 5)));

        service.submitPractice(USER_ID, submitRequest(answer(1L, userAnswer)));

        assertEquals(0, session.getCorrectCount());
        assertEquals(0, session.getObtainedScore());
        assertEquals(1, storedAnswers.get(0).getMarkedWrong());
    }

    @Test
    void legacyMultiTypeUsesSetBasedScoring() {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(questionItems.selectList(any())).thenReturn(List.of(question(1L, "MULTI", "AC", 5)));

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(answer(1L, "C,A")));

        assertEquals(1, detail.getAnswers().get(0).getIsCorrect());
        assertEquals(5, detail.getAnswers().get(0).getObtainedScore());
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "A,E", "bad answer", ""})
    void malformedMultipleReferencesCannotScoreAsCorrect(String reference) {
        when(sessions.selectOne(any())).thenReturn(inProgressSession());
        when(questionItems.selectList(any())).thenReturn(List.of(question(1L, "MULTIPLE", reference, 5)));

        PracticeDetailVO detail = service.submitPractice(USER_ID, submitRequest(answer(1L, reference)));

        assertEquals(0, detail.getAnswers().get(0).getIsCorrect());
        assertEquals(0, detail.getAnswers().get(0).getObtainedScore());
    }

    @Test
    void selectedPracticeCreatesANewSessionAndKeepsItsScopeOnRefreshAndSubmission() {
        when(questionSets.selectOne(any())).thenReturn(questionSet("PUBLISHED"));
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5), single(2L, "B", 8)));
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(QUESTION_SET_ID);
        request.setQuestionIds(List.of(2L));

        PracticeDetailVO started = service.startPractice(USER_ID, request);

        ArgumentCaptor<PracticeSession> saved = ArgumentCaptor.forClass(PracticeSession.class);
        verify(sessions).insert(saved.capture());
        PracticeSession session = saved.getValue();
        assertEquals("[2]", session.getQuestionIdsJson());
        assertEquals("光合作用 - 专项复习", session.getSessionName());
        assertEquals(List.of(2L), started.getQuestionIds());
        assertEquals(1, started.getAnswers().size());
        assertNull(started.getAnswers().get(0).getUserAnswer());
        assertEquals(8, started.getTotalScore());
        verifyNoInteractions(answers);
        verify(sessions, never()).updateById(any(PracticeSession.class));

        when(sessions.selectOne(any())).thenReturn(session);
        PracticeDetailVO refreshed = service.getPracticeDetail(USER_ID, session.getId());
        assertEquals(List.of(2L), refreshed.getQuestionIds());
        assertEquals(1, refreshed.getAnswers().size());

        PracticeDetailVO submitted = service.submitPractice(USER_ID, submitRequest(answer(2L, "B")));
        assertEquals(1, submitted.getTotalQuestions());
        assertEquals(8, submitted.getTotalScore());
        assertEquals(8, submitted.getObtainedScore());
        assertEquals(new BigDecimal("100.00"), submitted.getAccuracyRate());
        assertEquals(List.of(2L), storedAnswers.stream().map(PracticeAnswer::getQuestionId).toList());
    }

    @Test
    void invalidOrForeignSelectionCannotCreateAPractice() {
        when(questionSets.selectOne(any())).thenReturn(questionSet("PUBLISHED"));
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5)));
        List<List<Long>> invalidSelections = List.of(
                List.of(), List.of(0L), List.of(-1L), Arrays.asList((Long) null),
                List.of(1L, 1L), List.of(1L, 99L), java.util.Collections.nCopies(101, 1L));
        for (List<Long> ids : invalidSelections) {
            PracticeStartRequest request = new PracticeStartRequest();
            request.setQuestionSetId(QUESTION_SET_ID);
            request.setQuestionIds(ids);
            assertThrows(BusinessException.class, () -> service.startPractice(USER_ID, request));
        }
        verifyNoInteractions(sessions, answers);
    }

    @Test
    void anotherUsersQuestionSetCannotBeUsedEvenWithValidQuestionIds() {
        when(questionSets.selectOne(any())).thenReturn(null);
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(QUESTION_SET_ID);
        request.setQuestionIds(List.of(1L));

        assertThrows(BusinessException.class, () -> service.startPractice(USER_ID, request));

        verifyNoInteractions(questionItems, sessions, answers);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "[1,1]", "[0]", "[\"1\"]", "[1.5]", "[999999999999999999999]", "{}"})
    void invalidSavedScopeCannotExpandToTheWholeQuestionSet(String scope) {
        PracticeSession session = inProgressSession();
        session.setQuestionIdsJson(scope);
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5)));

        assertThrows(BusinessException.class, () -> service.getPracticeDetail(USER_ID, 501L));
        assertThrows(BusinessException.class, () -> service.submitPractice(USER_ID, submitRequest(answer(1L, "A"))));

        verifyNoInteractions(answers);
        verify(sessions, never()).updateById(any(PracticeSession.class));
    }

    @Test
    void submittingAnUnselectedQuestionDoesNotTouchPreviousAnswers() {
        PracticeSession session = inProgressSession();
        session.setQuestionIdsJson("[2]");
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5), single(2L, "B", 5)));

        assertThrows(BusinessException.class, () -> service.submitPractice(USER_ID, submitRequest(answer(1L, "A"))));

        verifyNoInteractions(answers);
        verify(sessions, never()).updateById(any(PracticeSession.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "B"})
    void aSecondSubmissionCannotReplaceTheOriginalAnswersScoreOrSubmissionTime(String firstAnswer) {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 5)));

        service.submitPractice(USER_ID, submitRequest(answer(1L, firstAnswer)));

        assertEquals("SUBMITTED", session.getSessionStatus());
        assertEquals("A".equals(firstAnswer) ? 5 : 0, session.getObtainedScore());
        verify(answers).delete(any());
        verify(answers).insert(any(PracticeAnswer.class));
        verify(sessions).updateById(any(PracticeSession.class));
        assertOwnedSubmissionLock();
        PracticeSession originalSession = copySession(session);
        List<PracticeAnswer> originalAnswers = copyAnswers(storedAnswers);
        // 仅清理调用记录，不替换数据；下面检查第二次请求不会发出任何答案或成绩写入。
        clearInvocations(sessions, answers, questionItems, questionSets, aiConfigService, aiChatService, retrievalService);

        BusinessException error = assertThrows(BusinessException.class, () -> service.submitPractice(USER_ID,
                submitRequest(answer(1L, "A".equals(firstAnswer) ? "B" : "A"))));

        assertEquals(400, error.getCode());
        assertTrue(error.getMessage().contains("不能重复提交"));
        assertEquals(originalAnswers, storedAnswers, "原答案、判分、作答时间均不得被替换");
        assertEquals(originalSession, session, "得分、正确率、耗时、提交时间和状态均不得改变");
        assertOwnedSubmissionLock();
        verifyNoMoreInteractions(sessions);
        verifyNoInteractions(answers, questionItems, questionSets, aiConfigService, aiChatService, retrievalService);
    }

    @Test
    void submittedPracticeWaitingForAiReviewCannotBeSubmittedAgain() {
        PracticeSession session = inProgressSession();
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(
                single(1L, "A", 5), shortAnswer(3L, "参考答案", 10)));
        service.submitPractice(USER_ID, submitRequest(answer(1L, "A"), answer(3L, "首次提交的简答题答案")));
        assertEquals("SUBMITTED", session.getSessionStatus());
        assertEquals("AI_PENDING", storedAnswers.get(1).getReviewMode());
        assertEquals(5, session.getObtainedScore());
        PracticeSession originalSession = copySession(session);
        List<PracticeAnswer> originalAnswers = copyAnswers(storedAnswers);
        clearInvocations(sessions, answers, questionItems, questionSets, aiConfigService, aiChatService, retrievalService);

        BusinessException error = assertThrows(BusinessException.class, () -> service.submitPractice(USER_ID,
                submitRequest(answer(1L, "B"), answer(3L, "交卷后企图替换的答案"))));

        assertEquals(400, error.getCode());
        assertTrue(error.getMessage().contains("不能重复提交"));
        assertEquals(originalAnswers, storedAnswers, "等待 AI 判分不应重新开放答卷写入");
        assertEquals(originalSession, session);
        assertOwnedSubmissionLock();
        verifyNoMoreInteractions(sessions);
        verifyNoInteractions(answers, questionItems, questionSets, aiConfigService, aiChatService, retrievalService);
    }

    @Test
    void submittingAnotherUsersSessionIsRejectedBeforeAnyAnswerOrGradeIsTouched() {
        when(sessions.selectOne(any())).thenReturn(null);

        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.submitPractice(USER_ID, submitRequest(answer(1L, "A")))).getCode());

        assertOwnedSubmissionLock();
        verifyNoMoreInteractions(sessions);
        verifyNoInteractions(answers, questionItems, questionSets, aiConfigService, aiChatService, retrievalService);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void assertOwnedSubmissionLock() {
        ArgumentCaptor<LambdaQueryWrapper<PracticeSession>> query = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(sessions).selectOne(query.capture());
        LambdaQueryWrapper<PracticeSession> statement = query.getValue();
        String sql = statement.getSqlSegment();
        assertTrue(sql.matches("(?s).*\\bid\\s*=.*"));
        assertTrue(sql.matches("(?s).*\\buser_id\\s*=.*"));
        assertTrue(sql.endsWith("limit 1 for update"));
        assertEquals(2, statement.getParamNameValuePairs().size());
        assertTrue(statement.getParamNameValuePairs().containsValue(501L));
        assertTrue(statement.getParamNameValuePairs().containsValue(USER_ID));
    }

    private PracticeSession copySession(PracticeSession session) {
        PracticeSession snapshot = new PracticeSession();
        BeanUtils.copyProperties(session, snapshot);
        return snapshot;
    }

    private List<PracticeAnswer> copyAnswers(List<PracticeAnswer> answers) {
        return answers.stream().map(answer -> {
            PracticeAnswer snapshot = new PracticeAnswer();
            BeanUtils.copyProperties(answer, snapshot);
            return snapshot;
        }).toList();
    }

    @Test
    void aiReviewAndSummaryOnlyUseQuestionsInTheSavedScope() {
        PracticeSession session = submittedSessionWithPendingShortAnswer("参考答案", "参考答案");
        session.setQuestionIdsJson("[3]");
        when(questionItems.selectList(any())).thenReturn(List.of(single(1L, "A", 99), shortAnswer(3L, "参考答案", 10)));
        PracticeAnswer unrelated = new PracticeAnswer();
        unrelated.setQuestionId(1L);
        unrelated.setIsCorrect(1);
        unrelated.setObtainedScore(99);
        unrelated.setReviewMode("RULE");
        storedAnswers.add(unrelated);
        when(aiConfigService.getResolvedConfig()).thenReturn(config(true, true, "test-key"));

        service.reviewPendingShortAnswersNow(USER_ID, session.getId(), 74L);

        assertEquals(1, session.getTotalQuestions());
        assertEquals(10, session.getTotalScore());
        assertEquals(10, session.getObtainedScore());
        assertEquals(1, session.getCorrectCount());
        assertEquals(new BigDecimal("100.00"), session.getAccuracyRate());
        verify(answers, never()).update(eq(unrelated), any());
    }

    @Test
    void practiceHistoryLooksUpOnlyCurrentPageOnceAndDistinguishesRetryFromActiveScoring() {
        Page<PracticeSession> page = new Page<>(2, 5);
        List<PracticeSession> sessionsOnPage = new ArrayList<>();
        for (long id = 501L; id <= 505L; id++) {
            PracticeSession session = inProgressSession();
            session.setSessionStatus("SUBMITTED");
            session.setId(id);
            sessionsOnPage.add(session);
        }
        page.setRecords(sessionsOnPage);
        when(sessions.selectPage(any(), any())).thenReturn(page);
        var ids = List.of(501L, 502L, 503L, 504L, 505L);
        when(sessions.selectPendingReviews(USER_ID, ids)).thenReturn(List.of(
                new PracticeSessionMapper.PendingReview(501L, 2, 71L, "RUNNING"),
                new PracticeSessionMapper.PendingReview(502L, 1, 72L, "FAILED"),
                new PracticeSessionMapper.PendingReview(503L, 1, 73L, "CANCELLED"),
                new PracticeSessionMapper.PendingReview(504L, 1, null, null)));

        var history = service.pagePracticeSessions(USER_ID, 2L, 5L).getRecords();
        assertEquals(2, history.get(0).getPendingReviewCount());
        assertEquals("RUNNING", history.get(0).getReviewTaskStatus());
        assertFalse(history.get(0).isReviewRetryable());
        assertTrue(history.get(1).isReviewRetryable());
        assertTrue(history.get(2).isReviewRetryable());
        assertTrue(history.get(3).isReviewRetryable());
        assertEquals(0, history.get(4).getPendingReviewCount());
        assertFalse(history.get(4).isReviewRetryable());
        verify(sessions).selectPendingReviews(USER_ID, ids);
        verify(sessions, never()).countPendingAnswers(any());
        verifyNoInteractions(answers, tasks);
    }

    @Test
    void practiceHistoryIncludesScopeAndKeepsLegacyFullPracticeAsNull() {
        PracticeSession selected = inProgressSession();
        selected.setQuestionIdsJson("[2,3]");
        selected.setGenerationMode("MOCK");
        PracticeSession legacy = inProgressSession();
        Page<PracticeSession> page = new Page<>(1, 10);
        page.setRecords(List.of(selected, legacy));
        when(sessions.selectPage(any(), any())).thenReturn(page);

        var result = service.pagePracticeSessions(USER_ID, 1L, 10L);

        assertEquals(List.of(2L, 3L), result.getRecords().get(0).getQuestionIds());
        assertNull(result.getRecords().get(1).getQuestionIds());
        assertEquals("MOCK", result.getRecords().get(0).getGenerationMode());
        assertEquals("UNKNOWN", result.getRecords().get(1).getGenerationMode());
    }

    private PracticeSession submittedSessionWithPendingShortAnswer(String referenceAnswer, String userAnswer) {
        PracticeSession session = inProgressSession();
        session.setSessionStatus("SUBMITTED");
        session.setTotalQuestions(1);
        session.setTotalScore(10);
        when(sessions.selectOne(any())).thenReturn(session);
        when(questionItems.selectList(any())).thenReturn(List.of(shortAnswer(3L, referenceAnswer, 10)));
        PracticeAnswer pending = new PracticeAnswer();
        pending.setId(1L);
        pending.setSessionId(session.getId());
        pending.setQuestionId(3L);
        pending.setUserAnswer(userAnswer);
        pending.setReviewMode("AI_PENDING");
        pending.setObtainedScore(0);
        pending.setIsCorrect(0);
        storedAnswers.add(pending);
        return session;
    }

    private PracticeSession inProgressSession() {
        PracticeSession session = new PracticeSession();
        session.setId(501L);
        session.setUserId(USER_ID);
        session.setQuestionSetId(QUESTION_SET_ID);
        session.setMaterialId(MATERIAL_ID);
        session.setSessionName("练习");
        session.setSessionStatus("IN_PROGRESS");
        session.setStartTime(LocalDateTime.now().minusMinutes(5));
        session.setTotalQuestions(3);
        session.setTotalScore(18);
        session.setCorrectCount(0);
        session.setObtainedScore(0);
        return session;
    }

    private QuestionSet questionSet(String status) {
        QuestionSet questionSet = new QuestionSet();
        questionSet.setId(QUESTION_SET_ID);
        questionSet.setUserId(USER_ID);
        questionSet.setMaterialId(MATERIAL_ID);
        questionSet.setTitle("光合作用");
        questionSet.setStatus(status);
        return questionSet;
    }

    private QuestionItem single(Long id, String correctAnswer, int score) {
        return question(id, "SINGLE", correctAnswer, score);
    }

    private QuestionItem judge(Long id, String correctAnswer, int score) {
        return question(id, "JUDGE", correctAnswer, score);
    }

    private QuestionItem shortAnswer(Long id, String correctAnswer, int score) {
        return question(id, "SHORT_ANSWER", correctAnswer, score);
    }

    private QuestionItem question(Long id, String type, String correctAnswer, int score) {
        QuestionItem question = new QuestionItem();
        question.setId(id);
        question.setQuestionSetId(QUESTION_SET_ID);
        question.setQuestionType(type);
        question.setStemText("题目 " + id);
        question.setCorrectAnswer(correctAnswer);
        question.setScore(score);
        question.setSortNo(id.intValue());
        return question;
    }

    private PracticeSubmitRequest submitRequest(PracticeAnswerRequest... items) {
        PracticeSubmitRequest request = new PracticeSubmitRequest();
        request.setSessionId(501L);
        request.setAnswers(List.of(items));
        return request;
    }

    private PracticeAnswerRequest answer(Long questionId, String userAnswer) {
        PracticeAnswerRequest request = new PracticeAnswerRequest();
        request.setQuestionId(questionId);
        request.setUserAnswer(userAnswer);
        return request;
    }

    private AiConfigService.ResolvedAiConfig config(boolean enabled, boolean mockMode, String apiKey) {
        return new AiConfigService.ResolvedAiConfig(
                enabled, mockMode, "OPENAI_COMPATIBLE", "https://example.test", "/v1/chat/completions",
                "OPENAI_COMPATIBLE", null, null, apiKey, null, "test-model", null);
    }
}
