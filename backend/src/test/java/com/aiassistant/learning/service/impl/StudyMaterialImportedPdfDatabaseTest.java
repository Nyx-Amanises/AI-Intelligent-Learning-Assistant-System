package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedPage;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.common.util.QuestionKnowledgeScope;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.dto.material.MaterialParseRequest;
import com.aiassistant.learning.dto.material.MaterialUpdateRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.StudyMaterialService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

/** 使用真实的 MyBatis-Plus 列选择、更新策略和事务验证 PDF 原文快照与物理页码。 */
class StudyMaterialImportedPdfDatabaseTest {
    private JdbcTemplate db;
    private StudyMaterialService service;
    private StudyMaterialMapper materials;
    private MaterialSegmentMapper segments;

    @BeforeEach
    void setUp() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:imported_pdf_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(source);
        db.execute("""
                CREATE TABLE study_material (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT, title VARCHAR(200), material_type VARCHAR(20),
                    source_type VARCHAR(20), file_name VARCHAR(255), file_url VARCHAR(500), file_size BIGINT,
                    cover_url VARCHAR(500), parse_status VARCHAR(20), parse_error_message VARCHAR(500),
                    parse_attempt_id VARCHAR(36), summary_status VARCHAR(20), summary_generation_mode VARCHAR(20),
                    difficulty_level INT, tags VARCHAR(255), description VARCHAR(500), total_pages INT,
                    total_characters INT, last_study_time TIMESTAMP, chunk_strategy VARCHAR(50), chunk_size INT,
                    chunk_overlap INT, content_hash VARCHAR(64), shared_vector_resource_id BIGINT, source_text CLOB,
                    deleted INT DEFAULT 0, created_at TIMESTAMP, updated_at TIMESTAMP)
                """);
        db.execute("""
                CREATE TABLE material_segment (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY, material_id BIGINT, segment_no INT, page_no INT,
                    section_title VARCHAR(255), content_text CLOB, token_estimate INT, keywords VARCHAR(255),
                    embedding_status VARCHAR(20), created_at TIMESTAMP, updated_at TIMESTAMP,
                    UNIQUE (material_id, segment_no))
                """);
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(StudyMaterialMapper.class);
        configuration.addMapper(MaterialSegmentMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        factory.setTransactionFactory(new SpringManagedTransactionFactory());
        var session = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        materials = session.getMapper(StudyMaterialMapper.class);
        segments = session.getMapper(MaterialSegmentMapper.class);
        var tx = new DataSourceTransactionManager(source);
        var target = new StudyMaterialServiceImpl(segments, new FileStorageProperties(), null, null, null, tx);
        ReflectionTestUtils.setField(target, "baseMapper", materials);
        var transactions = new TransactionInterceptor();
        transactions.setTransactionManager(tx);
        transactions.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(transactions);
        service = (StudyMaterialService) proxy.getProxy();
    }

    @Test
    void importAndPrivateRechunkKeepLeadingMiddleAndTrailingBlankPages() {
        String body = "第二页内容".repeat(65);
        ParsedFile pdf = pdf("", body, "", "第四页例题", "");
        Long id = create(pdf);
        String source = "\f" + body + "\f\f第四页例题\f";
        assertSnapshot(id, 41L, source, 5);
        assertPages(id, 2, 4);

        var request = new MaterialParseRequest();
        request.setChunkSize(200);
        request.setChunkOverlap(0);
        service.parseMaterial(7L, id, request);
        assertSnapshot(id, null, source, 5);
        assertEquals(200, materials.selectById(id).getChunkSize());
        assertPages(id, 2, 2, 4);
        var rows = rows(id);
        assertEquals(body, rows.get(0).getContentText() + rows.get(1).getContentText());
        assertEquals(List.of("第四页例题"), QuestionKnowledgeScope.filterSegmentsByScope(rows, 3, 4, List.of())
                .stream().map(MaterialSegment::getContentText).toList());
        assertThrows(BusinessException.class, () -> QuestionKnowledgeScope.filterSegmentsByScope(rows, 3, 3, List.of()));

        service.refreshImportedPdf(7L, id, 41L, materials.selectById(id).getContentHash(), pdf("迟到的识别结果"));
        assertSnapshot(id, null, source, 5);
        assertEquals(rows, rows(id));
    }

    @Test
    void longBookKeepsPagesAndTextBeyondCatalogPreviewLimits() {
        String body = "这是可检索的正文。".repeat(300);
        ParsedFile pdf = MaterialFileParser.fromPdfPages(IntStream.rangeClosed(1, 205)
                .mapToObj(page -> new ParsedPage(page, page == 205 ? "末页习题" : body)).toList());
        assertTrue(pdf.text().length() > 500_000);
        Long id = create(pdf);
        assertEquals(205, materials.selectById(id).getTotalPages());
        assertEquals(pdf.text().length(), materials.selectById(id).getTotalCharacters());
        assertEquals(List.of("末页习题"), QuestionKnowledgeScope.filterSegmentsByScope(rows(id), 205, 205, List.of())
                .stream().map(MaterialSegment::getContentText).toList());
    }

