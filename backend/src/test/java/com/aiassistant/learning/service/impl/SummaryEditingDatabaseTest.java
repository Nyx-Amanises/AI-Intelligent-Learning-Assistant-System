package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.ai.SummaryUpdateRequest;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.StudyMaterialService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class SummaryEditingDatabaseTest {
    private JdbcTemplate db;
    private TransactionTemplate tx;
    private AiSummaryServiceImpl service;
    private ActiveGenerationTasks tasks;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:summary_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(source);
        db.execute("""
                CREATE TABLE study_material(id BIGINT PRIMARY KEY, user_id BIGINT, deleted INT DEFAULT 0,
                    summary_status VARCHAR(30), summary_generation_mode VARCHAR(30), updated_at TIMESTAMP);
                CREATE TABLE study_note(id BIGINT PRIMARY KEY, content_text VARCHAR(200));
                CREATE TABLE ai_generation_record(id BIGINT PRIMARY KEY, user_id BIGINT, material_id BIGINT,
                    task_type VARCHAR(30), status VARCHAR(30), output_text VARCHAR(200), generation_mode VARCHAR(30),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, note_id BIGINT REFERENCES study_note(id));
                CREATE TABLE ai_task(id BIGINT PRIMARY KEY, user_id BIGINT, task_type VARCHAR(30),
                    status VARCHAR(30), payload_json VARCHAR(200), updated_at TIMESTAMP);
                INSERT INTO study_material VALUES (42,7,0,'SUCCESS','LIVE',null);
                INSERT INTO study_note VALUES (1,'独立编辑过的笔记');
                INSERT INTO ai_generation_record(id,user_id,material_id,task_type,status,output_text,generation_mode,note_id)
                    VALUES (1,7,42,'SUMMARY','SUCCESS','旧总结','MOCK',1), (2,7,42,'SUMMARY','SUCCESS','新总结','LIVE',1),
                    (3,7,42,'SUMMARY','GENERATING',null,'UNKNOWN',null), (4,7,42,'SUMMARY','FAILED',null,'UNKNOWN',null),
                    (5,7,42,'QUIZ','SUCCESS','题集','LIVE',null), (6,8,33,'SUMMARY','SUCCESS','别人的','LIVE',null);
                INSERT INTO ai_task(id,user_id,task_type,status,payload_json) VALUES
                    (10,7,'SUMMARY','FAILED','{"materialId":42,"recordId":4,"saveAsNote":true}'),
                    (11,7,'SUMMARY','RUNNING','{"materialId":42,"recordId":3}'),
                    (12,7,'SUMMARY','PENDING','{"materialId":42,"recordId":7}'),
                    (13,7,'SUMMARY','PENDING','{"materialId":43,"recordId":3}'),
                    (14,8,'SUMMARY','RUNNING','{"materialId":42,"recordId":3}'),
                    (15,7,'SUMMARY','RUNNING','broken'),
                    (16,7,'QUESTION_GENERATE','PENDING','{"materialId":42,"questionSetId":3}');
                """);
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(AiGenerationRecordMapper.class);
        config.addMapper(AiTaskMapper.class);
        config.addMapper(StudyMaterialMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(config);
        factory.setTransactionFactory(new SpringManagedTransactionFactory());
        var sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tasks = new ActiveGenerationTasks(sql.getMapper(AiTaskMapper.class), new ObjectMapper());
        var materials = mock(StudyMaterialService.class);
        var mapper = sql.getMapper(StudyMaterialMapper.class);
        when(materials.getOne(any())).thenAnswer(call -> mapper.selectOne(call.<Wrapper<StudyMaterial>>getArgument(0)));
        when(materials.update(any())).thenAnswer(call -> mapper.update(null, call.getArgument(0)) > 0);
        service = new AiSummaryServiceImpl(materials, null, sql.getMapper(AiGenerationRecordMapper.class),
                null, null, null, null, tx, tasks);
    }

    @Test
    void editingKeepsTheIndependentNoteAndChecksTheOriginalContent() {
        var edit = new SummaryUpdateRequest("新总结", "## 新版\n含公式 $n$");
        tx.executeWithoutResult(status -> service.updateSummary(7L, 2L, edit));
        tx.executeWithoutResult(status -> service.updateSummary(7L, 2L, edit));
        assertThrows(BusinessException.class, () -> service.updateSummary(7L, 2L, new SummaryUpdateRequest("新总结", "冲突")));
        assertEquals(edit.summaryText(), db.queryForObject("SELECT output_text FROM ai_generation_record WHERE id=2", String.class));
        assertEquals("独立编辑过的笔记", db.queryForObject("SELECT content_text FROM study_note", String.class));
    }

    @Test
    void activeTasksOtherUsersAndUnrelatedRecordsCannotBeChanged() {
        for (long id : new long[]{3, 5, 6, 99}) {
            assertThrows(BusinessException.class, () -> service.deleteSummary(7L, id));
            assertThrows(BusinessException.class, () -> service.updateSummary(7L, id, new SummaryUpdateRequest("旧", "新")));
        }
        assertEquals(6, db.queryForObject("SELECT COUNT(*) FROM ai_generation_record", Integer.class));
    }

    @Test
    void deleteRestoresThePreviousSourceThenClearsTheLastSuccessfulSummary() {
        tx.executeWithoutResult(status -> service.deleteSummary(7L, 2L));
        assertEquals("MOCK", db.queryForObject("SELECT summary_generation_mode FROM study_material", String.class));
        tx.executeWithoutResult(status -> service.deleteSummary(7L, 1L));
        assertEquals("PENDING", db.queryForObject("SELECT summary_status FROM study_material", String.class));
        assertEquals("UNKNOWN", db.queryForObject("SELECT summary_generation_mode FROM study_material", String.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM study_note", Integer.class));
    }

    @Test
    void deletionWaitsUntilTheTaskAlsoReportsFailure() {
        db.update("UPDATE ai_task SET status='RUNNING' WHERE id=10");
        assertThrows(BusinessException.class, () -> tx.executeWithoutResult(status -> service.deleteSummary(7L, 4L)));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM ai_generation_record WHERE id=4", Integer.class));
        db.update("UPDATE ai_task SET status='FAILED' WHERE id=10");
        tx.executeWithoutResult(status -> service.deleteSummary(7L, 4L));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM ai_generation_record WHERE id=4", Integer.class));
    }

    @Test
    void identifiesEachActiveTaskAndDisconnectsOnlyTheDeletedFailedSummaryForRetry() {
        var records = Map.of(3L, 42L, 7L, 42L, 4L, 42L);
        assertEquals(Map.of(3L, 11L, 7L, 12L), tasks.find(7L, "SUMMARY", "recordId", records));
        assertEquals(Map.of(3L, 16L), tasks.find(7L, "QUESTION_GENERATE", "questionSetId", records));
        tx.executeWithoutResult(status -> service.deleteSummary(7L, 4L));
        assertEquals("{\"materialId\":42,\"saveAsNote\":true}",
                db.queryForObject("SELECT payload_json FROM ai_task WHERE id=10", String.class));
        assertEquals(Map.of(3L, 11L, 7L, 12L), tasks.find(7L, "SUMMARY", "recordId", records));
    }
}
