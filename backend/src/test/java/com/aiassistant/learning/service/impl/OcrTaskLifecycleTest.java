package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AiTask;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.cache.AiTaskRedisCacheService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** 用真实条件更新验证独立 OCR 队列的追踪状态，避免仅验证内存对象。 */
class OcrTaskLifecycleTest {
    private final AiTaskService worker = mock(AiTaskService.class);
    private final AiTaskRedisCacheService cache = mock(AiTaskRedisCacheService.class);
    private SqlSession session;
    private AiTaskMapper tasks;
    private AiTaskServiceImpl service;
    private JdbcTemplate db;

    @BeforeEach
    void prepareQueue() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:ocr_tasks_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        MybatisConfiguration config = new MybatisConfiguration();
        config.setEnvironment(new Environment("ocr-tasks", new JdbcTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(AiTaskMapper.class);
        session = new SqlSessionFactoryBuilder().build(config).openSession(true);
        session.getConnection(); // 在整个测试期间保持 H2 内存库打开。
        db = new JdbcTemplate(dataSource);
        db.execute("""
                CREATE TABLE ai_task (
                    id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, task_type VARCHAR(32), status VARCHAR(20),
                    biz_type VARCHAR(32), biz_id BIGINT, progress_rate INT, retry_count INT, priority INT,
                    model_name VARCHAR(100), payload_json CLOB, result_json CLOB, error_message VARCHAR(1000),
                    started_at TIMESTAMP, finished_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        db.execute("""
                INSERT INTO ai_task(id, user_id, task_type, status, biz_type, result_json) VALUES
                    (1, 7, 'PDF_OCR', 'PENDING', 'MATERIAL', '{"message":"排队中"}'),
                    (2, 7, 'PDF_OCR', 'RUNNING', 'RESOURCE', '{"message":"识别中"}'),
                    (3, 7, 'PDF_OCR', 'CANCELLED', 'RESOURCE', NULL),
                    (4, 7, 'EMBEDDING', 'PENDING', 'MATERIAL', NULL)
                """);
        tasks = session.getMapper(AiTaskMapper.class);
        service = new AiTaskServiceImpl(tasks, null, null, null, null, null, null,
                List.of(), new ObjectMapper(), cache, worker);
    }

    @AfterEach
    void closeQueue() {
        session.close();
    }

    @Test
    void interruptedEmbeddingOnlyReleasesSegmentsStillQueuedForThatTask() {
        db.execute("UPDATE ai_task SET status='RUNNING' WHERE id=4");
        db.execute("CREATE TABLE material_segment (id BIGINT, embedding_task_id BIGINT, embedding_status VARCHAR(20), embedding_attempt_id VARCHAR(36))");
        db.execute("INSERT INTO material_segment VALUES (1,4,'QUEUED','old'), (2,4,'SUCCESS','old'), (3,5,'QUEUED','new')");
        assertEquals(3, service.recoverInterruptedTasks());
        assertEquals(List.of("FAILED", "SUCCESS", "QUEUED"),
                db.queryForList("SELECT embedding_status FROM material_segment ORDER BY id", String.class));
        assertNull(db.queryForObject("SELECT embedding_attempt_id FROM material_segment WHERE id=1", String.class));
    }

    @Test
    void restartFailsQueuedAndRunningOcrWithoutDispatchingEither() {
        assertEquals(2, service.recoverInterruptedTasks());
        verify(worker).executeTask(4L);
        verifyNoMoreInteractions(worker);
        for (long id : List.of(1L, 2L)) {
            AiTask task = tasks.selectById(id);
            assertEquals("FAILED", task.getStatus());
            assertNotNull(task.getErrorMessage());
            assertNotNull(task.getFinishedAt());
            assertNull(task.getResultJson());
            verify(cache).evictTaskDetail(7L, id);
            service.updateTrackedOcrTask(id, "SUCCESS", 100, "迟到的回调", null);
            assertEquals("FAILED", tasks.selectById(id).getStatus());
        }
        assertEquals(0, service.recoverInterruptedTasks());
    }

    @Test
    void activeOcrCannotBeCancelledDeletedOrClaimedByNormalWorker() {
        for (long id : List.of(1L, 2L)) {
            assertThrows(BusinessException.class, () -> service.cancelTask(7L, id));
            assertThrows(BusinessException.class, () -> service.deleteTask(7L, id));
            service.executeTask(id);
        }
        assertEquals("PENDING", tasks.selectById(1L).getStatus());
        assertEquals("RUNNING", tasks.selectById(2L).getStatus());
        verifyNoInteractions(cache, worker);
    }

    @Test
    void callbacksAreScopedToLiveOcrAndCannotResurrectTerminalTasks() {
        service.updateTrackedOcrTask(1L, "RUNNING", 28, "进度", null);
        assertEquals(28, tasks.selectById(1L).getProgressRate());
        assertNotNull(tasks.selectById(1L).getStartedAt());
        service.updateTrackedOcrTask(1L, "SUCCESS", 100, "完成", null);
        service.updateTrackedOcrTask(1L, "FAILED", 0, null, "迟到的错误");
        assertEquals("SUCCESS", tasks.selectById(1L).getStatus());
        service.updateTrackedOcrTask(3L, "RUNNING", 32, "不应覆盖已取消", null);
        service.updateTrackedOcrTask(4L, "SUCCESS", 100, "不应改动其他类型", null);
        assertEquals("CANCELLED", tasks.selectById(3L).getStatus());
        assertEquals("PENDING", tasks.selectById(4L).getStatus());
        service.deleteTask(7L, 1L);
        assertNull(tasks.selectById(1L));
    }
}
