package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.isNull;

import com.aiassistant.learning.dto.ai.EmbeddingTaskPayload;
import com.aiassistant.learning.dto.ai.EmbeddingTaskRequest;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AiTask;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.AiQuestionService;
import com.aiassistant.learning.service.AiSummaryService;
import com.aiassistant.learning.service.cache.AiTaskRedisCacheService;
import com.aiassistant.learning.vo.ai.AiTaskDetailVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AiTaskServiceImplTest {

    @ParameterizedTest
    @ValueSource(strings = {"SUMMARY", "QUESTION_GENERATE"})
    void taskDetailsReadPersistedGenerationModeAndKeepLegacyResultsUnknown(String taskType) {
        AiTask task = new AiTask();
        task.setId(71L);
        task.setUserId(USER_ID);
        task.setTaskType(taskType);
        task.setStatus("SUCCESS");
        task.setResultJson("{\"generationMode\":\"MOCK\"}");
        when(tasks.selectOne(any())).thenReturn(task);
        when(cache.getTaskDetail(USER_ID, 71L)).thenReturn(Optional.empty());

        assertEquals("MOCK", service.getTaskDetail(USER_ID, 71L).getGenerationMode());
        task.setResultJson("{\"modelName\":\"mock-test-model\"}");
        assertEquals("UNKNOWN", service.getTaskDetail(USER_ID, 71L).getGenerationMode());
        task.setResultJson("invalid-json");
        assertEquals("UNKNOWN", service.getTaskDetail(USER_ID, 71L).getGenerationMode());
    }

    private static final long USER_ID = 7L;
    private static final long MATERIAL_ID = 42L;

    private final AiTaskMapper tasks = mock(AiTaskMapper.class);
    private final AiTaskRedisCacheService cache = mock(AiTaskRedisCacheService.class);
    private final AiTaskService executor = mock(AiTaskService.class);
    private final PracticeSessionMapper practiceSessions = mock(PracticeSessionMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AiTaskServiceImpl service = new AiTaskServiceImpl(
            tasks,
            mock(StudyMaterialMapper.class),
            practiceSessions,
            mock(QuestionSetMapper.class),
            mock(AiQuestionService.class),
            mock(AiGenerationRecordMapper.class),
            mock(AiSummaryService.class),
            List.of(),
            objectMapper,
            cache,
            executor
    );

    @BeforeAll
    static void initializeTableMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "test");
        TableInfoHelper.initTableInfo(assistant, AiTask.class);
        TableInfoHelper.initTableInfo(assistant, StudyMaterial.class);
        TableInfoHelper.initTableInfo(assistant, PracticeSession.class);
    }

    @BeforeEach
    void beginTransactionSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearTransactionSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void refusesToReviewAnotherUsersPracticeSession() {
        when(practiceSessions.selectOne(any())).thenReturn(null);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.submitPracticeReviewTask(USER_ID, 99L));

        assertEquals(404, exception.getCode());
        verify(tasks, never()).selectOne(any());
        verify(tasks, never()).insert(any(AiTask.class));
        verifyNoInteractions(executor);
        assertTrue(TransactionSynchronizationManager.getSynchronizations().isEmpty());
    }

    @Test
    void onlySubmittedSessionsWithPendingAnswersCanStartAReview() {
        PracticeSession session = new PracticeSession();
        session.setSessionStatus("IN_PROGRESS");
        when(practiceSessions.selectOne(any())).thenReturn(session);
        assertThrows(BusinessException.class, () -> service.submitPracticeReviewTask(USER_ID, 99L));
        session.setSessionStatus("SUBMITTED");
        assertThrows(BusinessException.class, () -> service.submitPracticeReviewTask(USER_ID, 99L));
        verify(tasks, never()).insert(any(AiTask.class));
        verifyNoInteractions(executor);
    }

    @Test
    void reviewTaskIsScheduledOnlyAfterCommitAndASecondRequestReusesIt() {
        PracticeSession session = new PracticeSession();
        session.setSessionStatus("SUBMITTED");
        when(practiceSessions.selectOne(any())).thenReturn(session);
        when(practiceSessions.countPendingAnswers(99L)).thenReturn(1L);
        when(tasks.insert(any(AiTask.class))).thenAnswer(invocation -> {
            AiTask task = invocation.getArgument(0);
            task.setId(74L);
            return 1;
        });

        AiTaskDetailVO created = service.submitPracticeReviewTask(USER_ID, 99L);
        ArgumentCaptor<AiTask> saved = ArgumentCaptor.forClass(AiTask.class);
        verify(tasks).insert(saved.capture());
        when(tasks.selectOne(any())).thenReturn(saved.getValue());
        AiTaskDetailVO reused = service.submitPracticeReviewTask(USER_ID, 99L);

        assertEquals(74L, created.getId());
        assertEquals(created.getId(), reused.getId());
        assertEquals("PRACTICE_REVIEW", created.getTaskType());
        verify(tasks).insert(any(AiTask.class));
        verify(practiceSessions).update(isNull(), any());
        verifyNoInteractions(executor, cache);
        var callbacks = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, callbacks.size());
        callbacks.get(0).afterCommit();
        verify(executor).executeTask(74L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "RUNNING"})
    @SuppressWarnings({"unchecked", "rawtypes"})
    void reusesAnActiveEmbeddingTaskWithoutCreatingOrSchedulingAnother(String status) {
        AiTask active = new AiTask();
        active.setId(11L);
        active.setUserId(USER_ID);
        active.setTaskType("EMBEDDING");
        active.setBizType("MATERIAL");
        active.setBizId(MATERIAL_ID);
        active.setStatus(status);
        active.setPayloadJson("{\"materialId\":42,\"forceRegenerate\":false}");
        when(tasks.selectOne(any())).thenReturn(active);
        EmbeddingTaskRequest request = new EmbeddingTaskRequest();
        request.setForceRegenerate(true);

        AiTaskDetailVO result = service.submitEmbeddingTask(USER_ID, MATERIAL_ID, request);

        assertEquals(11L, result.getId());
        assertEquals(status, result.getStatus());
        assertEquals(active.getPayloadJson(), result.getPayloadJson());
        verify(tasks, never()).insert(any(AiTask.class));
        verify(tasks, never()).updateById(any(AiTask.class));
        verify(cache, never()).cacheTaskDetail(any());
        verifyNoInteractions(executor);
        assertTrue(TransactionSynchronizationManager.getSynchronizations().isEmpty());

        ArgumentCaptor<LambdaQueryWrapper<AiTask>> query = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(tasks).selectOne(query.capture());
        query.getValue().getSqlSegment();
        assertEquals(
                Set.of(USER_ID, "EMBEDDING", "MATERIAL", MATERIAL_ID, "PENDING", "RUNNING"),
                Set.copyOf(query.getValue().getParamNameValuePairs().values())
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void createsANewTaskWithTheRequestedRebuildFlagAndDispatchesAfterCommit(boolean forceRegenerate) throws Exception {
        when(tasks.insert(any(AiTask.class))).thenAnswer(invocation -> {
            AiTask task = invocation.getArgument(0);
            task.setId(22L);
            return 1;
        });
        EmbeddingTaskRequest request = new EmbeddingTaskRequest();
        request.setModelName("test-embedding-model");
        request.setForceRegenerate(forceRegenerate);

        AiTaskDetailVO result = service.submitEmbeddingTask(USER_ID, MATERIAL_ID, request);

        ArgumentCaptor<AiTask> inserted = ArgumentCaptor.forClass(AiTask.class);
        verify(tasks).insert(inserted.capture());
        AiTask task = inserted.getValue();
        EmbeddingTaskPayload payload = objectMapper.readValue(task.getPayloadJson(), EmbeddingTaskPayload.class);
        assertEquals(USER_ID, task.getUserId());
        assertEquals("EMBEDDING", task.getTaskType());
        assertEquals("MATERIAL", task.getBizType());
        assertEquals(MATERIAL_ID, task.getBizId());
        assertEquals("PENDING", task.getStatus());
        assertEquals(4, task.getPriority());
        assertEquals("test-embedding-model", task.getModelName());
        assertEquals(MATERIAL_ID, payload.getMaterialId());
        assertEquals("test-embedding-model", payload.getModelName());
        assertEquals(forceRegenerate, payload.getForceRegenerate());
        assertEquals(22L, result.getId());
        verify(cache, never()).cacheTaskDetail(any());
        verifyNoInteractions(executor);
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, synchronizations.size());

        synchronizations.get(0).afterCommit();

        verify(executor).executeTask(22L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RUNNING", "PENDING", "FAILED"})
    void lateCacheFillsCannotHideACancellation(String stale) {
        when(cache.getTaskDetail(USER_ID, 77L)).thenReturn(Optional.of(
                AiTaskDetailVO.builder().id(77L).userId(USER_ID).status(stale).build()));
        AiTask task = new AiTask();
        task.setId(77L);
        task.setStatus("CANCELLED");
        task.setUserId(USER_ID);
        when(tasks.selectOne(any())).thenReturn(task);
        assertEquals("CANCELLED", service.waitForTask(USER_ID, 77L, 1000L).getStatus());
    }

    @Test
    void longPollChecksBusinessReferencesOnlyOnceWhenReturning() {
        AiTask running = new AiTask();
        running.setId(77L);
        running.setUserId(USER_ID);
        running.setTaskType("PRACTICE_REVIEW");
        running.setBizType("PRACTICE_SESSION");
        running.setBizId(23L);
        running.setStatus("RUNNING");
        when(tasks.selectOne(any())).thenReturn(running).thenAnswer(call -> {
            running.setStatus("SUCCESS");
            return running;
        });
        var result = service.waitForTask(USER_ID, 77L, 2000L);
        assertEquals("SUCCESS", result.getStatus());
        assertEquals("练习记录已删除或不可用", result.getBizUnavailableReason());
        verify(practiceSessions).selectList(any());
    }

    @Test
    void cannotRestartAnObsoleteFailedReviewFromTaskCenter() {
        AiTask task = new AiTask();
        task.setTaskType("PRACTICE_REVIEW");
        task.setStatus("FAILED");
        task.setBizId(42L);
        when(tasks.selectOne(any())).thenReturn(task);
        var session = new PracticeSession();
        session.setSessionStatus("SUBMITTED");
        session.setReviewTaskId(81L);
        when(practiceSessions.selectOne(any())).thenReturn(session);
        assertEquals(409, assertThrows(BusinessException.class, () -> service.retryTask(USER_ID, 77L)).getCode());
        verify(tasks, never()).update(isNull(), any());
        verifyNoInteractions(executor);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void startupRecoveryFailsOrphanedRunningTasksAndRedispatchesPendingOnes() {
        AiTask orphaned = new AiTask();
        orphaned.setId(31L);
        orphaned.setUserId(USER_ID);
        orphaned.setTaskType("SUMMARY");
        orphaned.setStatus("RUNNING");
        AiTask pending = new AiTask();
        pending.setId(32L);
        pending.setUserId(USER_ID);
        pending.setTaskType("EMBEDDING");
        pending.setStatus("PENDING");
        when(tasks.selectList(any())).thenReturn(List.of(orphaned)).thenReturn(List.of(pending));
        when(tasks.update(isNull(), any())).thenReturn(1);

        int failed = service.recoverInterruptedTasks();

        assertEquals(1, failed);
        ArgumentCaptor<LambdaUpdateWrapper<AiTask>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(tasks).update(isNull(), update.capture());
        update.getValue().getSqlSegment();
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("FAILED"));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue(31L));
        verify(cache).evictTaskDetail(USER_ID, 31L);
        verify(executor).executeTask(32L);
        verify(executor, never()).executeTask(31L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMBEDDING", "PRACTICE_REVIEW"})
    void canCancelQueuedWorkButNotAfterItHasStartedWritingResults(String type) {
        AiTask pending = new AiTask();
        pending.setId(45L);
        pending.setUserId(USER_ID);
        pending.setTaskType(type);
        pending.setStatus("PENDING");
        when(tasks.selectOne(any())).thenReturn(pending);
        when(tasks.update(isNull(), any())).thenReturn(1);

        AiTaskDetailVO cancelled = service.cancelTask(USER_ID, 45L);
        assertEquals("CANCELLED", cancelled.getStatus());
        verifyNoInteractions(cache);
        TransactionSynchronizationManager.getSynchronizations().get(0).afterCommit();
        verify(cache).evictTaskDetail(USER_ID, 45L);

        AiTask done = new AiTask();
        done.setId(46L);
        done.setUserId(USER_ID);
        done.setTaskType(type);
        done.setStatus("RUNNING");
        when(tasks.selectOne(any())).thenReturn(done);

        assertThrows(BusinessException.class, () -> service.cancelTask(USER_ID, 46L));
        assertThrows(BusinessException.class, () -> service.deleteTask(USER_ID, 46L));
        verify(tasks, never()).deleteById(46L);
        done.setStatus("SUCCESS");
        assertThrows(BusinessException.class, () -> service.cancelTask(USER_ID, 46L));
        service.deleteTask(USER_ID, 46L);
        verify(tasks).deleteById(46L);
        verify(tasks).update(isNull(), any());
    }

    @Test
    void cancellationLosingTheStatusRaceCannotReportOrCacheSuccess() {
        AiTask pending = new AiTask();
        pending.setId(48L);
        pending.setUserId(USER_ID);
        pending.setTaskType("EMBEDDING");
        pending.setStatus("PENDING");
        when(tasks.selectOne(any())).thenReturn(pending);
        when(tasks.update(isNull(), any())).thenReturn(0);

        assertEquals(409, assertThrows(BusinessException.class, () -> service.cancelTask(USER_ID, 48L)).getCode());
        assertEquals("PENDING", pending.getStatus());
        verifyNoInteractions(cache);
    }
}
