package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.vo.assistant.AssistantMessageVO;
import com.aiassistant.learning.vo.assistant.AssistantToolCallVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/** 用实际 SQL 覆盖会话摘要和消息翻页的用户、会话、游标边界。 */
class AssistantHistoryDatabaseTest {
    private JdbcTemplate jdbc;
    private AssistantMessageMapper messages;
    private AssistantServiceImpl service;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:history_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=ROLE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(db);
        jdbc.execute("""
                CREATE TABLE assistant_session (
                    id BIGINT PRIMARY KEY, user_id BIGINT, title VARCHAR(200), status VARCHAR(20), pinned INT,
                    current_context_type VARCHAR(32), current_context_id BIGINT, current_material_id BIGINT,
                    current_material_ids VARCHAR(255), current_question_set_id BIGINT, current_practice_session_id BIGINT,
                    pending_action_type VARCHAR(32), pending_action_payload_json TEXT, last_message_at TIMESTAMP,
                    created_at TIMESTAMP, updated_at TIMESTAMP);
                CREATE TABLE assistant_message (
                    id BIGINT PRIMARY KEY, session_id BIGINT, user_id BIGINT, reply_to_message_id BIGINT,
                    role VARCHAR(20), message_type VARCHAR(20), content_text TEXT, replay_json TEXT,
                    reasoning_json TEXT, tool_plan_json TEXT, model_name VARCHAR(100), token_input INT, token_output INT,
                    feedback VARCHAR(16), feedback_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP);
                CREATE TABLE assistant_tool_call (
                    id BIGINT PRIMARY KEY, session_id BIGINT, message_id BIGINT, tool_name VARCHAR(80), tool_args_json TEXT,
                    tool_result_json TEXT, summary_text TEXT, status VARCHAR(20), error_message TEXT,
                    started_at TIMESTAMP, finished_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP);
                INSERT INTO assistant_session (id,user_id,title) VALUES (1,7,'主会话'),(2,7,'空会话'),(3,8,'他人会话'),(4,7,'其他会话');
                INSERT INTO assistant_message (id,session_id,user_id,role,reply_to_message_id,content_text) VALUES
                    (10,1,7,'USER',NULL,'原问题'),(11,3,8,'USER',NULL,'其他人'),
                    (13,1,7,'USER',NULL,'下一轮'),(14,1,7,'ASSISTANT',10,'交错完成'),
                    (15,4,7,'USER',NULL,'另一个会话'),(16,1,7,'ASSISTANT',13,'新回复'),
                    (30,1,8,'USER',NULL,'归属不一致的记录');
                INSERT INTO assistant_tool_call (id,session_id,message_id) VALUES
                    (41,1,10),(42,1,13),(43,4,10),(44,1,10);
                """);
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(AssistantSessionMapper.class);
        config.addMapper(AssistantMessageMapper.class);
        config.addMapper(AssistantToolCallMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(config);
        factory.setDataSource(db);
        factory.setTransactionFactory(new SpringManagedTransactionFactory());
        var sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        messages = sql.getMapper(AssistantMessageMapper.class);
        service = new AssistantServiceImpl(sql.getMapper(AssistantSessionMapper.class), messages,
                sql.getMapper(AssistantToolCallMapper.class), null, null, null, null, null, new ObjectMapper(), Runnable::run);
    }

    @Test
    void listOnlyReadsSummaryColumnsWithoutPendingActionPayloadOrBindings() {
        jdbc.execute("ALTER TABLE assistant_session DROP COLUMN pending_action_payload_json");
        jdbc.execute("ALTER TABLE assistant_session DROP COLUMN current_material_ids");
        jdbc.update("UPDATE assistant_session SET pinned=1, current_context_type='MATERIAL', current_context_id=91 WHERE id=1");

        var first = service.pageSessions(7L, 1L, 30L).getRecords().get(0);
        assertEquals(1L, first.getId());
        assertEquals("主会话", first.getTitle());
        assertEquals(1, first.getPinned());
        assertEquals("MATERIAL", first.getCurrentContextType());
        assertEquals(91L, first.getCurrentContextId());
        assertEquals("新回复", first.getLastMessagePreview());
    }

    @Test
    void latestPreviewsAreBoundedAndNeverMixUsersOrSessions() {
        String longBody = "内容".repeat(500);
        jdbc.update("UPDATE assistant_message SET content_text=? WHERE id=16", longBody);
        var previews = messages.selectLatestPreviews(7L, List.of(1L, 2L, 3L, 4L, 999L));
        assertEquals(3, previews.size());
        assertEquals(longBody.substring(0, 320), previews.stream().filter(row -> row.getSessionId() == 1L)
                .findFirst().orElseThrow().getContentText());
        assertNull(previews.stream().filter(row -> row.getSessionId() == 2L).findFirst().orElseThrow().getContentText());
        assertEquals("另一个会话", previews.stream().filter(row -> row.getSessionId() == 4L)
                .findFirst().orElseThrow().getContentText());
        assertTrue(messages.selectLatestPreviews(8L, List.of(1L, 2L)).isEmpty());
        assertEquals(longBody.substring(0, 80) + "...", service.pageSessions(7L, 1L, 10L).getRecords().stream()
                .filter(row -> row.getId() == 1L).findFirst().orElseThrow().getLastMessagePreview());
    }

