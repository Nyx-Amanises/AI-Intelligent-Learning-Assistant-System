package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.dto.practice.PracticeAnswerRequest;
import com.aiassistant.learning.dto.practice.PracticeSubmitRequest;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.service.cache.AiTaskRedisCacheService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 用真实迁移和 MyBatis SQL 验证试卷快照、交卷事务及评分依据落库。 */
class PracticeReviewDatabaseTest {

    @Test
    void rollbackDoesNotDispatchAndCommittedReviewReusesItsEvidence() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:review_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(db);
        jdbc.execute("""
                CREATE TABLE practice_session (
                    id BIGINT PRIMARY KEY, user_id BIGINT, material_id BIGINT, question_set_id BIGINT,
                    generation_mode VARCHAR(20), question_ids_json CLOB, session_name VARCHAR(200),
                    session_status VARCHAR(20), start_time TIMESTAMP, submit_time TIMESTAMP, duration_seconds INT,
                    total_questions INT, correct_count INT, total_score INT, obtained_score INT,
                    accuracy_rate DECIMAL(5,2), created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE practice_answer (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id BIGINT, question_id BIGINT,
                    user_answer CLOB, is_correct INT, obtained_score INT, review_mode VARCHAR(20),
                    review_comment VARCHAR(1000), marked_wrong INT, answer_time TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE ai_task (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT, task_type VARCHAR(32), status VARCHAR(20),
                    biz_type VARCHAR(32), biz_id BIGINT, progress_rate INT, retry_count INT, priority INT,
                    model_name VARCHAR(100), payload_json CLOB, result_json CLOB, error_message VARCHAR(1000),
                    started_at TIMESTAMP, finished_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        try (var connection = db.getConnection(); var migration = new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream("/db/migration/V50__snapshot_practice_questions_and_review_sources.sql")),
                StandardCharsets.UTF_8)) {
            RunScript.execute(connection, migration);
        }
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(PracticeSessionMapper.class);
        configuration.addMapper(PracticeAnswerMapper.class);
        configuration.addMapper(AiTaskMapper.class);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(db);
        factory.setConfiguration(configuration);
        factory.setTransactionFactory(new SpringManagedTransactionFactory());
        SqlSessionTemplate sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(db));
        var sessions = sql.getMapper(PracticeSessionMapper.class);
        var worker = mock(AiTaskService.class);
        var mapper = new ObjectMapper();
        var tasks = new AiTaskServiceImpl(sql.getMapper(AiTaskMapper.class), null, sessions, null, null, null, null,
                List.of(), mapper, mock(AiTaskRedisCacheService.class), worker);
        var retrieval = mock(RetrievalService.class);
        var config = mock(AiConfigService.class);
        var chat = mock(AiChatService.class);
        var practice = new PracticeServiceImpl(sessions, sql.getMapper(PracticeAnswerMapper.class), null, null,
                config, chat, retrieval, mapper, tasks, transaction);
        var question = new QuestionItem();
        question.setId(41L);
        question.setQuestionSetId(31L);
        question.setQuestionType("SHORT");
        question.setScore(10);
        question.setStemText("说明光合作用");
        question.setCorrectAnswer("光能转化为化学能");
        jdbc.update("""
                INSERT INTO practice_session (id,user_id,material_id,question_set_id,session_status,start_time,
                        question_snapshot_json,total_questions,total_score)
                VALUES (51,7,11,31,'IN_PROGRESS',CURRENT_TIMESTAMP,?,1,10)
                """, PracticeQuestions.snapshot(List.of(question)));
        assertEquals(1, sessions.selectQuestionSnapshots(7L, List.of(51L)).size());
        assertTrue(sessions.selectQuestionSnapshots(8L, List.of(51L)).isEmpty());
        var answer = new PracticeAnswerRequest();
        answer.setQuestionId(41L);
        answer.setUserAnswer("光能变成化学能");
        var request = new PracticeSubmitRequest();
        request.setSessionId(51L);
        request.setAnswers(List.of(answer));
        transaction.executeWithoutResult(status -> {
            practice.submitPractice(7L, request);
            status.setRollbackOnly();
        });
        verifyNoInteractions(worker, retrieval);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ai_task", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM practice_answer", Integer.class));
        var pending = transaction.execute(status -> practice.submitPractice(7L, request));
        assertNotNull(pending);
        Long task = pending.getReviewTaskId();
        assertNotNull(task);
        verify(worker).executeTask(task);
        verifyNoInteractions(retrieval);
        assertEquals(task, practice.getPracticeDetail(7L, 51L).getReviewTaskId());
        assertEquals(task, transaction.execute(status -> tasks.submitPracticeReviewTask(7L, 51L).getId()));
        verifyNoMoreInteractions(worker);
        when(config.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, false, "OPENAI_COMPATIBLE", null, null, null, null, null, "mock", null, "test", null));
        when(retrieval.retrieveMaterialSegments(any(), any(), any(), any()))
                .thenReturn(List.of(new RetrievedSegment(11L, 3, 6, "章节", "评分依据", "", 0.9)));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"score\":8,\"correct\":true,\"comment\":\"" + "基本正确".repeat(300) + "\"}");
        practice.reviewPendingShortAnswersNow(7L, 51L, task);
        var graded = practice.getPracticeDetail(7L, 51L);
        assertEquals(8, graded.getObtainedScore());
        assertEquals(10, graded.getTotalScore());
        assertEquals(1000, graded.getAnswers().get(0).getReviewComment().length());
        assertEquals("评分依据", graded.getAnswers().get(0).getSourceSegments().get(0).getContentText());
        assertEquals(0, sessions.countPendingAnswers(51L));
        verify(retrieval).retrieveMaterialSegments(eq(7L), eq(11L), anyString(), any());
    }
}
