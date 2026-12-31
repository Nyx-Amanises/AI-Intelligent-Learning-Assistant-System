package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.cache.AiTaskRedisCacheService;
import com.aiassistant.learning.vo.ai.AiTaskDetailVO;
import com.aiassistant.learning.vo.ai.AiTaskPageVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

class AiTaskPresentationDatabaseTest {
    private JdbcTemplate db;
    private final AiTaskRedisCacheService cache = mock(AiTaskRedisCacheService.class);
    private AiTaskServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:task_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(source);
        db.execute("""
                CREATE TABLE ai_task (
                    id BIGINT PRIMARY KEY, user_id BIGINT, task_type VARCHAR(32), status VARCHAR(20),
                    biz_type VARCHAR(32), biz_id BIGINT, progress_rate INT, retry_count INT, priority INT,
                    model_name VARCHAR(100), payload_json CLOB, result_json CLOB, error_message VARCHAR(1000),
                    started_at TIMESTAMP, finished_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        db.execute("CREATE TABLE study_material (id BIGINT, user_id BIGINT, title VARCHAR, deleted INT)");
        db.execute("CREATE TABLE practice_session (id BIGINT, user_id BIGINT, session_name VARCHAR)");
        db.execute("""
                CREATE TABLE ai_generation_record (id BIGINT, user_id BIGINT, material_id BIGINT, task_type VARCHAR,
                    status VARCHAR, generation_mode VARCHAR, model_name VARCHAR, input_text CLOB, output_text CLOB)
                """);
        db.execute("""
                CREATE TABLE question_set (id BIGINT, user_id BIGINT, material_id BIGINT, title VARCHAR,
                    source_type VARCHAR, generation_request_json CLOB, deleted INT)
                """);
        db.execute("INSERT INTO study_material VALUES(10,7,'教材',0)");
        db.execute("INSERT INTO practice_session VALUES(92,7,'练习'), (93,8,'其他账号')");
        db.execute("""
                INSERT INTO ai_generation_record VALUES
                (91,7,10,'SUMMARY','SUCCESS','LIVE','summary-model',NULL,NULL),
                (92,7,10,'QUESTION_GENERATE','SUCCESS','LIVE','old-model','prompt','generated_question_set_id=91'),
                (93,8,10,'QUESTION_GENERATE','SUCCESS','LIVE','other-model','prompt','generated_question_set_id=92'),
                (94,7,10,'QUESTION_GENERATE','SUCCESS','LIVE','unused','[SHARED_TEMPLATE_CACHE] resourceId=89','generated_question_set_id=93')
                """);
        db.execute("""
                INSERT INTO question_set VALUES
                    (91,7,10,'题集','AI','{"modelName":"old-model"}',0),
                    (92,8,10,'其他账号','AI','{"modelName":"other-model"}',0)
                """);
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(AiTaskMapper.class);
        config.addMapper(StudyMaterialMapper.class);
        config.addMapper(PracticeSessionMapper.class);
        config.addMapper(QuestionSetMapper.class);
        config.addMapper(AiGenerationRecordMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(config);
        var sql = new SqlSessionTemplate(factory.getObject());
        service = new AiTaskServiceImpl(sql.getMapper(AiTaskMapper.class), sql.getMapper(StudyMaterialMapper.class),
                sql.getMapper(PracticeSessionMapper.class), sql.getMapper(QuestionSetMapper.class), null,
                sql.getMapper(AiGenerationRecordMapper.class), null, List.of(), new ObjectMapper(), cache, null);
    }

    private void add(long id, String type, long bizId, String payload, String result) {
        db.update("""
                INSERT INTO ai_task (id,user_id,status,task_type,biz_type,biz_id,payload_json,result_json)
                VALUES (?,7,'SUCCESS',?,?,?,?,?)
                """, id, type, "PRACTICE_REVIEW".equals(type) ? "PRACTICE_SESSION" : "MATERIAL", bizId, payload, result);
    }

    private Map<Long, AiTaskPageVO> page() {
        return service.pageTasks(7L, 1L, 10L, null, null).getRecords().stream()
                .collect(Collectors.toMap(AiTaskPageVO::getId, Function.identity()));
    }

    @Test
    void ocrTaskKeepsItsTitleButCannotOpenAnUnpublishedOrDeletedBook() {
        db.execute("CREATE TABLE study_resource (id BIGINT, status VARCHAR)");
        db.execute("INSERT INTO study_resource VALUES (8,'PUBLISHED'), (9,'DRAFT')");
        for (long id = 8; id <= 10; id++) {
            add(id, "PDF_OCR", id, "{\"title\":\"教材封面\"}", null);
        }
        db.execute("UPDATE ai_task SET biz_type='RESOURCE'");
        var items = page();
        assertNull(items.get(8L).getBizUnavailableReason());
        assertEquals("公共教材已下架或不可用", items.get(9L).getBizUnavailableReason());
        assertEquals("公共教材已下架或不可用", items.get(10L).getBizUnavailableReason());
        assertEquals("教材封面", items.get(10L).getBizTitle());
    }

    @Test
    void deletedTargetsDisappearFromNavigationEvenWithCachedSuccessAndSurvivingMaterial() {
        add(24, "QUESTION_GENERATE", 10, "{\"questionSetId\":91}", "{\"generationMode\":\"LIVE\"}");
        add(25, "PRACTICE_REVIEW", 92, null, "{\"reviewModels\":[\"grading-model\"]}");
        add(26, "SUMMARY", 10, null, "{\"recordId\":91}");
        add(27, "QUESTION_GENERATE", 10, null, "{\"id\":91,\"modelName\":\"runtime-model\"}");
        var before = page();
        assertEquals("old-model", before.get(24L).getModelName());
        assertEquals("grading-model", before.get(25L).getModelName());
        assertEquals("练习", before.get(25L).getBizTitle());
        assertEquals("教材", before.get(24L).getBizTitle());
        before.values().forEach(item -> assertNull(item.getBizUnavailableReason()));
        for (long id : List.of(24L, 25L)) {
            AiTaskDetailVO saved = service.getTaskDetail(7L, id);
            when(cache.getTaskDetail(7L, id)).thenReturn(Optional.of(saved));
        }

        db.execute("UPDATE question_set SET deleted=1 WHERE id=91");
        db.execute("DELETE FROM practice_session WHERE id=92");
        var after = page();
        assertEquals(4, after.size());
        assertEquals("题集已删除或不可用", after.get(24L).getBizUnavailableReason());
        assertEquals("old-model", after.get(24L).getModelName());
        assertEquals("练习记录已删除或不可用", after.get(25L).getBizUnavailableReason());
        assertNull(after.get(26L).getBizUnavailableReason());
        assertEquals("题集已删除或不可用", after.get(27L).getBizUnavailableReason());
        assertEquals("runtime-model", after.get(27L).getModelName());
        for (long id : List.of(24L, 25L)) {
            assertEquals(after.get(id).getBizUnavailableReason(), service.getTaskDetail(7L, id).getBizUnavailableReason());
        }
        db.execute("DELETE FROM ai_generation_record");
        assertEquals("总结已删除或不可用", page().get(26L).getBizUnavailableReason());
    }

    @Test
    void missingOrForeignDataCannotSupplyTitlesModelsOrTargets() {
        add(1, "QUESTION_GENERATE", 10, "{\"questionSetId\":92}", "{\"generationMode\":\"LIVE\"}");
        add(2, "PRACTICE_REVIEW", 93, null, "legacy");
        add(3, "EMBEDDING", 999, null, "{}");
        var items = page();
        items.values().forEach(item -> {
            assertNotNull(item.getBizUnavailableReason());
            assertNull(item.getModelName());
        });
        assertNull(items.get(2L).getBizTitle());
    }

    @Test
    void neverAttributesTemplateMockOrRuleResultsToTheCurrentDefaultModel() {
        add(1, "QUESTION_GENERATE", 10, null, "{\"reusedTemplate\":true}");
        add(2, "QUESTION_GENERATE", 10, null, "{\"generationMode\":\"MOCK\"}");
        add(3, "PRACTICE_REVIEW", 92, null, """
                {"answers":[{"questionType":"SHORT","reviewMode":"RULE","userAnswer":"test"}]}
                """);
        add(4, "PRACTICE_REVIEW", 92, null, "{\"reviewModels\":[\"a\",\"b\"]}");
        add(5, "PRACTICE_REVIEW", 92, null, "{\"answers\":[{\"questionType\":\"SINGLE\",\"reviewMode\":\"RULE\"}]}");
        add(6, "QUESTION_GENERATE", 10, null, "{\"id\":93}");
        var items = page();
        assertEquals("复用模板", items.get(1L).getModelNote());
        assertEquals("模拟生成", items.get(2L).getModelNote());
        assertEquals("规则评分", items.get(3L).getModelNote());
        assertEquals("多个评分模型", items.get(4L).getModelNote());
        assertNull(items.get(5L).getModelNote());
        assertEquals("复用模板", items.get(6L).getModelNote());
        assertNull(items.get(6L).getModelName());
    }
}