    @Test
    void latestReaderSessionResolvesOnlyOwnedBooksWithHistoryAndIgnoresPinsAndOtherContexts() {
        jdbc.execute("""
                CREATE TABLE study_material (id BIGINT PRIMARY KEY, user_id BIGINT, deleted INT);
                CREATE TABLE study_resource_user (user_id BIGINT, resource_id BIGINT, material_id BIGINT);
                INSERT INTO study_material VALUES (91,7,0), (92,8,0), (93,7,1);
                INSERT INTO study_resource_user VALUES (7,501,91), (8,501,92), (7,502,92), (8,503,91), (7,504,93);
                UPDATE assistant_session SET current_context_type='MATERIAL', status='ACTIVE', current_material_id=91,
                    last_message_at='2026-12-20 12:00:00';
                UPDATE assistant_session SET last_message_at=NULL WHERE id=2;
                UPDATE assistant_session SET current_material_id=92 WHERE id=3;
                UPDATE assistant_session SET pinned=1, last_message_at='2026-12-19 12:00:00' WHERE id=4;
                INSERT INTO assistant_session (id,user_id,status,current_context_type,current_material_id,last_message_at)
                    VALUES (5,7,'ACTIVE','QUESTION_SET',91,CURRENT_TIMESTAMP),
                        (6,7,'ARCHIVED','MATERIAL',91,CURRENT_TIMESTAMP), (7,7,'ACTIVE','MATERIAL',92,CURRENT_TIMESTAMP),
                        (8,7,'ACTIVE','MATERIAL',93,CURRENT_TIMESTAMP), (9,8,'ACTIVE','MATERIAL',91,CURRENT_TIMESTAMP);
                """);
        var session = service.getLatestReaderSession(7L, 91L, null);
        assertEquals(1L, session.getId());
        assertEquals(4, session.getMessages().size());
        assertEquals(3, session.getRecentToolCalls().size());
        assertEquals(1L, service.getLatestReaderSession(7L, null, 501L).getId());
        assertEquals(3L, service.getLatestReaderSession(8L, null, 501L).getId());
        assertNull(service.getLatestReaderSession(7L, 92L, null));
        assertNull(service.getLatestReaderSession(7L, null, 502L));
        assertNull(service.getLatestReaderSession(7L, null, 503L));
        assertNull(service.getLatestReaderSession(7L, null, 504L));
        assertThrows(BusinessException.class, () -> service.getLatestReaderSession(7L, 91L, 501L));
        assertThrows(BusinessException.class, () -> service.getLatestReaderSession(7L, null, null));
        assertThrows(BusinessException.class, () -> service.getLatestReaderSession(7L, null, 0L));
    }

    @Test
    void cursorIsExclusiveStableDuringNewWritesAndKeepsParentToolCallsAcrossPages() {
        var latest = service.getSessionDetail(7L, 1L, 2);
        assertTrue(latest.isHasMoreMessages());
        assertEquals(List.of(14L, 16L), latest.getMessages().stream().map(AssistantMessageVO::getId).toList());
        assertEquals(List.of(41L, 42L, 44L), latest.getRecentToolCalls().stream().map(AssistantToolCallVO::getId).toList());
        jdbc.update("INSERT INTO assistant_message (id,user_id,session_id,role) VALUES (32,7,1,'USER')");
        var older = service.getSessionDetail(7L, 1L, 2, 14L);
        assertFalse(older.isHasMoreMessages());
        assertEquals(List.of(10L, 13L), older.getMessages().stream().map(AssistantMessageVO::getId).toList());
        var one = service.getSessionDetail(7L, 1L, 1, 16L);
        assertTrue(one.isHasMoreMessages());
        assertEquals(List.of(41L, 44L), one.getRecentToolCalls().stream().map(AssistantToolCallVO::getId).toList());
        var exhausted = service.getSessionDetail(7L, 1L, 2, 10L);
        assertFalse(exhausted.isHasMoreMessages());
        assertTrue(exhausted.getMessages().isEmpty());
        assertTrue(exhausted.getRecentToolCalls().isEmpty());
        assertThrows(BusinessException.class, () -> service.getSessionDetail(8L, 1L, 20, 100L));
    }

    @Test
    void versionToolCallsLoadByAnswerIdAndIncludeLegacyParentCallsAcrossPages() {
        jdbc.update("""
                INSERT INTO assistant_message (id,session_id,user_id,role,reply_to_message_id,content_text)
                VALUES (17,1,7,'ASSISTANT',10,'重新生成')""");
        jdbc.update("INSERT INTO assistant_tool_call (id,session_id,message_id) VALUES (45,1,17),(46,1,16),(47,4,17)");
        var latest = service.getSessionDetail(7L, 1L, 1);
        assertEquals(List.of(17L), latest.getMessages().stream().map(AssistantMessageVO::getId).toList());
        assertEquals(List.of(41L, 44L, 45L), latest.getRecentToolCalls().stream().map(AssistantToolCallVO::getId).toList());
        var older = service.getSessionDetail(7L, 1L, 1, 17L);
        assertEquals(List.of(42L, 46L), older.getRecentToolCalls().stream().map(AssistantToolCallVO::getId).toList());
    }

    @Test
    void limitsHaveDefaultAndMaximumAndHasMoreUsesOneLookaheadRow() {
        jdbc.update("INSERT INTO assistant_message (id,user_id,session_id,role) SELECT n,7,2,'USER' FROM system_range(100,200) AS ids(n)");
        assertEquals(30, service.getSessionDetail(7L, 2L, null).getMessages().size());
        var limited = service.getSessionDetail(7L, 2L, Integer.MAX_VALUE);
        assertEquals(100, limited.getMessages().size());
        assertTrue(limited.isHasMoreMessages());
        var end = service.getSessionDetail(7L, 2L, 1, limited.getMessages().get(0).getId());
        assertEquals(100L, end.getMessages().get(0).getId());
        assertFalse(end.isHasMoreMessages());
    }
}
