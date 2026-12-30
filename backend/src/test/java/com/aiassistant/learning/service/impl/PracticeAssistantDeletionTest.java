package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.mapper.AssistantActionMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** 使用真实外键、MyBatis 删除逻辑和 Spring 事务，不用 mock 模拟引用约束。 */
class PracticeAssistantDeletionTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private PracticeServiceImpl practice;
    private QuestionSetServiceImpl sets;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:delete_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(db);
        jdbc.execute("""
                CREATE TABLE question_set (id BIGINT PRIMARY KEY, user_id BIGINT, status VARCHAR(32),
                    deleted INT DEFAULT 0, updated_at TIMESTAMP);
                CREATE TABLE question_item (id BIGINT PRIMARY KEY, question_set_id BIGINT REFERENCES question_set(id));
                CREATE TABLE practice_session (id BIGINT PRIMARY KEY, user_id BIGINT, question_set_id BIGINT REFERENCES question_set(id));
                CREATE TABLE practice_answer (id BIGINT PRIMARY KEY, session_id BIGINT REFERENCES practice_session(id),
                    question_id BIGINT REFERENCES question_item(id));
                CREATE TABLE assistant_session (id BIGINT PRIMARY KEY, user_id BIGINT, current_context_type VARCHAR(32),
                    current_context_id BIGINT, current_material_id BIGINT, current_question_set_id BIGINT REFERENCES question_set(id),
                    current_practice_session_id BIGINT REFERENCES practice_session(id),
                    pending_action_type VARCHAR(32) DEFAULT 'ACTION_CONFIRMATION', pending_action_payload_json CLOB DEFAULT '{}');
                CREATE TABLE assistant_message (id BIGINT PRIMARY KEY, session_id BIGINT REFERENCES assistant_session(id));
                CREATE TABLE assistant_action (id BIGINT PRIMARY KEY, user_id BIGINT, session_id BIGINT REFERENCES assistant_session(id),
                    status VARCHAR(32), decided_at TIMESTAMP);
                INSERT INTO question_set (id, user_id, status) VALUES (1,7,'PUBLISHED'), (2,7,'PUBLISHED'), (3,8,'PUBLISHED');
                INSERT INTO question_item VALUES (11,1), (12,2), (13,3);
                INSERT INTO practice_session VALUES (21,7,1), (22,7,1), (23,8,3);
                INSERT INTO practice_answer VALUES (31,21,11), (32,22,11), (33,23,13);
                INSERT INTO assistant_session (id,user_id,current_context_type,current_context_id,current_material_id,
                    current_question_set_id,current_practice_session_id) VALUES
                    (41,7,'PRACTICE_SESSION',21,5,1,21), (42,7,'PRACTICE_SESSION',22,5,1,22),
                    (43,7,'QUESTION_SET',1,5,1,NULL), (44,7,'AI_TASK',21,5,1,21),
                    (45,7,'PRACTICE_SESSION',21,NULL,NULL,NULL), (46,7,'QUESTION_SET',2,5,2,NULL),
                    (47,8,'PRACTICE_SESSION',23,6,3,23), (48,8,'AI_TASK',21,6,NULL,NULL);
                INSERT INTO assistant_message SELECT id,id FROM assistant_session;
                INSERT INTO assistant_action SELECT id,user_id,id,'PENDING',NULL FROM assistant_session;
                INSERT INTO assistant_action VALUES (50,7,41,'CONFIRMED',NULL);
                """);
        MybatisConfiguration config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(QuestionSetMapper.class);
        config.addMapper(QuestionItemMapper.class);
        config.addMapper(PracticeSessionMapper.class);
        config.addMapper(PracticeAnswerMapper.class);
        config.addMapper(AssistantSessionMapper.class);
        config.addMapper(AssistantActionMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(db);
        factory.setConfiguration(config);
        factory.setTransactionFactory(new SpringManagedTransactionFactory());
        var sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        transaction = new TransactionTemplate(new DataSourceTransactionManager(db));
        var cleanup = new PracticeAssistantCleanup(sql.getMapper(AssistantSessionMapper.class), sql.getMapper(AssistantActionMapper.class));
        var sessions = sql.getMapper(PracticeSessionMapper.class);
        var answers = sql.getMapper(PracticeAnswerMapper.class);
        practice = new PracticeServiceImpl(sessions, answers, null, null, null, null, null, new ObjectMapper(), null, transaction, cleanup);
        sets = new QuestionSetServiceImpl(sql.getMapper(QuestionItemMapper.class), sessions, answers,
                new ObjectMapper(), cleanup, org.mockito.Mockito.mock(ActiveGenerationTasks.class));
        ReflectionTestUtils.setField(sets, "baseMapper", sql.getMapper(QuestionSetMapper.class));
    }

    @Test
    void deletingOnePracticePreservesItsQuestionSetOtherPracticesAndMessages() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("DELETE FROM practice_session WHERE id=21"));
        transaction.executeWithoutResult(status -> practice.deletePracticeSession(7L, 21L));
        assertEquals(0, count("practice_session WHERE id=21"));
        assertEquals(0, count("practice_answer WHERE session_id=21"));
        assertEquals(2, count("assistant_session WHERE id IN (41,45) AND current_context_type IS NULL AND current_context_id IS NULL"));
        assertEquals(2, count("assistant_session WHERE id IN (41,44) AND current_practice_session_id IS NULL AND current_question_set_id=1 AND current_material_id=5"));
        assertEquals(1, count("assistant_session WHERE id=44 AND current_context_type='AI_TASK' AND current_context_id=21"));
        assertEquals(1, count("assistant_session WHERE id=42 AND current_practice_session_id=22"));
        assertEquals(3, count("assistant_session WHERE pending_action_type IS NULL AND pending_action_payload_json IS NULL"));
        assertEquals(3, count("assistant_action WHERE id IN (41,44,45) AND status='SUPERSEDED' AND decided_at IS NOT NULL"));
        assertEquals(5, count("assistant_action WHERE status='PENDING'"));
        assertEquals(1, count("assistant_action WHERE id=50 AND status='CONFIRMED'"));
        assertEquals(8, count("assistant_message"));
    }

    @Test
    void deletingASetDetachesDirectAndIndirectReferencesEvenWhenNoPracticeExists() {
        transaction.executeWithoutResult(status -> sets.deleteQuestionSet(7L, 1L));
        assertEquals(0, count("practice_session WHERE question_set_id=1"));
        assertEquals(0, count("practice_answer WHERE question_id=11"));
        assertEquals(0, count("question_item WHERE question_set_id=1"));
        assertEquals(1, count("question_set WHERE id=1 AND deleted=1"));
        assertEquals(5, count("assistant_session WHERE id BETWEEN 41 AND 45 AND current_question_set_id IS NULL AND current_practice_session_id IS NULL"));
        assertEquals(3, count("assistant_session WHERE id IN (41,42,43) AND current_context_type IS NULL AND current_context_id IS NULL"));
        assertEquals(5, count("assistant_action WHERE status='SUPERSEDED'"));
        transaction.executeWithoutResult(status -> sets.deleteQuestionSet(7L, 2L));
        assertEquals(1, count("assistant_session WHERE id=46 AND current_question_set_id IS NULL AND current_context_type IS NULL"));
        assertEquals(2, count("assistant_action WHERE status='PENDING' AND user_id=8"));
        assertEquals(8, count("assistant_message"));
    }

    @Test
    void deniedOrRolledBackDeletionKeepsBindingsAndPreviews() {
        assertThrows(BusinessException.class, () -> transaction.executeWithoutResult(status -> practice.deletePracticeSession(8L, 21L)));
        assertThrows(BusinessException.class, () -> transaction.executeWithoutResult(status -> sets.deleteQuestionSet(8L, 1L)));
        jdbc.execute("CREATE TABLE blocker (practice_id BIGINT REFERENCES practice_session(id)); INSERT INTO blocker VALUES (21)");
        assertThrows(DataIntegrityViolationException.class, () -> transaction.executeWithoutResult(status -> sets.deleteQuestionSet(7L, 1L)));
        assertEquals(3, count("practice_answer"));
        assertEquals(1, count("assistant_session WHERE id=41 AND current_practice_session_id=21 AND pending_action_type='ACTION_CONFIRMATION'"));
        assertEquals(8, count("assistant_action WHERE status='PENDING'"));
    }

    private int count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tableAndWhere, Integer.class);
    }
}
