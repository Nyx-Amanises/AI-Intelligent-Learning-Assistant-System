package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.controller.StudyResourceController;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUploadRequest;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.StudyResourceMapper;
import com.aiassistant.learning.mapper.StudyResourceUserMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class AdminResourceUploadAndStatsTest {

    @TempDir
    Path tempDir;

    private SqlSession session;
    private StudyResourceServiceImpl service;
    private StudyResourceController controller;
    private SysUserMapper userMapper;
    private AdminResourceMetadataExtractor metadataExtractor;
    private StudyMaterialService materialService;
    private FileStorageProperties props;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:admin_upload_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TABLE study_material (
                  id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL,
                  deleted INT NOT NULL DEFAULT 0, title VARCHAR(200),
                  source_text CLOB, description VARCHAR(500),
                  shared_vector_resource_id BIGINT NULL
                )
                """);
        for (String migration : List.of(
                "V18__create_study_resource_library.sql",
                "V20__classify_course_resources.sql",
                "V22__add_resource_cover_url.sql",
                "V24__add_resource_catalog_metadata.sql",
                "V27__add_hosted_book_document.sql",
                "V37__add_resource_full_char_count.sql",
                "V43__add_resource_view_and_bookmark_stats.sql"
        )) {
            try (Connection conn = dataSource.getConnection();
                    var reader = new InputStreamReader(
                            Objects.requireNonNull(getClass().getResourceAsStream("/db/migration/" + migration)),
                            StandardCharsets.UTF_8)) {
                RunScript.execute(conn, reader);
            }
        }
        // V46 在 MySQL 使用单条多 ADD COLUMN ... AFTER 语法（H2 不支持），测试库直接补齐等价列。
        jdbc.execute("ALTER TABLE study_resource ADD COLUMN ocr_status VARCHAR(24) NOT NULL DEFAULT 'NOT_NEEDED'");
        jdbc.execute("ALTER TABLE study_resource ADD COLUMN ocr_message VARCHAR(500) NULL");
        jdbc.execute("ALTER TABLE study_resource ADD COLUMN ocr_updated_at DATETIME NULL");
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment("admin-upload-test", new JdbcTransactionFactory(), dataSource));
        configuration.addMapper(StudyResourceMapper.class);
        configuration.addMapper(StudyResourceUserMapper.class);
        session = new SqlSessionFactoryBuilder().build(configuration).openSession(true);

        StudyResourceMapper resourceMapper = session.getMapper(StudyResourceMapper.class);
        StudyResourceUserMapper userResourceMapper = session.getMapper(StudyResourceUserMapper.class);
        materialService = mock(StudyMaterialService.class);
        when(materialService.createTextMaterial(anyLong(), any())).thenAnswer(inv -> {
            long id = 500L + (long) inv.getArgument(0);
            jdbc.update("MERGE INTO study_material (id, user_id, deleted, title) VALUES (?, ?, 0, 'imported')",
                    id, inv.getArgument(0));
            return id;
        });

        userMapper = mock(SysUserMapper.class);
        SysUser admin = new SysUser();
        admin.setId(1L);
        admin.setRoleCode("ADMIN");
        admin.setStatus(1);
        when(userMapper.selectById(1L)).thenReturn(admin);

        SysUser student = new SysUser();
        student.setId(2L);
        student.setRoleCode("USER");
        student.setStatus(1);
        when(userMapper.selectById(2L)).thenReturn(student);

        props = new FileStorageProperties();
        props.setUploadDir(tempDir.toString());

        metadataExtractor = mock(AdminResourceMetadataExtractor.class);
        service = new StudyResourceServiceImpl(
                resourceMapper, userResourceMapper, materialService,
                mock(KnowledgeMasteryService.class), userMapper, props, metadataExtractor);
        controller = new StudyResourceController(service, props);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
        if (session != null) session.close();
    }

    @Test
    void scannedBookmarksWaitForRealPagesAndCompletionSkipsRemovedAndDeletedCopies() throws Exception {
        StudyResourceMapper books = session.getMapper(StudyResourceMapper.class);
        StudyResourceUserMapper links = session.getMapper(StudyResourceUserMapper.class);
        AdminResourceUploadRequest request = new AdminResourceUploadRequest();
        request.setTitle("扫描版习题");
        request.setSummary("这是简介");
        request.setSubject("操作系统");
        request.setResourceKind("EXERCISE_SET");
        request.setPublishNow(true);
        ResourceVO result = service.adminUpload(1L, request, new MockMultipartFile(
                "file", "习题.pdf", "application/pdf", createSamplePdf(3)), null);
        Long id = result.getId();
        assertEquals("FAILED", result.getOcrStatus());
        assertNull(service.bookmark(1L, id, true));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.importMaterial(1L, id)).getCode());
        assertEquals(1, books.updateOcrStatus(id, "FAILED", "PENDING", "重试"));
        assertNull(service.bookmark(2L, id, true));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.importMaterial(2L, id)).getCode());
        assertNull(links.lockLink(2L, id).getMaterialId());
        service.bookmark(1L, id, false);
        verify(materialService, never()).createTextMaterial(anyLong(), any());

        links.ensureLink(3L, id);
        links.setMaterialId(3L, id, 503L);
        StudyMaterial legacy = new StudyMaterial();
        legacy.setId(503L);
        legacy.setUserId(3L);
        legacy.setDeleted(0);
        legacy.setSharedVectorResourceId(id);
        legacy.setContentHash(MaterialTextChunker.contentHash(books.findById(id).getContentText()));
        when(materialService.getById(503L)).thenReturn(legacy);
        links.ensureLink(4L, id);
        links.setBookmarked(4L, id, true);
        links.setMaterialId(4L, id, 504L); // 已删除资料，不可自动重建。
        var ocr = mock(LocalPdfOcrService.class);
        var worker = new StudyResourceServiceImpl(books, links, materialService, mock(KnowledgeMasteryService.class),
                userMapper, props, metadataExtractor, ocr, null);
        Path pdf = tempDir.resolve("resources").resolve(result.getDocumentUrl().split("/")[4]).resolve("book.pdf");
        var parsed = MaterialFileParser.fromPdfSource("正文第一页\f\f正文第三页", 3);
        when(ocr.ocrPdfInPlace(eq(pdf), eq(3), any())).thenReturn(
                new LocalPdfOcrService.OcrExecutionResult(true, "识别完成", parsed, 1L));
        worker.runResourceOcrTask(id, pdf, 3, null);
        assertEquals("COMPLETED", books.findById(id).getOcrStatus());
        assertEquals(parsed.text(), books.findById(id).getContentText());
        assertNull(links.lockLink(1L, id).getMaterialId());
        assertEquals(502L, links.lockLink(2L, id).getMaterialId());
        assertEquals(503L, links.lockLink(3L, id).getMaterialId());
        assertEquals(504L, links.lockLink(4L, id).getMaterialId());
        var captured = ArgumentCaptor.forClass(MaterialCreateRequest.class);
        verify(materialService).createTextMaterial(anyLong(), captured.capture());
        assertEquals(parsed, captured.getValue().getParsedPdf());
        verify(materialService).refreshImportedPdf(3L, 503L, id, legacy.getContentHash(), parsed);
    }

    @Test
    void openingScanPagesDoNotHideReadableContentBeyondTheSearchPreview() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < 200; i++) doc.addPage(new PDPage());
            for (String text : List.of("This is the first readable exercise on page two hundred and one.",
                    "An additional exercise on the final page.")) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (var out = new PDPageContentStream(doc, page)) {
                    out.beginText();
                    out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    out.newLineAtOffset(60, 700);
                    out.showText(text);
                    out.endText();
                }
            }
            doc.save(bytes);
        }
        var request = new AdminResourceUploadRequest();
        request.setSubject("操作系统");
        request.setResourceKind("EXERCISE_SET");
        request.setPublishNow(true);
        ResourceVO result = service.adminUpload(1L, request, new MockMultipartFile(
                "file", "长习题集.pdf", "application/pdf", bytes.toByteArray()), null);
        assertEquals("NOT_NEEDED", result.getOcrStatus());
        assertEquals(502L, service.bookmark(2L, result.getId(), true));
        var captured = ArgumentCaptor.forClass(MaterialCreateRequest.class);
        verify(materialService).createTextMaterial(eq(2L), captured.capture());
        var pdf = captured.getValue().getParsedPdf();
        assertEquals(202, pdf.totalPages());
        assertEquals(List.of(201, 202), pdf.pages().stream().filter(p -> !p.text().isEmpty())
                .map(MaterialFileParser.ParsedPage::pageNo).toList());
        assertTrue(pdf.pages().get(201).text().contains("final page"));
    }

    @Test
    void hostedPdfUsesPhysicalPagesIncludingBlanksAndUpgradesLegacyImportInPlace() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            for (String text : List.of("", "First text page of the exercise set for operating systems.", "", "Exercise on page four.", "")) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (text.isEmpty()) continue;
                try (var out = new PDPageContentStream(doc, page)) {
                    out.beginText();
                    out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    out.newLineAtOffset(60, 700);
                    out.showText(text);
                    out.endText();
                }
            }
            doc.save(bytes);
        }
        var request = new AdminResourceUploadRequest();
        request.setSubject("操作系统");
        request.setResourceKind("EXERCISE_SET");
        request.setPublishNow(true);
        Long id = service.adminUpload(1L, request, new MockMultipartFile(
                "file", "习题.pdf", "application/pdf", bytes.toByteArray()), null).getId();
        assertEquals(502L, service.bookmark(2L, id, true));
        var captured = ArgumentCaptor.forClass(MaterialCreateRequest.class);
        verify(materialService).createTextMaterial(eq(2L), captured.capture());
        var pdf = captured.getValue().getParsedPdf();
        assertEquals(5, pdf.totalPages());
        assertEquals(List.of(2, 4), pdf.pages().stream().filter(p -> !p.text().isEmpty())
                .map(MaterialFileParser.ParsedPage::pageNo).toList());
        var copy = new StudyMaterial();
        copy.setId(502L);
        copy.setUserId(2L);
        copy.setDeleted(0);
        copy.setSharedVectorResourceId(id);
        copy.setContentHash(MaterialTextChunker.contentHash(captured.getValue().getContentText()));
        when(materialService.getById(502L)).thenReturn(copy);
        assertEquals(502L, service.importMaterial(2L, id));
        verify(materialService).refreshImportedPdf(2L, 502L, id, copy.getContentHash(), pdf);
        copy.setTotalPages(5);
        assertEquals(502L, service.importMaterial(2L, id));
        verify(materialService).refreshImportedPdf(anyLong(), anyLong(), anyLong(), any(), any());
    }

    @Test
    void recoveryEndsBothQueuedAndActiveOcrAndRejectsLateCompletion() throws Exception {
        StudyResourceMapper mapper = session.getMapper(StudyResourceMapper.class);
        AdminResourceUploadRequest request = new AdminResourceUploadRequest();
        request.setSubject("操作系统");
        request.setResourceKind("TEXTBOOK");
        MockMultipartFile file = new MockMultipartFile("file", "扫描版.pdf", "application/pdf", createSamplePdf(1));
        ResourceVO first = service.adminUpload(1L, request, file, null);
        ResourceVO second = service.adminUpload(1L, request, file, null);
        assertEquals(1, mapper.updateOcrStatus(first.getId(), first.getOcrStatus(), "PENDING", "排队中"));
        assertEquals(0, mapper.updateOcrStatus(first.getId(), first.getOcrStatus(), "PENDING", "重复入队"));
        assertEquals(1, mapper.updateOcrStatus(second.getId(), second.getOcrStatus(), "PENDING", "排队中"));
        assertEquals(1, mapper.updateOcrStatus(second.getId(), "PENDING", "PROCESSING", "识别中"));

        assertEquals(2, service.recoverInterruptedOcrTasks());
        assertEquals(0, service.recoverInterruptedOcrTasks());
        assertEquals(0, mapper.updateOcrStatus(first.getId(), "PENDING", "PROCESSING", "迟到的进度"));
        assertEquals(0, mapper.applyOcrResult(second.getId(), "旧正文", 3, null, "COMPLETED", "完成"));
        assertEquals("FAILED", mapper.findById(first.getId()).getOcrStatus());
        assertEquals("FAILED", mapper.findById(second.getId()).getOcrStatus());
    }

    @Test
    void adminUploadPdfGeneratesCoverTracksViewsAndCountsBookmarks() throws Exception {
        byte[] pdfBytes = createSamplePdf(3);
        MockMultipartFile pdfFile = new MockMultipartFile(
                "file", "操作系统导论.pdf", "application/pdf", pdfBytes);

        AdminResourceUploadRequest req = new AdminResourceUploadRequest();
        req.setTitle("操作系统导论（精编版）");
        req.setAuthor("Remzi Arpaci-Dusseau");
        req.setSubject("操作系统");
        req.setResourceKind("TEXTBOOK");
        req.setPublisher("开源教材社");
        req.setPublishNow(true);

        // 普通用户禁止上传
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.adminUpload(2L, req, pdfFile, null)).getCode());

        // 管理员上传 PDF：自动提取页数与首页封面
        ResourceVO uploaded = service.adminUpload(1L, req, pdfFile, null);
        assertNotNull(uploaded.getId());
        assertEquals("操作系统导论（精编版）", uploaded.getTitle());
        assertEquals(3, uploaded.getPageCount());
        assertEquals("PUBLISHED", uploaded.getStatus());
        assertEquals(0L, uploaded.getViewCount());
        assertEquals(0L, uploaded.getBookmarkCount());
        assertTrue(uploaded.getDocumentUrl().matches("^/api/resources/files/book-[a-f0-9]{16}/book\\.pdf$"));
        assertTrue(uploaded.getCoverUrl().matches("^/api/resources/files/book-[a-f0-9]{16}/cover\\.jpg$"));

        String slug = uploaded.getDocumentUrl().split("/")[4];
        assertTrue(Files.isRegularFile(tempDir.resolve("resources").resolve(slug).resolve("book.pdf")));
        assertTrue(Files.isRegularFile(tempDir.resolve("resources").resolve(slug).resolve("cover.jpg")));

        // 托管文件访问校验：合法文件返回 200 + 正确 MediaType，非法文件名返回 404
        var pdfResp = controller.hostedFile(slug, "book.pdf");
        assertEquals(HttpStatus.OK, pdfResp.getStatusCode());
        assertEquals(MediaType.APPLICATION_PDF, pdfResp.getHeaders().getContentType());

        var coverResp = controller.hostedFile(slug, "cover.jpg");
        assertEquals(HttpStatus.OK, coverResp.getStatusCode());
        assertEquals(MediaType.IMAGE_JPEG, coverResp.getHeaders().getContentType());

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "../secret.txt")).getStatusCode());

        // 浏览量自增验证
        ResourceVO detail1 = service.detail(null, uploaded.getId(), false);
        assertEquals(1L, detail1.getViewCount());
        ResourceVO detail2 = service.detail(2L, uploaded.getId(), false);
        assertEquals(2L, detail2.getViewCount());

        // 收藏人数统计验证
        service.bookmark(1L, uploaded.getId(), true);
        service.bookmark(2L, uploaded.getId(), true);

        ResourcePageQuery query = new ResourcePageQuery();
        query.setCurrent(1L);
        query.setSize(18L);
        var page = service.page(2L, query);
        assertEquals(1, page.getRecords().size());
        ResourceVO listed = page.getRecords().get(0);
        assertEquals(2L, listed.getViewCount());
        assertEquals(2L, listed.getBookmarkCount());
        assertTrue(listed.isBookmarked());

        // 取消收藏后人数同步减少
        service.bookmark(2L, uploaded.getId(), false);
        var pageAfter = service.page(null, query);
        assertEquals(1L, pageAfter.getRecords().get(0).getBookmarkCount());
    }

    @Test
    void adminUploadMarkdownBookWithCustomCoverWorks() {
        String markdown = "# 线性代数核心概念\n\n矩阵乘法与特征值分解是线性代数的基石。";
        MockMultipartFile mdFile = new MockMultipartFile(
                "file", "线性代数讲义.md", "text/markdown", markdown.getBytes(StandardCharsets.UTF_8));
        byte[] fakePng = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0, 0, 0};
        MockMultipartFile coverFile = new MockMultipartFile("coverFile", "cover.png", "image/png", fakePng);

        AdminResourceUploadRequest req = new AdminResourceUploadRequest();
        req.setSubject("线性代数");
        req.setResourceKind("COURSE_PACK");
        req.setPublishNow(true);

        ResourceVO uploaded = service.adminUpload(1L, req, mdFile, coverFile);
        assertEquals("线性代数讲义", uploaded.getTitle());
        assertTrue(uploaded.getDocumentUrl().endsWith("/full.txt"));
        assertTrue(uploaded.getCoverUrl().endsWith("/cover.png"));
        assertTrue(uploaded.getContentLength() > 10);
    }

    @Test
    void hostedFilesEnforcePublicationStatusAndAllowAdminPreviewWithoutPublicCache() throws Exception {
        byte[] pdfBytes = createSamplePdf(2);
        MockMultipartFile pdfFile = new MockMultipartFile(
                "file", "未发布讲义.pdf", "application/pdf", pdfBytes);

        AdminResourceUploadRequest draftReq = new AdminResourceUploadRequest();
        draftReq.setTitle("内部审校草稿");
        draftReq.setAuthor("教研室");
        draftReq.setSubject("计算机网络");
        draftReq.setResourceKind("TEXTBOOK");
        draftReq.setPublishNow(false);

        ResourceVO draft = service.adminUpload(1L, draftReq, pdfFile, null);
        assertEquals("DRAFT", draft.getStatus());
        String slug = draft.getDocumentUrl().split("/")[4];

        // 1. DRAFT 状态：匿名访客与普通用户均不可读取（返回 404），防止越权探测
        UserContext.clear();
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "book.pdf")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "cover.jpg")).getStatusCode());

        UserContext.setCurrentUserId(2L);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "book.pdf")).getStatusCode());

        // 2. DRAFT 状态：管理员可预览，但响应头必须禁止公共缓存（no-store）
        UserContext.setCurrentUserId(1L);
        var adminDraftResp = controller.hostedFile(slug, "book.pdf");
        assertEquals(HttpStatus.OK, adminDraftResp.getStatusCode());
        assertTrue(String.valueOf(adminDraftResp.getHeaders().getCacheControl()).contains("no-store"));

        // 3. 发布为 PUBLISHED 后：匿名与普通用户均可访问，并启用公共缓存
        ResourceStatusRequest publishReq = new ResourceStatusRequest();
        publishReq.setStatus("PUBLISHED");
        service.updateStatus(1L, draft.getId(), publishReq);

        UserContext.clear();
        var publishedResp = controller.hostedFile(slug, "book.pdf");
        assertEquals(HttpStatus.OK, publishedResp.getStatusCode());
        assertTrue(String.valueOf(publishedResp.getHeaders().getCacheControl()).contains("public"));

        // 4. 下架为 WITHDRAWN 后：匿名与普通用户立刻失去访问权，仅管理员可看
        ResourceStatusRequest withdrawReq = new ResourceStatusRequest();
        withdrawReq.setStatus("WITHDRAWN");
        service.updateStatus(1L, draft.getId(), withdrawReq);

        UserContext.clear();
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "book.pdf")).getStatusCode());
        UserContext.setCurrentUserId(2L);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile(slug, "book.pdf")).getStatusCode());
        UserContext.setCurrentUserId(1L);
        var adminWithdrawnResp = controller.hostedFile(slug, "book.pdf");
        assertEquals(HttpStatus.OK, adminWithdrawnResp.getStatusCode());
        assertTrue(String.valueOf(adminWithdrawnResp.getHeaders().getCacheControl()).contains("no-store"));

        // 5. 孤儿文件（无数据库记录）：即便管理员也返回 404
        Path orphanDir = tempDir.resolve("resources").resolve("book-orphan12345678");
        Files.createDirectories(orphanDir);
        Files.write(orphanDir.resolve("full.txt"), "secret".getBytes(StandardCharsets.UTF_8));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.hostedFile("book-orphan12345678", "full.txt")).getStatusCode());
    }

    @Test
    void adminAutofillByIdReadsHostedPdfMetadataAndStripsScannedPlaceholder() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle("深入理解计算机系统");
            info.setAuthor("Randal E. Bryant");
            info.setSubject("计算机系统");
            info.setKeywords("汇编, 虚拟内存");
            doc.save(out);
            pdfBytes = out.toByteArray();
        }
        MockMultipartFile pdfFile = new MockMultipartFile(
                "file", "csapp_scan.pdf", "application/pdf", pdfBytes);
        AdminResourceUploadRequest req = new AdminResourceUploadRequest();
        req.setSubject("计算机");
        req.setResourceKind("TEXTBOOK");
        req.setPublishNow(false);

        ResourceVO uploaded = service.adminUpload(1L, req, pdfFile, null);

        // 非管理员拒绝
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.adminAutofillById(2L, uploaded.getId(), null)).getCode());
        // 不存在的资源返回 404
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.adminAutofillById(1L, 999999L, null)).getCode());

        AdminResourceAutofillVO mockedVo = AdminResourceAutofillVO.builder()
                .title("深入理解计算机系统（原书第3版）")
                .subject("计算机组成原理")
                .author("Randal E. Bryant")
                .modelName("deepseek-chat")
                .build();
        when(metadataExtractor.extract(anyLong(), any())).thenReturn(mockedVo);

        AdminResourceAutofillRequest overrides = new AdminResourceAutofillRequest();
        overrides.setExistingTitle("CSAPP 手动书名");
        AdminResourceAutofillVO result = service.adminAutofillById(1L, uploaded.getId(), overrides);

        assertEquals("深入理解计算机系统（原书第3版）", result.getTitle());
        ArgumentCaptor<AdminResourceAutofillRequest> captor = ArgumentCaptor.forClass(AdminResourceAutofillRequest.class);
        org.mockito.Mockito.verify(metadataExtractor).extract(org.mockito.ArgumentMatchers.eq(1L), captor.capture());
        AdminResourceAutofillRequest captured = captor.getValue();
        assertEquals("PDF", captured.getFileType());
        assertEquals("CSAPP 手动书名", captured.getExistingTitle());
        assertEquals("深入理解计算机系统", captured.getPdfTitle());
        assertEquals("Randal E. Bryant", captured.getPdfAuthor());
        assertEquals("计算机系统", captured.getPdfSubject());
        assertEquals("汇编, 虚拟内存", captured.getPdfKeywords());
        // 扫描版占位文本不应被当成真实正文传给大模型
        org.junit.jupiter.api.Assertions.assertNull(captured.getSampleText());
    }

    private static byte[] createSamplePdf(int pages) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage());
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
