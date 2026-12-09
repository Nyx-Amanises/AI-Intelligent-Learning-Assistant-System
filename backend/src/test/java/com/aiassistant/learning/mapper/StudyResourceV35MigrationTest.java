package com.aiassistant.learning.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验证 V35 迁移：清理所有外链/无正文条目、补全封面并扩充完整 PDF 与中文课程知识库。
 */
class StudyResourceV35MigrationTest {

    @Test
    void v35RemovesLinkOnlyEntriesAndPopulatesRichFullTextResourcesWithCovers() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:v35_expand_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE study_material (id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, deleted INT DEFAULT 0)");

        for (String file : List.of(
                "V18__create_study_resource_library.sql",
                "V19__seed_learning_resources.sql",
                "V20__classify_course_resources.sql",
                "V21__seed_full_course_catalog.sql",
                "V22__add_resource_cover_url.sql",
                "V23__seed_verified_resource_covers.sql",
                "V24__add_resource_catalog_metadata.sql",
                "V27__add_hosted_book_document.sql",
                "V28__seed_complete_open_books.sql",
                "V29__seed_foundation_open_books.sql",
                "V35__cleanup_link_only_and_expand_library.sql",
                "V36__expand_massive_knowledge_library.sql"
        )) {
            runMigration(dataSource, file);
        }

        // 1. 彻底清理所有仅链接/无正文/未登记全文授权的条目
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM study_resource WHERE resource_type = 'EXTERNAL' OR license_code = 'LINK_ONLY' OR access_mode = 'CATALOG_ONLY' OR content_text IS NULL",
                Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM study_resource WHERE license_note LIKE '%未登记全文再分发授权%' OR license_note LIKE '%仅提供官方链接%'",
                Integer.class));

        // 2. 扩充后的总资源数：超过 300 份已发布完整资料
        Integer publishedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM study_resource WHERE status = 'PUBLISHED'", Integer.class);
        assertNotNull(publishedCount);
        assertTrue(publishedCount >= 300, "Expected at least 300 published full-text resources, got " + publishedCount);

        // 3. 所有已发布资源均有高清封面与真实正文，且物理文件均存在
        Path projectRoot = Path.of(System.getProperty("basedir", ".")).toAbsolutePath().getParent();
        List<Map<String, Object>> published = jdbc.queryForList(
                "SELECT title, cover_url, document_url, LENGTH(content_text) AS body_len FROM study_resource WHERE status = 'PUBLISHED'");
        for (Map<String, Object> row : published) {
            String title = String.valueOf(row.get("title"));
            String coverUrl = (String) row.get("cover_url");
            String documentUrl = (String) row.get("document_url");
            Number bodyLen = (Number) row.get("body_len");

            assertNotNull(coverUrl, "Missing cover_url for " + title);
            assertTrue(coverUrl.startsWith("/open-books/"), "Unexpected cover_url for " + title + ": " + coverUrl);
            assertTrue(Files.isRegularFile(projectRoot.resolve("frontend/public" + coverUrl)),
                    "Cover file missing on disk: " + coverUrl);
            assertTrue(bodyLen != null && bodyLen.longValue() >= 500, "Content too short for " + title);
            if (documentUrl != null) {
                Path pdfPath = projectRoot.resolve("frontend/public" + documentUrl);
                assertTrue(Files.isRegularFile(pdfPath), "PDF missing on disk: " + documentUrl);
            }
        }

        // 4. 覆盖丰富学科
        List<String> subjects = jdbc.queryForList(
                "SELECT DISTINCT subject FROM study_resource WHERE status = 'PUBLISHED'", String.class);
        assertTrue(subjects.containsAll(List.of(
                "计算机", "操作系统", "计算机网络", "数据库", "人工智能", "软件工程", "离散数学",
                "高等数学", "线性代数", "大学物理", "化学", "大学英语", "哲学", "历史", "文学"
        )), "Subjects present: " + subjects);

        // 5. 验证 V35 & V36 重复执行幂等
        int totalBefore = jdbc.queryForObject("SELECT COUNT(*) FROM study_resource", Integer.class);
        runMigration(dataSource, "V35__cleanup_link_only_and_expand_library.sql");
        runMigration(dataSource, "V36__expand_massive_knowledge_library.sql");
        int totalAfter = jdbc.queryForObject("SELECT COUNT(*) FROM study_resource", Integer.class);
        assertEquals(totalBefore, totalAfter);
        assertFalse(published.isEmpty());
    }

    private void runMigration(JdbcDataSource dataSource, String filename) throws Exception {
        var resource = getClass().getClassLoader().getResource("db/migration/" + filename);
        assertNotNull(resource, "Missing migration: " + filename);
        try (Connection conn = dataSource.getConnection();
             InputStreamReader reader = new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8)) {
            RunScript.execute(conn, reader);
        }
    }
}