    @Test
    void refreshUpgradesLegacyTextWithoutOverwritingEditedMetadataAndDetectsPageOnlyChanges() {
        Long id = create(null);
        String legacyHash = MaterialTextChunker.contentHash("旧版摘要");
        assertEquals(legacyHash, materials.selectById(id).getContentHash());
        var edit = new MaterialUpdateRequest();
        edit.setTitle("我的复习资料");
        edit.setTags("期末,高数");
        edit.setDifficultyLevel(5);
        edit.setDescription("下周复习");
        service.updateMaterialInfo(7L, id, edit);
        service.refreshImportedPdf(7L, id, 41L, legacyHash, pdf("定理", "", "例题"));
        assertSnapshot(id, 41L, "定理\f\f例题", 3);
        assertPages(id, 1, 3);
        var saved = materials.selectById(id);
        assertEquals("我的复习资料", saved.getTitle());
        assertEquals("期末,高数", saved.getTags());
        assertEquals(5, saved.getDifficultyLevel());
        assertEquals("下周复习", saved.getDescription());

        // 内容相同但分页不同，必须改动 hash 和页码，不能复用旧的页码映射。
        var moved = pdf("", "定理", "例题");
        service.refreshImportedPdf(7L, id, 41L, saved.getContentHash(), moved);
        assertSnapshot(id, 41L, "\f定理\f例题", 3);
        assertPages(id, 2, 3);
        var current = rows(id);
        service.refreshImportedPdf(7L, id, 41L, materials.selectById(id).getContentHash(), moved);
        service.refreshImportedPdf(7L, id, 41L, saved.getContentHash(), pdf("过期结果"));
        assertEquals(current, rows(id));
    }

    @Test
    void mismatchedOwnerResourceAndLocallyChangedTextSkipRefresh() {
        Long id = create(pdf("原内容"));
        String hash = materials.selectById(id).getContentHash();
        var original = rows(id);
        service.refreshImportedPdf(8L, id, 41L, hash, pdf("错误用户"));
        service.refreshImportedPdf(7L, id, 42L, hash, pdf("错误来源"));
        assertSnapshot(id, 41L, "原内容", 1);
        db.update("UPDATE study_material SET source_text=? WHERE id=?", "人工修订", id);
        service.refreshImportedPdf(7L, id, 41L, hash, pdf("新版本"));
        assertEquals("人工修订", materials.findOwnedSourceText(7L, id));
        assertEquals(original, rows(id));
    }

    @Test
    void failedSegmentReplacementRollsBackTextHashAndOriginalSegments() {
        Long id = create(pdf("原内容"));
        var original = rows(id);
        db.execute("ALTER TABLE material_segment ADD CONSTRAINT reject_second_segment CHECK (segment_no < 2)");
        String hash = materials.selectById(id).getContentHash();
        assertThrows(DataIntegrityViolationException.class,
                () -> service.refreshImportedPdf(7L, id, 41L, hash, pdf("开头", "第二个分段")));
        assertSnapshot(id, 41L, "原内容", 1);
        assertEquals(original, rows(id));
    }

    private Long create(ParsedFile pdf) {
        var request = new MaterialCreateRequest();
        request.setTitle("公共资料");
        request.setContentText("旧版摘要");
        request.setMaterialType(pdf == null ? "TEXT" : "PDF");
        request.setSharedVectorResourceId(41L);
        request.setParsedPdf(pdf);
        return service.createTextMaterial(7L, request);
    }

    private static ParsedFile pdf(String... pages) {
        return MaterialFileParser.fromPdfPages(IntStream.range(0, pages.length)
                .mapToObj(index -> new ParsedPage(index + 1, pages[index])).toList());
    }

    private void assertSnapshot(Long id, Long sharedId, String source, int pageCount) {
        var saved = materials.selectById(id);
        assertEquals("PDF", saved.getMaterialType());
        assertEquals("SUCCESS", saved.getParseStatus());
        assertEquals(sharedId, saved.getSharedVectorResourceId());
        assertEquals(pageCount, saved.getTotalPages());
        assertEquals(source, materials.findOwnedSourceText(7L, id));
        assertEquals(MaterialTextChunker.contentHash("PDF[" + source + "]"), saved.getContentHash());
    }

    private List<MaterialSegment> rows(Long id) {
        return segments.selectList(Wrappers.<MaterialSegment>lambdaQuery()
                .eq(MaterialSegment::getMaterialId, id).orderByAsc(MaterialSegment::getSegmentNo));
    }

    private void assertPages(Long id, Integer... expected) {
        assertEquals(List.of(expected), rows(id).stream().map(MaterialSegment::getPageNo).toList());
    }
}
