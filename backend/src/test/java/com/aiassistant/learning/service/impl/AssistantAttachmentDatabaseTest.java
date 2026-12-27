package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.assistant.AssistantContextBinder;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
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

class AssistantAttachmentDatabaseTest {
    @Test
    void v52KeepsLegacyMessagesAndMapsTheNullableReplayColumn() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:replay_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=ROLE");
        try (var connection = db.getConnection(); var migration = new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream("/db/migration/V52__snapshot_assistant_message_replay.sql")), StandardCharsets.UTF_8)) {
            JdbcTemplate jdbc = new JdbcTemplate(db);
            jdbc.execute("""
                    CREATE TABLE assistant_message (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id BIGINT, user_id BIGINT, reply_to_message_id BIGINT,
                        role VARCHAR(20), message_type VARCHAR(20), content_text TEXT, reasoning_json TEXT, tool_plan_json TEXT,
                        model_name VARCHAR(100), token_input INT, token_output INT, feedback VARCHAR(16), feedback_at TIMESTAMP,
                        created_at TIMESTAMP, updated_at TIMESTAMP
                    )
                    """);
            jdbc.update("INSERT INTO assistant_message (id,role,content_text) VALUES (1,'USER','旧消息')");
            RunScript.execute(connection, migration);

            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.addMapper(AssistantMessageMapper.class);
            MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
            factory.setDataSource(db);
            factory.setConfiguration(configuration);
            factory.setTransactionFactory(new SpringManagedTransactionFactory());
            var messages = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject())).getMapper(AssistantMessageMapper.class);
            var legacy = messages.selectById(1L);
            assertEquals("旧消息", legacy.getContentText());
            assertNull(legacy.getReplayJson());
            var next = new AssistantMessage();
            next.setRole("USER");
            next.setContentText("[附件：《讲义》]\n问题");
            next.setReplayJson("{\"contentText\":\"问题\",\"contextType\":\"MATERIAL\",\"contextId\":83,\"materialIds\":[83]}");
            assertEquals(1, messages.insert(next));
            assertEquals(next.getReplayJson(), messages.selectById(next.getId()).getReplayJson());
        }
    }

    @Test
    void v51PreservesLegacySessionAndRoundTripsFiveOrderedLongIdsBeforeClearingTheGroup() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:attachments_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        try (var connection = db.getConnection(); var migration = new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream("/db/migration/V51__bind_assistant_materials.sql")), StandardCharsets.UTF_8)) {
            JdbcTemplate jdbc = new JdbcTemplate(db);
            jdbc.execute("""
                    CREATE TABLE assistant_session (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT, title VARCHAR(200),
                        status VARCHAR(20), pinned INT, current_context_type VARCHAR(32), current_context_id BIGINT,
                        current_material_id BIGINT, current_question_set_id BIGINT, current_practice_session_id BIGINT,
                        pending_action_type VARCHAR(32), pending_action_payload_json CLOB,
                        last_message_at TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                    )
                    """);
            jdbc.execute("""
                    CREATE TABLE study_material (
                        id BIGINT PRIMARY KEY, user_id BIGINT, title VARCHAR(200), parse_status VARCHAR(20), deleted INT DEFAULT 0
                    )
                    """);
            jdbc.update("""
                    INSERT INTO assistant_session (id,user_id,title,current_context_type,current_context_id,current_material_id)
                    VALUES (41,7,'旧会话','MATERIAL',20,20)
                    """);
            RunScript.execute(connection, migration);

            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.addMapper(AssistantSessionMapper.class);
            configuration.addMapper(StudyMaterialMapper.class);
            MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
            factory.setDataSource(db);
            factory.setConfiguration(configuration);
            factory.setTransactionFactory(new SpringManagedTransactionFactory());
            SqlSessionTemplate sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
            var sessions = sql.getMapper(AssistantSessionMapper.class);
            var binder = new AssistantContextBinder(null, null, sql.getMapper(StudyMaterialMapper.class));

            var legacy = sessions.selectById(41L);
            assertEquals(20L, legacy.getCurrentMaterialId());
            assertNull(legacy.getCurrentMaterialIds());
            assertTrue(legacy.boundMaterialIds().isEmpty());

            // 相邻的超大 ID 会在 JavaScript Number 中丢失精度，数据库往返要逐个保留并维持选择顺序。
            var ids = List.of(Long.MAX_VALUE, Long.MAX_VALUE - 2, Long.MAX_VALUE - 1,
                    Long.MAX_VALUE - 4, Long.MAX_VALUE - 3);
            for (Long id : ids) {
                jdbc.update("INSERT INTO study_material (id,user_id,parse_status) VALUES (?,7,'SUCCESS')", id);
            }
            var request = new AssistantMessageSendRequest();
            request.setMaterialIds(ids);
            binder.bindAttachments(legacy, request);
            assertEquals(1, sessions.updateById(legacy));
            var grouped = sessions.selectById(41L);
            assertEquals("MATERIALS", grouped.getCurrentContextType());
            assertNull(grouped.getCurrentContextId());
            assertNull(grouped.getCurrentMaterialId());
            assertEquals(ids, grouped.boundMaterialIds());

            request.setMaterialIds(List.of(ids.get(2)));
            binder.bindAttachments(grouped, request);
            assertEquals(1, sessions.updateById(grouped));
            var single = sessions.selectById(41L);
            assertEquals("MATERIAL", single.getCurrentContextType());
            assertEquals(ids.get(2), single.getCurrentMaterialId());
            assertNull(single.getCurrentMaterialIds());
            assertTrue(single.boundMaterialIds().isEmpty());
        }
    }
}
