package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUpdateRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUploadRequest;
import com.aiassistant.learning.dto.resource.ResourceAdminPageQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.entity.StudyResourceUser;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.StudyResourceMapper;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import com.aiassistant.learning.mapper.StudyResourceUserMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.aiassistant.learning.vo.resource.ResourceBookmarkCount;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StudyResourceServiceImpl implements StudyResourceService {
    private static final Logger log = LoggerFactory.getLogger(StudyResourceServiceImpl.class);
    private static final String PUBLISHED = "PUBLISHED";
    private static final Set<String> STATUSES = Set.of(PUBLISHED, "WITHDRAWN", "DRAFT");
    private static final Set<String> RESOURCE_KINDS = Set.of("TEXTBOOK", "COURSE_PACK", "REVIEW_PACK", "EXERCISE_SET", "KNOWLEDGE_CARD");
    private static final String OPEN_RESOURCE = "OPEN_RESOURCE";
    private static final String CATALOG_ONLY = "CATALOG_ONLY";
    private static final Set<String> ACCESS_MODES = Set.of(OPEN_RESOURCE, CATALOG_ONLY);
    private static final long MAX_UPLOAD_BOOK_BYTES = 100L * 1024 * 1024;
    private static final long MAX_UPLOAD_COVER_BYTES = 5L * 1024 * 1024;
    private static final int MAX_STORED_TEXT_CHARS = 500_000;
    private static final int MIN_PDF_TEXT_LAYER_CHARS = 40;
    private static final String OCR_NOT_NEEDED = "NOT_NEEDED";
    private static final String OCR_PENDING = "PENDING";
    private static final String OCR_PROCESSING = "PROCESSING";
    private static final String OCR_COMPLETED = "COMPLETED";
    private static final String OCR_FAILED = "FAILED";
    private static final Pattern HOSTED_BOOK_PDF_URL = Pattern.compile("^/api/resources/files/([a-z0-9-]+)/book\\.pdf$");
    private static final Pattern STATIC_BOOK_PDF_URL = Pattern.compile("^/open-books/([a-z0-9-]+)/book\\.pdf$");
    private static final Pattern HOSTED_RESOURCE_FILE_URL = Pattern.compile("^/api/resources/files/([a-z0-9-]+)/.+$");
    // INTERNAL describes hosting; the licence separately records the actual rights in the work.
    private static final Set<String> HOSTED_LICENSES = Set.of("INTERNAL", "CC-BY-4.0", "CC-BY-SA-4.0",
            "CC-BY-NC-SA-4.0", "CC-BY-NC-3.0", "CC-BY-SA-3.0-US", "GFDL-1.2-or-later", "GFDL-1.3-or-later");
    private final StudyResourceMapper resourceMapper;
    private final StudyResourceUserMapper userResourceMapper;
    private final StudyMaterialService materialService;
    private final KnowledgeMasteryService masteryService;
    private final SysUserMapper userMapper;
    private final FileStorageProperties fileStorageProperties;
    private final AdminResourceMetadataExtractor metadataExtractor;
    private final LocalPdfOcrService localPdfOcrService;
    private final StudyResourceVectorIndexMapper sharedVectorIndexMapper;
    private final AiTaskService aiTaskService;
    @Autowired(required = false)
    private StudyResourceQuestionTemplateMapper questionTemplateMapper;
    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper) {
        this(resourceMapper, userResourceMapper, materialService, masteryService, userMapper,
                defaultStorageProperties(), null, null, null, null);
    }

    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper,
            FileStorageProperties fileStorageProperties) {
        this(resourceMapper, userResourceMapper, materialService, masteryService, userMapper,
                fileStorageProperties, null, null, null, null);
    }

    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper,
            FileStorageProperties fileStorageProperties,
            AdminResourceMetadataExtractor metadataExtractor) {
        this(resourceMapper, userResourceMapper, materialService, masteryService, userMapper,
                fileStorageProperties, metadataExtractor, null, null, null);
    }

    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper,
            FileStorageProperties fileStorageProperties,
            AdminResourceMetadataExtractor metadataExtractor,
            LocalPdfOcrService localPdfOcrService,
            StudyResourceVectorIndexMapper sharedVectorIndexMapper) {
        this(resourceMapper, userResourceMapper, materialService, masteryService, userMapper,
                fileStorageProperties, metadataExtractor, localPdfOcrService, sharedVectorIndexMapper, null);
    }

    @Autowired
    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper,
            FileStorageProperties fileStorageProperties,
            @Autowired(required = false) AdminResourceMetadataExtractor metadataExtractor,
            @Autowired(required = false) LocalPdfOcrService localPdfOcrService,
            @Autowired(required = false) StudyResourceVectorIndexMapper sharedVectorIndexMapper,
            @Autowired(required = false) @Lazy AiTaskService aiTaskService) {
        this.resourceMapper = resourceMapper;
        this.userResourceMapper = userResourceMapper;
        this.materialService = materialService;
        this.masteryService = masteryService;
        this.userMapper = userMapper;
        this.fileStorageProperties = fileStorageProperties == null ? defaultStorageProperties() : fileStorageProperties;
        this.metadataExtractor = metadataExtractor;
        this.localPdfOcrService = localPdfOcrService;
        this.sharedVectorIndexMapper = sharedVectorIndexMapper;
        this.aiTaskService = aiTaskService;
    }

    private static FileStorageProperties defaultStorageProperties() {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir("./uploads");
        return props;
    }

    @Override
    public PageVO<ResourceVO> page(Long userId, ResourcePageQuery query) {
        validatePage(query);
        if (Boolean.TRUE.equals(query.getBookmarkedOnly())) {
            requireUser(userId);
        }
        return queryPage(userId, query, PUBLISHED, query.getSubject(), Boolean.TRUE.equals(query.getBookmarkedOnly()), false);
    }

    @Override
    public ResourceVO detail(Long userId, Long resourceId) {
        return detail(userId, resourceId, true);
    }

    @Override
    public ResourceVO detail(Long userId, Long resourceId, boolean includeContent) {
        return detail(userId, resourceId, includeContent, true);
    }

    @Override
    public ResourceVO detail(Long userId, Long resourceId, boolean includeContent, boolean recordView) {
        requireId(resourceId);
        StudyResource resource = requirePublished(includeContent ? resourceMapper.findPublishedById(resourceId)
                : resourceMapper.findPublishedMetadata(resourceId));
        if (recordView) {
            resourceMapper.incrementViewCount(resourceId);
            resource.setViewCount((resource.getViewCount() == null ? 0L : resource.getViewCount()) + 1L);
        }
        List<StudyResource> single = List.of(resource);
        Map<Long, Long> counts = bookmarkCounts(single);
        return toVO(resource, visibleLinks(userId, single).get(resourceId), counts.getOrDefault(resourceId, 0L),
                includeContent, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long bookmark(Long userId, Long resourceId, boolean bookmarked) {
        requireUser(userId);
        requireId(resourceId);
        Long materialId = null;
        if (bookmarked) {
            // Saving a hosted resource also adds its readable copy to the user's material library.
            // Both writes share the transaction and resource lock, so retries cannot create duplicate copies.
            StudyResource resource = requirePublished(resourceMapper.lockById(resourceId));
            if ("INTERNAL".equals(resource.getResourceType())) {
                materialId = importPublishedMaterial(userId, resource, true);
            } else {
                userResourceMapper.ensureLink(userId, resourceId);
            }
        }
        // Removing a bookmark must not delete the user's imported copy, notes, or generated exercises.
        userResourceMapper.setBookmarked(userId, resourceId, bookmarked);
        return materialId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long importMaterial(Long userId, Long resourceId) {
        requireUser(userId);
        requireId(resourceId);
        StudyResource resource = requirePublished(resourceMapper.lockById(resourceId));
        return importPublishedMaterial(userId, resource, false);
    }

    private Long importPublishedMaterial(Long userId, StudyResource resource, boolean bookmark) {
        Long resourceId = resource.getId();
        if (!isImportable(resource)) {
            throw new BusinessException("该资源仅支持前往原站学习，不能导入");
        }
        String status = resource.getOcrStatus();
        boolean unfinished = "PDF".equals(resolveImportedMaterialType(resource))
                && (OCR_PENDING.equals(status) || OCR_PROCESSING.equals(status) || OCR_FAILED.equals(status));
        // 有文字层的教材也可由管理员重试 OCR。标题或简介可能已编辑，需要核对可读正文。
        ParsedFile readable = unfinished && resource.getContentText() != null
                && !isScannedPlaceholderText(resource, resource.getContentText()) ? readBookPdf(resource) : null;
        if (unfinished && readable == null) {
            if (bookmark) {
                userResourceMapper.ensureLink(userId, resourceId);
                return null;
            }
            throw new BusinessException(409, OCR_FAILED.equals(resource.getOcrStatus())
                    ? "教材 OCR 识别失败，暂时无法导入，请联系管理员重试" : "教材正在等待或进行 OCR 识别，请在识别完成后再导入");
        }
        validatePublication(resource);
        // The transaction, row locks and unique (user_id, resource_id) key make concurrent retries idempotent.
        userResourceMapper.ensureLink(userId, resourceId);
        StudyResourceUser link = userResourceMapper.lockLink(userId, resourceId);
        if (link == null || !userId.equals(link.getUserId()) || !resourceId.equals(link.getResourceId())) {
            throw new BusinessException(409, "导入记录暂时不可用，请重试");
        }
        if (link.getMaterialId() != null) {
            StudyMaterial existing = materialService.getById(link.getMaterialId());
            if (existing != null && userId.equals(existing.getUserId()) && Integer.valueOf(0).equals(existing.getDeleted())) {
                if (existing.getTotalPages() == null && resourceId.equals(existing.getSharedVectorResourceId())) {
                    ParsedFile pdf = readable != null ? readable : readBookPdf(resource);
                    if (pdf != null) refreshCopy(resource, existing, pdf);
                }
                return existing.getId();
            }
        }
        return createCopy(userId, resource, readable != null ? readable : readBookPdf(resource));
    }

    private ParsedFile readBookPdf(StudyResource resource) {
        String url = resource.getDocumentUrl();
        if (url == null) return null;
        Matcher uploaded = HOSTED_BOOK_PDF_URL.matcher(url);
        Matcher bundled = STATIC_BOOK_PDF_URL.matcher(url);
        Path path;
        if (uploaded.matches()) {
            path = Path.of(fileStorageProperties.getUploadDir(), "resources", uploaded.group(1), "book.pdf");
        } else if (bundled.matches()) {
            String body = resource.getContentText();
            if (body != null && body.contains("\f") && resource.getPageCount() != null) {
                ParsedFile stored = MaterialFileParser.fromPdfSource(body, resource.getPageCount());
                if (stored != null && !stored.text().isBlank()) return stored;
            }
            String configured = fileStorageProperties.getOpenBooksDir();
            List<Path> roots = configured == null || configured.isBlank()
                    ? List.of(Path.of("../frontend/public/open-books"), Path.of("frontend/public/open-books"),
                            Path.of("/opt/ai-learning-assistant/frontend/open-books"))
                    : List.of(Path.of(configured));
            path = roots.stream().map(root -> root.resolve(bundled.group(1)).resolve("book.pdf"))
                    .filter(Files::isRegularFile).findFirst().orElse(null);
        } else {
            return null;
        }
        if (path == null || !Files.isRegularFile(path)) return null;
        try {
            ParsedFile pdf = MaterialFileParser.readPdfPages(path);
            return pdf.text().isBlank() ? null : pdf;
        } catch (IOException | RuntimeException ex) {
            log.warn("无法读取公共教材 PDF，保留可用正文，不推测页码 resourceId={}", resource.getId(), ex);
            return null;
        }
    }

    private void refreshCopy(StudyResource previous, StudyMaterial existing, ParsedFile pdf) {
        String hash = existing.getContentHash();
        if (hash == null || !previous.getId().equals(existing.getSharedVectorResourceId())) return;
        // 允许旧版纯文本快照、历史扫描占位以及再次 OCR 的分页副本。重分块会解除 shared 关联。
        if (existing.getTotalPages() == null && !hash.equals(MaterialTextChunker.contentHash(previous.getContentText()))) {
            String prefix = previous.getTitle() + "\n";
            if (!hash.equals(MaterialTextChunker.contentHash(prefix + previous.getSummary()))
                    && !hash.equals(MaterialTextChunker.contentHash(prefix + "本站托管 PDF 教材（共 "
                            + previous.getPageCount() + " 页），支持直接在线阅读。"))) return;
        }
        materialService.refreshImportedPdf(existing.getUserId(), existing.getId(), previous.getId(), hash, pdf);
    }

    private Long createCopy(Long userId, StudyResource resource, ParsedFile pdf) {
        Long resourceId = resource.getId();
        String attribution = attribution(resource);
        MaterialCreateRequest request = new MaterialCreateRequest();
        request.setTitle(resource.getTitle());
        request.setMaterialType(resolveImportedMaterialType(resource));
        request.setTags(truncate(resource.getKnowledgePoints(), 255));
        request.setDifficultyLevel(resource.getDifficultyLevel());
        request.setDescription(truncate("来源：" + resource.getSourceName() + "；作者：" + resource.getAuthor()
                + "；授权：" + resource.getLicenseCode()
                + (resource.getSourceUrl() == null ? "" : "；原文：" + resource.getSourceUrl()), 500));
        // Keep attribution out of teaching chunks: RAG, summaries and quizzes should only use the lesson body.
        request.setContentText(resource.getContentText());
        request.setParsedPdf(pdf);
        request.setSharedVectorResourceId(resourceId);
        Long materialId = materialService.createTextMaterial(userId, request);
        if (userResourceMapper.saveAttribution(userId, materialId, attribution) != 1) {
            throw new BusinessException(409, "资源来源保存失败，请重试");
        }
        if (userResourceMapper.setMaterialId(userId, resourceId, materialId) != 1) {
            throw new BusinessException(409, "导入记录保存失败，请重试");
        }
        return materialId;
    }

    @Override
    public List<ResourceVO> recommendations(Long userId, String knowledgePoint, int limit) {
        String explicitPoint = optionalText(knowledgePoint, 100, "知识点");
        if (limit < 1 || limit > 12) throw new BusinessException("推荐数量应为1至12");
        boolean personalized = explicitPoint == null && userId != null && userId > 0;
        List<String> terms;
        if (explicitPoint != null) {
            terms = List.of(explicitPoint);
        } else if (personalized) {
            KnowledgeMasteryOverviewVO overview = masteryService.overview(userId, new KnowledgeMasteryQuery());
            List<KnowledgeMasteryItemVO> points = overview == null || overview.getWeakestPoints() == null
                    ? List.of() : overview.getWeakestPoints();
            terms = points.stream().filter(Objects::nonNull)
                    .filter(point -> Boolean.TRUE.equals(point.getAssessmentEligible()))
                    .filter(point -> point.getMasteryPercent() != null && point.getMasteryPercent() < 70)
                    .map(KnowledgeMasteryItemVO::getKnowledgePoint).filter(Objects::nonNull).map(String::strip)
                    .filter(point -> !point.isEmpty() && point.length() <= 100).distinct().limit(5).toList();
        } else {
            terms = List.of();
        }
        List<StudyResource> resources = resourceMapper.findRecommendations(terms, limit);
        if (resources.isEmpty() && !terms.isEmpty() && personalized) {
            resources = resourceMapper.findRecommendations(List.of(), limit);
            terms = List.of();
        }
        Map<Long, StudyResourceUser> links = visibleLinks(userId, resources);
        Map<Long, Long> counts = bookmarkCounts(resources);
        List<String> matchingTerms = terms;
        return resources.stream().map(resource -> {
            String matched = matchingTerms.stream().filter(term -> matches(resource, term)).findFirst().orElse(null);
            String reason = matched == null ? "精选资源" : (personalized ? "薄弱知识点：" : "知识点：") + matched;
            return toVO(resource, links.get(resource.getId()), counts.getOrDefault(resource.getId(), 0L), false, reason);
        }).toList();
    }

    @Override
    public PageVO<ResourceVO> adminPage(Long userId, ResourceAdminPageQuery query) {
        requireAdmin(userId);
        validatePage(query);
        if (query.getStatus() != null) requireStatus(query.getStatus());
        return queryPage(userId, query, query.getStatus(), null, false, true);
    }

    @Override
    public ResourceVO adminDetail(Long userId, Long resourceId) {
        requireAdmin(userId);
        requireId(resourceId);
        StudyResource resource = resourceMapper.findById(resourceId);
        if (resource == null) throw new BusinessException(404, "资源不存在");
        List<StudyResource> single = List.of(resource);
        Map<Long, Long> counts = bookmarkCounts(single);
        ResourceVO detail = toVO(resource, visibleLinks(userId, single).get(resourceId),
                counts.getOrDefault(resourceId, 0L), true, null);
        // Reviewers must also see an invalid external body so it can be removed before publication.
        detail.setContentText(resource.getContentText());
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long userId, Long resourceId, ResourceStatusRequest request) {
        requireAdmin(userId);
        requireId(resourceId);
        if (request == null) throw new BusinessException("缺少审核信息");
        requireStatus(request.getStatus());
        String note = optionalText(request.getReviewNote(), 1000, "审核备注");
        StudyResource resource = resourceMapper.lockById(resourceId);
        if (resource == null) throw new BusinessException(404, "资源不存在");
        if (PUBLISHED.equals(request.getStatus())) validatePublication(resource);
        if (resourceMapper.updateStatus(resourceId, request.getStatus(), note, userId) != 1) {
            throw new BusinessException(409, "资源状态更新失败，请重试");
        }
    }

    @Override
    public boolean verifyHostedFileAccess(Long userId, String slug) {
        if (slug == null || !slug.matches("^[a-z0-9-]+$")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String status = resourceMapper.findStatusByHostedSlug(slug);
        if (PUBLISHED.equals(status)) {
            return true;
        }
        if (status != null && userId != null) {
            SysUser user = userMapper.selectById(userId);
            if (user != null && UserRoles.isAdmin(user) && Integer.valueOf(1).equals(user.getStatus())) {
                return false;
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @Override
    public AdminResourceAutofillVO adminAutofill(Long userId, AdminResourceAutofillRequest request) {
        requireAdmin(userId);
        if (metadataExtractor == null) {
            throw new BusinessException(503, "AI 辅助编目服务当前不可用");
        }
        return metadataExtractor.extract(userId, request);
    }

    @Override
    public AdminResourceAutofillVO adminAutofillById(
            Long userId, Long resourceId, AdminResourceAutofillRequest overrides) {
        requireAdmin(userId);
        requireId(resourceId);
        if (metadataExtractor == null) {
            throw new BusinessException(503, "AI 辅助编目服务当前不可用");
        }
        StudyResource resource = resourceMapper.findById(resourceId);
        if (resource == null) {
            throw new BusinessException(404, "资源不存在");
        }
        AdminResourceAutofillRequest request = buildAutofillRequestFromResource(resource, overrides);
        return metadataExtractor.extract(userId, request);
    }

    private AdminResourceAutofillRequest buildAutofillRequestFromResource(
            StudyResource resource, AdminResourceAutofillRequest overrides) {
        final int maxSamplePages = 10;
        final int maxSampleChars = 12_000;

        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        String existingTitle = overrides == null ? null : optionalText(overrides.getExistingTitle(), 200, "已有书名");
        if (existingTitle == null) {
            existingTitle = truncate(resource.getTitle(), 200);
        }
        req.setExistingTitle(existingTitle);
        req.setPageCount(resource.getPageCount());

        String documentUrl = resource.getDocumentUrl() == null ? "" : resource.getDocumentUrl().trim();
        String lowerDocUrl = documentUrl.toLowerCase(Locale.ROOT);
        String hostedSlug = extractHostedSlug(documentUrl);

        String sampleText = null;
        if (lowerDocUrl.endsWith("/book.pdf")) {
            req.setFileType("PDF");
            req.setFileName(buildAutofillFileName(resource.getTitle(), ".pdf"));
            if (hostedSlug != null) {
                Path rootDir = resolveResourcesRootDir();
                Path pdfPath = rootDir.resolve(hostedSlug).resolve("book.pdf").normalize();
                if (pdfPath.startsWith(rootDir) && Files.isRegularFile(pdfPath)) {
                    try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
                        int pages = document.getNumberOfPages();
                        if (pages >= 1 && pages <= 20_000) {
                            req.setPageCount(pages);
                        }
                        var info = document.getDocumentInformation();
                        if (info != null) {
                            req.setPdfTitle(cleanSampleMeta(info.getTitle(), 300));
                            req.setPdfAuthor(cleanSampleMeta(info.getAuthor(), 200));
                            req.setPdfSubject(cleanSampleMeta(info.getSubject(), 300));
                            req.setPdfKeywords(cleanSampleMeta(info.getKeywords(), 400));
                        }
                        PDFTextStripper stripper = new PDFTextStripper();
                        stripper.setStartPage(1);
                        stripper.setEndPage(Math.min(Math.max(1, pages), maxSamplePages));
                        String extracted = MaterialTextChunker.normalize(stripper.getText(document));
                        if (extracted != null && !extracted.isBlank()) {
                            sampleText = truncate(extracted, maxSampleChars);
                        }
                    } catch (Exception ex) {
                        log.warn("读取已上传 PDF 样本用于 AI 补全失败 resourceId={}: {}", resource.getId(), ex.getMessage());
                    }
                }
            }
        } else if (lowerDocUrl.endsWith("/full.txt")) {
            req.setFileType("TXT");
            req.setFileName(buildAutofillFileName(resource.getTitle(), ".txt"));
            if (hostedSlug != null) {
                Path rootDir = resolveResourcesRootDir();
                Path txtPath = rootDir.resolve(hostedSlug).resolve("full.txt").normalize();
                if (txtPath.startsWith(rootDir) && Files.isRegularFile(txtPath)) {
                    try (var reader = Files.newBufferedReader(txtPath, StandardCharsets.UTF_8)) {
                        char[] buf = new char[maxSampleChars * 2];
                        int read = reader.read(buf);
                        if (read > 0) {
                            String normalized = MaterialTextChunker.normalize(new String(buf, 0, read));
                            if (normalized != null && !normalized.isBlank()) {
                                sampleText = truncate(normalized, maxSampleChars);
                            }
                        }
                    } catch (Exception ex) {
                        log.warn("读取已上传文本样本用于 AI 补全失败 resourceId={}: {}", resource.getId(), ex.getMessage());
                    }
                }
            }
        } else if (resource.getTitle() != null && !resource.getTitle().isBlank()) {
            req.setFileName(truncate(resource.getTitle().strip(), 260));
        }

        if (sampleText == null || sampleText.trim().length() < MIN_PDF_TEXT_LAYER_CHARS) {
            String fallbackBody = resource.getContentText();
            if (fallbackBody != null && !fallbackBody.isBlank() && !isScannedPlaceholderText(resource, fallbackBody)) {
                String normalized = MaterialTextChunker.normalize(fallbackBody);
                if (normalized != null && !normalized.isBlank()) {
                    sampleText = truncate(normalized, maxSampleChars);
                }
            }
        }
        req.setSampleText(sampleText);
        return req;
    }

    private static String buildAutofillFileName(String title, String ext) {
        String base = title == null || title.isBlank() ? "resource" : title.strip();
        int maxBase = 260 - ext.length();
        return truncate(base, maxBase) + ext;
    }

    private static String cleanSampleMeta(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.replaceAll("\\s+", " ").strip();
        return cleaned.isEmpty() ? null : truncate(cleaned, maxLen);
    }

    private static boolean isScannedPlaceholderText(StudyResource resource, String contentText) {
        String stripped = contentText.strip();
        if (stripped.contains("本站托管 PDF 教材（共 ") && stripped.contains("支持直接在线阅读")) {
            return true;
        }
        String ocrStatus = resource.getOcrStatus();
        if (ocrStatus != null && !OCR_NOT_NEEDED.equals(ocrStatus) && !OCR_COMPLETED.equals(ocrStatus)) {
            String summary = resource.getSummary() == null ? "" : resource.getSummary().strip();
            String title = resource.getTitle() == null ? "" : resource.getTitle().strip();
            return stripped.equals(title) || (!summary.isEmpty() && stripped.equals(title + "\n" + summary));
        }
        return false;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ResourceVO adminUpload(Long userId, AdminResourceUploadRequest request, MultipartFile file, MultipartFile coverFile) {
        requireAdmin(userId);
        if (request == null) throw new BusinessException("请填写书籍信息");
        if (file == null || file.isEmpty()) throw new BusinessException("请选择需要上传的书籍文件（支持 PDF / TXT / MD）");
        if (file.getSize() > MAX_UPLOAD_BOOK_BYTES) {
            throw new BusinessException("书籍文件大小不能超过 100MB");
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
        String lowerName = originalName.toLowerCase(Locale.ROOT);
        String fileType;
        if (lowerName.endsWith(".pdf")) {
            fileType = "PDF";
        } else if (lowerName.endsWith(".md")) {
            fileType = "MD";
        } else if (lowerName.endsWith(".txt")) {
            fileType = "TXT";
        } else {
            throw new BusinessException("仅支持上传 PDF、TXT 或 Markdown(.md) 格式书籍");
        }

        String title = optionalText(request.getTitle(), 200, "书名");
        if (title == null) {
            title = inferTitleFromFilename(originalName);
        }
        if (title == null || title.isBlank()) {
            throw new BusinessException("请填写书名");
        }
        String subject = optionalText(request.getSubject(), 100, "学科");
        if (subject == null) {
            throw new BusinessException("请选择或填写所属学科");
        }
        String resourceKind = optionalText(request.getResourceKind(), 32, "资源类别");
        if (resourceKind == null) {
            resourceKind = "TEXTBOOK";
        }
        requireResourceKind(resourceKind);

        String author = optionalText(request.getAuthor(), 200, "作者");
        if (author == null) author = "管理员上传";
        String publisher = optionalText(request.getPublisher(), 200, "出版社");
        String sourceName = optionalText(request.getSourceName(), 200, "来源");
        if (sourceName == null) sourceName = publisher != null ? publisher : "学习资料库 · 管理员上传";
        String educationLevel = optionalText(request.getEducationLevel(), 40, "教育层次");
        String languageCode = optionalText(request.getLanguageCode(), 35, "资料语言");
        if (languageCode == null) languageCode = "zh-CN";
        String coverageNote = optionalText(request.getCoverageNote(), 1000, "课程覆盖范围");
        if (coverageNote == null) coverageNote = subject + "完整学习资料";
        String knowledgePoints = optionalText(request.getKnowledgePoints(), 500, "知识点");
        if (knowledgePoints == null) knowledgePoints = subject;
        String isbn = normalizeOptionalIsbn(request.getIsbn());
        int difficulty = request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel();
        if (difficulty < 1 || difficulty > 5) throw new BusinessException("难度等级应为 1 至 5");
        int estimatedMinutes = request.getEstimatedMinutes() == null ? 60 : request.getEstimatedMinutes();
        if (estimatedMinutes < 1 || estimatedMinutes > 10080) {
            throw new BusinessException("预计学习时长应为 1 至 10080 分钟");
        }
        boolean publishNow = !Boolean.FALSE.equals(request.getPublishNow());

        String slug = "book-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        Path resourceDir = resolveResourcesRootDir().resolve(slug);
        try {
            Files.createDirectories(resourceDir);
            String documentUrl;
            String coverUrl = null;
            Integer pageCount = null;
            int fullCharCount;
            String storedContentText;
            Path uploadedPdfPath = null;
            String ocrStatus = OCR_NOT_NEEDED;
            String ocrMessage = null;
            boolean scheduleAutoOcr = false;

            if ("PDF".equals(fileType)) {
                Path pdfPath = resourceDir.resolve("book.pdf");
                uploadedPdfPath = pdfPath;
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, pdfPath, StandardCopyOption.REPLACE_EXISTING);
                }
                if (!hasPdfHeader(pdfPath)) {
                    throw new BusinessException("上传文件不是有效的 PDF 文档，请确认文件未损坏");
                }
                PdfInspection inspection = inspectUploadedPdf(pdfPath, resourceDir, coverFile == null || coverFile.isEmpty());
                pageCount = inspection.pageCount();
                if (inspection.generatedCoverName() != null) {
                    coverUrl = "/api/resources/files/" + slug + "/" + inspection.generatedCoverName();
                }
                if (localPdfOcrService != null) {
                    localPdfOcrService.linearizePdfInPlace(pdfPath);
                }
                String extracted = inspection.extractedText();
                if (extracted == null || extracted.trim().length() < MIN_PDF_TEXT_LAYER_CHARS) {
                    String fallback = title + "\n" + (request.getSummary() == null || request.getSummary().isBlank()
                            ? "本站托管 PDF 教材（共 " + pageCount + " 页），支持直接在线阅读。"
                            : request.getSummary().strip());
                    storedContentText = fallback;
                    fullCharCount = fallback.length();
                    if (localPdfOcrService != null && localPdfOcrService.isAvailable()) {
                        ocrStatus = OCR_PENDING;
                        ocrMessage = "检测到扫描版 PDF（无文字层），已加入后台本地 OCR 队列自动生成双层可搜索 PDF";
                        scheduleAutoOcr = true;
                    } else {
                        ocrStatus = OCR_FAILED;
                        ocrMessage = "检测到扫描版 PDF（无文字层），当前主机未安装 OCRmyPDF 本地引擎（Docker 部署环境已内置自动支持）";
                    }
                } else {
                    fullCharCount = extracted.length();
                    storedContentText = truncate(extracted, MAX_STORED_TEXT_CHARS);
                }
                documentUrl = "/api/resources/files/" + slug + "/book.pdf";
            } else {
                Path tempSource = resourceDir.resolve("upload-source." + fileType.toLowerCase(Locale.ROOT));
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, tempSource, StandardCopyOption.REPLACE_EXISTING);
                }
                MaterialFileParser.ParsedFile parsed = MaterialFileParser.parse(tempSource, fileType);
                Files.deleteIfExists(tempSource);
                String normalizedText = parsed.text();
                Path fullTxtPath = resourceDir.resolve("full.txt");
                Files.writeString(fullTxtPath, normalizedText, StandardCharsets.UTF_8);
                fullCharCount = normalizedText.length();
                storedContentText = truncate(normalizedText, MAX_STORED_TEXT_CHARS);
                documentUrl = "/api/resources/files/" + slug + "/full.txt";
            }

            if (coverFile != null && !coverFile.isEmpty()) {
                String savedCoverName = storeUploadedCover(coverFile, resourceDir);
                coverUrl = "/api/resources/files/" + slug + "/" + savedCoverName;
            }

            String summary = optionalText(request.getSummary(), 500, "简介");
            if (summary == null) {
                summary = buildDefaultSummary(title, subject, author, pageCount, storedContentText);
            }

            StudyResource entity = new StudyResource();
            entity.setTitle(title);
            entity.setSummary(summary);
            entity.setSubject(subject);
            entity.setKnowledgePoints(knowledgePoints);
            entity.setDifficultyLevel(difficulty);
            entity.setEstimatedMinutes(estimatedMinutes);
            entity.setResourceType("INTERNAL");
            entity.setResourceKind(resourceKind);
            entity.setAccessMode(OPEN_RESOURCE);
            entity.setIsbn(isbn);
            entity.setPublisher(publisher);
            entity.setEducationLevel(educationLevel);
            entity.setPublicationYear(request.getPublicationYear());
            entity.setLanguageCode(languageCode);
            entity.setCoverageNote(coverageNote);
            entity.setCoverUrl(coverUrl);
            entity.setDocumentUrl(documentUrl);
            entity.setPageCount(pageCount);
            entity.setFullCharCount(fullCharCount);
            entity.setOcrStatus(ocrStatus);
            entity.setOcrMessage(ocrMessage);
            entity.setOcrUpdatedAt(OCR_NOT_NEEDED.equals(ocrStatus) ? null : LocalDateTime.now());
            entity.setViewCount(0L);
            entity.setSourceName(sourceName);
            entity.setAuthor(author);
            entity.setLicenseCode("INTERNAL");
            entity.setLicenseNote("本站管理员上传的学习资料，仅供站内学习与检索使用。");
            entity.setContentText(storedContentText);
            entity.setStatus(publishNow ? PUBLISHED : "DRAFT");
            entity.setReviewNote(publishNow ? "管理员上传并直接上架" : "管理员上传至草稿箱");
            entity.setReviewedBy(userId);
            entity.setReviewedAt(LocalDateTime.now());

            validatePublication(entity);
            if (resourceMapper.insertResource(entity) != 1 || entity.getId() == null) {
                throw new BusinessException(500, "书籍保存失败，请重试");
            }
            if (scheduleAutoOcr && uploadedPdfPath != null) {
                Long ocrTaskId = createTrackedOcrTaskQuietly(userId, entity.getId(), entity.getTitle(), pageCount, ocrMessage);
                dispatchResourceOcrAfterCommit(entity.getId(), uploadedPdfPath, pageCount, ocrTaskId);
            }
            return toVO(entity, null, 0L, false, null);
        } catch (BusinessException ex) {
            cleanupDirectoryQuietly(resourceDir);
            throw ex;
        } catch (Exception ex) {
            cleanupDirectoryQuietly(resourceDir);
            log.error("管理员上传学习资料失败", ex);
            throw new BusinessException(500, "书籍上传处理失败，请确认文件未损坏后重试");
        }
    }

    @Override
    public ResourceVO triggerAdminOcr(Long userId, Long resourceId) {
        requireAdmin(userId);
        requireId(resourceId);
        StudyResource resource = resourceMapper.findById(resourceId);
        if (resource == null) {
            throw new BusinessException(404, "资源不存在");
        }
        String documentUrl = resource.getDocumentUrl();
        Matcher matcher = documentUrl == null ? null : HOSTED_BOOK_PDF_URL.matcher(documentUrl.trim());
        if (matcher == null || !matcher.matches()) {
            throw new BusinessException("仅支持对本站托管的 PDF 书籍执行本地 OCR 识别");
        }
        String slug = matcher.group(1);
        Path rootDir = resolveResourcesRootDir();
        Path pdfPath = rootDir.resolve(slug).resolve("book.pdf").normalize();
        if (!pdfPath.startsWith(rootDir) || !Files.isRegularFile(pdfPath)) {
            throw new BusinessException(404, "托管 PDF 原文件不存在，无法执行 OCR");
        }
        if (localPdfOcrService == null || !localPdfOcrService.isAvailable()) {
            throw new BusinessException(503, "当前运行环境未安装 OCRmyPDF 本地引擎（Docker 部署镜像已内置自动支持）");
        }
        if (OCR_PENDING.equals(resource.getOcrStatus()) || OCR_PROCESSING.equals(resource.getOcrStatus())) {
            return adminDetail(userId, resourceId);
        }

        String queuedMsg = "已手动提交后台本地 OCR 队列，完成后将自动生成双层可搜索 PDF 并更新全文";
        if (resourceMapper.updateOcrStatus(resourceId, resource.getOcrStatus(), OCR_PENDING, queuedMsg) != 1) {
            return adminDetail(userId, resourceId);
        }
        Long ocrTaskId = createTrackedOcrTaskQuietly(userId, resourceId, resource.getTitle(), resource.getPageCount(), queuedMsg);
        boolean submitted = localPdfOcrService.submitAsync(() ->
                runResourceOcrTask(resourceId, pdfPath, resource.getPageCount(), ocrTaskId));
        if (!submitted) {
            String fullMsg = "后台 OCR 队列已满，请稍后再试";
            resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_FAILED, fullMsg);
            updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, fullMsg);
            throw new BusinessException(503, fullMsg);
        }
        return adminDetail(userId, resourceId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ResourceVO updateAdminResource(Long userId, Long resourceId, AdminResourceUpdateRequest request) {
        requireAdmin(userId);
        requireId(resourceId);
        if (request == null) {
            throw new BusinessException("请填写需要更新的资料信息");
        }
        StudyResource existing = resourceMapper.lockById(resourceId);
        if (existing == null) {
            throw new BusinessException(404, "资源不存在");
        }

        String title = optionalText(request.getTitle(), 200, "书名");
        if (title == null) {
            throw new BusinessException("请填写书名");
        }
        String subject = optionalText(request.getSubject(), 100, "学科");
        if (subject == null) {
            throw new BusinessException("请选择或填写所属学科");
        }
        String resourceKind = optionalText(request.getResourceKind(), 32, "资源类别");
        if (resourceKind == null) {
            resourceKind = existing.getResourceKind() == null ? "TEXTBOOK" : existing.getResourceKind();
        }
        requireResourceKind(resourceKind);

        String author = optionalText(request.getAuthor(), 200, "作者");
        if (author == null) {
            author = "管理员上传";
        }
        String publisher = optionalText(request.getPublisher(), 200, "出版社");
        String sourceName = optionalText(request.getSourceName(), 200, "来源");
        if (sourceName == null) {
            sourceName = publisher != null ? publisher : existing.getSourceName();
        }
        if (sourceName == null) {
            sourceName = "学习资料库 · 管理员上传";
        }
        String educationLevel = optionalText(request.getEducationLevel(), 40, "教育层次");
        String languageCode = optionalText(request.getLanguageCode(), 35, "资料语言");
        if (languageCode == null) {
            languageCode = existing.getLanguageCode() == null ? "zh-CN" : existing.getLanguageCode();
        }
        String coverageNote = optionalText(request.getCoverageNote(), 1000, "课程覆盖范围");
        if (coverageNote == null) {
            coverageNote = existing.getCoverageNote() != null ? existing.getCoverageNote() : subject + "完整学习资料";
        }
        String knowledgePoints = optionalText(request.getKnowledgePoints(), 500, "知识点");
        if (knowledgePoints == null) {
            knowledgePoints = subject;
        }
        String summary = optionalText(request.getSummary(), 500, "简介");
        if (summary == null) {
            summary = existing.getSummary() != null ? existing.getSummary()
                    : buildDefaultSummary(title, subject, author, existing.getPageCount(), existing.getContentText());
        }
        String isbn = normalizeOptionalIsbn(request.getIsbn());
        int difficulty = request.getDifficultyLevel() == null
                ? (existing.getDifficultyLevel() == null ? 3 : existing.getDifficultyLevel())
                : request.getDifficultyLevel();
        if (difficulty < 1 || difficulty > 5) {
            throw new BusinessException("难度等级应为 1 至 5");
        }
        int estimatedMinutes = request.getEstimatedMinutes() == null
                ? (existing.getEstimatedMinutes() == null ? 60 : existing.getEstimatedMinutes())
                : request.getEstimatedMinutes();
        if (estimatedMinutes < 1 || estimatedMinutes > 10080) {
            throw new BusinessException("预计学习时长应为 1 至 10080 分钟");
        }

        existing.setTitle(title);
        existing.setSubject(subject);
        existing.setResourceKind(resourceKind);
        existing.setAuthor(author);
        existing.setPublisher(publisher);
        existing.setPublicationYear(request.getPublicationYear());
        existing.setIsbn(isbn);
        existing.setKnowledgePoints(knowledgePoints);
        existing.setSummary(summary);
        existing.setDifficultyLevel(difficulty);
        existing.setEducationLevel(educationLevel);
        existing.setLanguageCode(languageCode);
        existing.setCoverageNote(coverageNote);
        existing.setSourceName(sourceName);
        existing.setEstimatedMinutes(estimatedMinutes);

        if (PUBLISHED.equals(existing.getStatus())) {
            validatePublication(existing);
        }
        if (resourceMapper.updateMetadata(existing) != 1) {
            throw new BusinessException(409, "资料信息更新失败，请刷新后重试");
        }
        List<StudyResource> single = List.of(existing);
        Map<Long, Long> counts = bookmarkCounts(single);
        return toVO(existing, visibleLinks(userId, single).get(resourceId), counts.getOrDefault(resourceId, 0L), false, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAdminResource(Long userId, Long resourceId) {
        requireAdmin(userId);
        requireId(resourceId);
        StudyResource resource = resourceMapper.lockById(resourceId);
        if (resource == null) {
            throw new BusinessException(404, "资源不存在");
        }
        String hostedSlug = extractHostedSlug(resource.getDocumentUrl());
        if (hostedSlug == null) {
            hostedSlug = extractHostedSlug(resource.getCoverUrl());
        }

        userResourceMapper.deleteByResourceId(resourceId);
        userResourceMapper.clearSharedVectorPointerByResourceId(resourceId);
        if (sharedVectorIndexMapper != null) {
            sharedVectorIndexMapper.deleteById(resourceId);
        }
        if (questionTemplateMapper != null) {
            questionTemplateMapper.deleteByResourceId(resourceId);
        }
        if (resourceMapper.deleteById(resourceId) != 1) {
            throw new BusinessException(409, "资源已被其他操作修改或删除，请刷新后重试");
        }

        if (hostedSlug != null) {
            Path rootDir = resolveResourcesRootDir();
            Path targetDir = rootDir.resolve(hostedSlug).normalize();
            if (targetDir.startsWith(rootDir) && !targetDir.equals(rootDir)) {
                Runnable cleanup = () -> cleanupDirectoryQuietly(targetDir);
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            cleanup.run();
                        }
                    });
                } else {
                    cleanup.run();
                }
            }
        }
        log.info("管理员删除公共资源成功 resourceId={} title={} operator={}", resourceId, resource.getTitle(), userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int clearQuestionTemplateCache(Long userId, Long resourceId) {
        requireAdmin(userId);
        requireId(resourceId);
        StudyResource resource = resourceMapper.findById(resourceId);
        if (resource == null) {
            throw new BusinessException(404, "资源不存在");
        }
        if (questionTemplateMapper == null) {
            return 0;
        }
        int cleared = questionTemplateMapper.deleteByResourceId(resourceId);
        log.info("管理员清除公共习题集共享缓存 resourceId={} cleared={} operator={}", resourceId, cleared, userId);
        return cleared;
    }

    private static String extractHostedSlug(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        Matcher matcher = HOSTED_RESOURCE_FILE_URL.matcher(url.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }

    @Override
    public int recoverInterruptedOcrTasks() {
        return resourceMapper.recoverInterruptedOcrTasks("服务重启导致后台 OCR 任务中断，请在资料详情页重新点击「执行 OCR」");
    }

    private void dispatchResourceOcrAfterCommit(Long resourceId, Path pdfPath, Integer pageCount, Long ocrTaskId) {
        Runnable trigger = () -> {
            boolean submitted = localPdfOcrService.submitAsync(() ->
                    runResourceOcrTask(resourceId, pdfPath, pageCount, ocrTaskId));
            if (!submitted) {
                String msg = "后台 OCR 任务队列已满，请稍后在资料详情中重试";
                resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_FAILED, msg);
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, msg);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    trigger.run();
                }
            });
        } else {
            trigger.run();
        }
    }

    void runResourceOcrTask(Long resourceId, Path pdfPath, Integer pageCount, Long ocrTaskId) {
        try {
            String runningMsg = pageCount != null && pageCount > 0
                    ? "后台本地 OCR 正在逐页识别文字层（共 " + pageCount + " 页），完成后自动解锁全文检索与 AI 功能…"
                    : "后台本地 OCR 正在逐页识别文字层，完成后自动解锁全文检索与 AI 功能…";
            if (resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_PROCESSING, runningMsg) != 1) {
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, "教材已删除或本次 OCR 排队任务已失效");
                return;
            }
            updateTrackedOcrTaskQuietly(ocrTaskId, "RUNNING", 1, runningMsg, null);

            LocalPdfOcrService.OcrExecutionResult result = localPdfOcrService.ocrPdfInPlace(
                    pdfPath,
                    pageCount,
                    (completed, total) -> {
                        int percent = total > 0 ? Math.min(99, (int) Math.round(completed * 100.0 / total)) : 0;
                        String progressMsg = String.format(
                                "后台本地 OCR 识别中：已完成 %d / %d 页（%d%%），完成后将自动解锁全文检索与 AI 功能…",
                                completed, total, percent);
                        resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_PROCESSING, progressMsg);
                        updateTrackedOcrTaskQuietly(ocrTaskId, "RUNNING", percent, progressMsg, null);
                    }
            );
            if (!result.success() || result.parsedFile() == null || result.parsedFile().text().isBlank()) {
                String failMsg = truncate(result.message(), 500);
                resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_FAILED, failMsg);
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, failMsg);
                return;
            }
            String doneMsg = truncate(result.message(), 500);
            ParsedFile pdf = result.parsedFile();
            String storedText = truncate(pdf.text(), MAX_STORED_TEXT_CHARS);
            StudyResource previous = inOcrTransaction(() -> {
                StudyResource current = resourceMapper.lockById(resourceId);
                if (current == null || !OCR_PROCESSING.equals(current.getOcrStatus())) return null;
                String refreshedSummary = null;
                if (current.getSummary() == null || current.getSummary().contains("本站托管 PDF 教材")) {
                    refreshedSummary = buildDefaultSummary(current.getTitle(), current.getSubject(), current.getAuthor(),
                            pdf.totalPages(), storedText);
                }
                if (resourceMapper.applyOcrResult(resourceId, storedText, pdf.text().length(), refreshedSummary,
                        OCR_COMPLETED, doneMsg) != 1) return null;
                if (sharedVectorIndexMapper != null) sharedVectorIndexMapper.deleteById(resourceId);
                if (questionTemplateMapper != null) questionTemplateMapper.deleteByResourceId(resourceId);
                return current;
            });
            if (previous == null) {
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, "教材已删除或本次 OCR 已失效，未写入结果");
                return;
            }
            boolean synced = syncOcrCopies(previous, pdf, storedText);
            updateTrackedOcrTaskQuietly(ocrTaskId, "SUCCESS", 100,
                    synced ? doneMsg : "OCR 已完成，部分个人资料未同步，可重新导入", null);
        } catch (Exception ex) {
            log.error("公共教材后台 OCR 失败 resourceId={}: {}", resourceId, ex.getMessage(), ex);
            String errMsg = truncate("后台 OCR 执行失败：" + ex.getMessage(), 500);
            try {
                resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_FAILED, errMsg);
            } catch (Exception ignored) {
                // 避免状态写回异常掩盖原始日志
            }
            updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, errMsg);
        }
    }

    private Long createTrackedOcrTaskQuietly(Long userId, Long resourceId, String title, Integer pageCount, String message) {
        if (aiTaskService == null) return null;
        try {
            return aiTaskService.createTrackedOcrTask(userId, "RESOURCE", resourceId, title, pageCount, message);
        } catch (Exception ex) {
            log.debug("创建 OCR 任务中心记录失败 resourceId={}: {}", resourceId, ex.getMessage());
            return null;
        }
    }

    private void updateTrackedOcrTaskQuietly(Long taskId, String status, Integer progressRate, String resultMsg, String errMsg) {
        if (aiTaskService == null || taskId == null) return;
        try {
            aiTaskService.updateTrackedOcrTask(taskId, status, progressRate, resultMsg, errMsg);
        } catch (Exception ex) {
            log.debug("更新 OCR 任务中心记录失败 taskId={}: {}", taskId, ex.getMessage());
        }
    }

    private <T> T inOcrTransaction(Supplier<T> work) {
        return transactionManager == null ? work.get() : new TransactionTemplate(transactionManager).execute(s -> work.get());
    }

    // 后台线程中每份副本独立提交。重查绑定、收藏与版本，避免恢复已删除资料或覆盖新一轮 OCR。
    private boolean syncOcrCopies(StudyResource previous, ParsedFile pdf, String storedText) {
        Long id = previous.getId();
        boolean allSynced = true;
        List<StudyResourceUser> recipients;
        try {
            recipients = userResourceMapper.findOcrRecipients(id);
        } catch (RuntimeException ex) {
            log.warn("读取 OCR 待同步列表失败 resourceId={}", id, ex);
            return false;
        }
        for (StudyResourceUser recipient : recipients) {
            Long userId = recipient.getUserId();
            try {
                inOcrTransaction(() -> {
                    StudyResource resource = resourceMapper.lockById(id);
                    if (resource == null || !PUBLISHED.equals(resource.getStatus())
                            || !OCR_COMPLETED.equals(resource.getOcrStatus()) || !isImportable(resource)
                            || !storedText.equals(resource.getContentText())) return null;
                    StudyResourceUser link = userResourceMapper.lockLink(userId, id);
                    if (link == null || !Objects.equals(link.getMaterialId(), recipient.getMaterialId())) return null;
                    if (link.getMaterialId() == null) {
                        if (Boolean.TRUE.equals(link.getBookmarked())) createCopy(userId, resource, pdf);
                    } else {
                        StudyMaterial existing = materialService.getById(link.getMaterialId());
                        if (existing != null && userId.equals(existing.getUserId())
                                && Integer.valueOf(0).equals(existing.getDeleted())) refreshCopy(previous, existing, pdf);
                    }
                    return null;
                });
            } catch (RuntimeException ex) {
                allSynced = false;
                log.warn("OCR 副本同步失败，可重新导入 resourceId={} userId={}", id, userId, ex);
            }
        }
        return allSynced;
    }

    private Path resolveResourcesRootDir() {
        try {
            Path base = Path.of(fileStorageProperties.getUploadDir()).toAbsolutePath().normalize();
            Path dir = base.resolve("resources").normalize();
            if (!dir.startsWith(base)) {
                throw new BusinessException(500, "文件存储目录配置异常");
            }
            Files.createDirectories(dir);
            return dir;
        } catch (IOException ex) {
            throw new BusinessException(500, "无法初始化资料文件目录");
        }
    }

    private static boolean hasPdfHeader(Path path) throws IOException {
        byte[] head = new byte[5];
        try (InputStream in = Files.newInputStream(path)) {
            int read = in.read(head);
            return read == 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F' && head[4] == '-';
        }
    }

    private record PdfInspection(int pageCount, String extractedText, String generatedCoverName) {
    }

    private static PdfInspection inspectUploadedPdf(Path pdfPath, Path resourceDir, boolean generateCover) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            int pageCount = document.getNumberOfPages();
            if (pageCount < 1) {
                throw new BusinessException("PDF 文档没有任何页面");
            }
            String generatedCoverName = null;
            if (generateCover) {
                try {
                    var box = document.getPage(0).getCropBox();
                    float edge = Math.max(box.getWidth(), box.getHeight());
                    if (Float.isFinite(edge) && edge > 0) {
                        PDFRenderer renderer = new PDFRenderer(document);
                        renderer.setSubsamplingAllowed(true);
                        var image = renderer.renderImage(0, 640f / edge);
                        try {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            ImageIO.write(image, "jpeg", out);
                            Files.write(resourceDir.resolve("cover.jpg"), out.toByteArray());
                            generatedCoverName = "cover.jpg";
                        } finally {
                            image.flush();
                        }
                    }
                } catch (Exception coverEx) {
                    log.warn("自动生成 PDF 首页封面失败，将回退至学科默认封面: {}", coverEx.getMessage());
                }
            }
            String extractedText = null;
            try {
                PDFTextStripper stripper = new PDFTextStripper();
                // 搜索摘要仅读前 200 页，导入时按原始 PDF 逐页读取全文。
                stripper.setStartPage(1);
                stripper.setEndPage(Math.min(pageCount, 200));
                String raw = MaterialTextChunker.normalize(stripper.getText(document));
                if (raw != null && !raw.isBlank()) {
                    extractedText = raw;
                }
            } catch (Exception textEx) {
                log.warn("提取上传 PDF 文本层失败，将仅保留 PDF 原件阅读: {}", textEx.getMessage());
            }
            return new PdfInspection(pageCount, extractedText, generatedCoverName);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException("PDF 文件无法解析，请确认文件未加密且未损坏");
        }
    }

    private static String storeUploadedCover(MultipartFile coverFile, Path resourceDir) throws IOException {
        if (coverFile.getSize() > MAX_UPLOAD_COVER_BYTES) {
            throw new BusinessException("封面图片不能超过 5MB");
        }
        byte[] bytes = coverFile.getBytes();
        String ext = detectImageExtension(bytes);
        if (ext == null) {
            throw new BusinessException("封面图片仅支持 JPG、PNG 或 WebP 格式");
        }
        String fileName = "cover." + ext;
        Files.write(resourceDir.resolve(fileName), bytes);
        return fileName;
    }

    private static String detectImageExtension(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "png";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private static String inferTitleFromFilename(String filename) {
        if (filename == null || filename.isBlank()) return null;
        String base = Path.of(filename).getFileName().toString();
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        stem = stem.replace('_', ' ').strip();
        return truncate(stem, 200);
    }

    private static String normalizeOptionalIsbn(String isbn) {
        if (isbn == null || isbn.isBlank()) return null;
        String compact = isbn.replaceAll("[\\s-]", "");
        return compact.isEmpty() ? null : compact;
    }

    private static String buildDefaultSummary(String title, String subject, String author, Integer pageCount, String text) {
        StringBuilder sb = new StringBuilder();
        sb.append("《").append(title).append("》");
        if (author != null && !author.isBlank() && !"管理员上传".equals(author)) {
            sb.append("，作者：").append(author);
        }
        sb.append("，归属学科：").append(subject);
        if (pageCount != null && pageCount > 0) {
            sb.append("，共 ").append(pageCount).append(" 页完整 PDF");
        }
        sb.append("。");
        if (text != null && !text.isBlank()) {
            String snippet = text.replaceAll("\\s+", " ").strip();
            if (!snippet.startsWith(title) && snippet.length() > 12) {
                sb.append(" ").append(truncate(snippet, 160));
            }
        }
        return truncate(sb.toString(), 500);
    }

    private static void cleanupDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort cleanup
                }
            });
        } catch (IOException ignored) {
            // best effort cleanup
        }
    }

    private static String resolveImportedMaterialType(StudyResource resource) {
        String documentUrl = resource == null ? null : resource.getDocumentUrl();
        if (documentUrl != null && documentUrl.trim().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            return "PDF";
        }
        return "TEXT";
    }

    private static final Pattern SEARCH_FILLER_SUFFIX = Pattern.compile(
            "(?:相关|有关|方面|考研复习资料|考研复习|考研资料|复习资料|备考资料|学习资料|参考资料|参考书|电子书|课程资源|学习资源|课程包|教材|章节|资料|书籍|书目|真题|习题集|题库|讲义|笔记|课件|教程|精讲|指南|大纲|总结|整理|推荐|考研|复习|备考|期末|期中|的|\\s)+$"
    );
    private static final Pattern SEARCH_FILLER_PREFIX = Pattern.compile(
            "^(?:一份|一本|一些|几本|关于|有关|考研|期末|期中|的|\\s)+"
    );
    private static final Pattern SEARCH_TOKEN_SPLIT = Pattern.compile("[\\s/、,，;；+＋·与和及的]+");

    private PageVO<ResourceVO> queryPage(Long userId, ResourcePageQuery query, String status,
            String subject, boolean bookmarkedOnly, boolean admin) {
        long size = query.getSize();
        String effectiveKeyword = query.getKeyword();
        long total = resourceMapper.countPage(userId, status, effectiveKeyword, subject, bookmarkedOnly,
                query.getResourceKind(), query.getAccessMode());
        // 当用户搜索含「考研复习资料」等修饰词的长短语未命中时，自动尝试剥离修饰词后的核心主题词
        if (!admin && total == 0 && effectiveKeyword != null) {
            for (String candidate : extractFallbackSearchKeywords(effectiveKeyword)) {
                long candidateTotal = resourceMapper.countPage(userId, status, candidate, subject, bookmarkedOnly,
                        query.getResourceKind(), query.getAccessMode());
                if (candidateTotal > 0) {
                    effectiveKeyword = candidate;
                    total = candidateTotal;
                    break;
                }
            }
        }
        String sortBy = query.getSortBy();
        boolean useCustomSort = !admin && sortBy != null && !sortBy.isBlank() && !"DEFAULT".equalsIgnoreCase(sortBy);
        List<StudyResource> resources = useCustomSort
                ? resourceMapper.findPageSorted(userId, status, effectiveKeyword, subject,
                        bookmarkedOnly, (query.getCurrent() - 1) * size, size, false, query.getResourceKind(),
                        query.getAccessMode(), sortBy.toUpperCase(java.util.Locale.ROOT))
                : resourceMapper.findPage(userId, status, effectiveKeyword, subject,
                        bookmarkedOnly, (query.getCurrent() - 1) * size, size, admin, query.getResourceKind(), query.getAccessMode());
        Map<Long, StudyResourceUser> links = visibleLinks(userId, resources);
        Map<Long, Long> counts = bookmarkCounts(resources);
        return PageVO.<ResourceVO>builder().current(query.getCurrent()).size(size).total(total)
                .pages(total / size + (total % size == 0 ? 0 : 1))
                .records(resources.stream().map(resource -> toVO(resource, links.get(resource.getId()),
                        counts.getOrDefault(resource.getId(), 0L), false, null)).toList())
                .build();
    }

    private static List<String> extractFallbackSearchKeywords(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
        String stripped = stripSearchFillers(keyword);
        if (!stripped.isEmpty() && stripped.length() >= 2 && !stripped.equals(keyword)) {
            candidates.add(stripped);
        }
        for (String part : SEARCH_TOKEN_SPLIT.split(keyword)) {
            String cleaned = stripSearchFillers(part);
            if (!cleaned.isEmpty() && cleaned.length() >= 2 && !cleaned.equals(keyword)) {
                candidates.add(cleaned);
            }
        }
        return List.copyOf(candidates);
    }

    private static String stripSearchFillers(String raw) {
        if (raw == null) return "";
        String current = raw.strip();
        for (int i = 0; i < 4; i++) {
            String next = SEARCH_FILLER_PREFIX.matcher(current).replaceAll("").strip();
            next = SEARCH_FILLER_SUFFIX.matcher(next).replaceAll("").strip();
            if (next.equals(current)) break;
            current = next;
        }
        return current;
    }

    private Map<Long, StudyResourceUser> visibleLinks(Long userId, List<StudyResource> resources) {
        if (userId == null || userId < 1 || resources.isEmpty()) return Map.of();
        return userResourceMapper.findVisibleLinks(userId, resources.stream().map(StudyResource::getId).toList())
                .stream().filter(link -> userId.equals(link.getUserId()))
                .collect(Collectors.toMap(StudyResourceUser::getResourceId, Function.identity()));
    }

    private Map<Long, Long> bookmarkCounts(List<StudyResource> resources) {
        if (resources == null || resources.isEmpty()) return Map.of();
        List<Long> ids = resources.stream().map(StudyResource::getId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        List<ResourceBookmarkCount> rows = userResourceMapper.countBookmarkedByResourceIds(ids);
        if (rows == null || rows.isEmpty()) return Map.of();
        return rows.stream()
                .filter(row -> row != null && row.getResourceId() != null)
                .collect(Collectors.toMap(
                        ResourceBookmarkCount::getResourceId,
                        row -> row.getBookmarkCount() == null ? 0L : Math.max(0L, row.getBookmarkCount()),
                        Long::sum));
    }

    private ResourceVO toVO(StudyResource resource, StudyResourceUser link, long bookmarkCount, boolean detail, String reason) {
        long views = resource.getViewCount() == null ? 0L : Math.max(0L, resource.getViewCount());
        return ResourceVO.builder().id(resource.getId()).title(resource.getTitle()).summary(resource.getSummary())
                .subject(resource.getSubject()).knowledgePoints(splitPoints(resource.getKnowledgePoints()))
                .difficultyLevel(resource.getDifficultyLevel()).estimatedMinutes(resource.getEstimatedMinutes())
                .resourceType(resource.getResourceType()).sourceName(resource.getSourceName()).sourceUrl(resource.getSourceUrl())
                .resourceKind(resource.getResourceKind()).languageCode(resource.getLanguageCode())
                .accessMode(accessMode(resource)).isbn(resource.getIsbn()).publisher(resource.getPublisher())
                .educationLevel(resource.getEducationLevel()).publicationYear(resource.getPublicationYear())
                .coverageNote(resource.getCoverageNote()).downloadUrl(resource.getDownloadUrl()).coverUrl(resource.getCoverUrl())
                .documentUrl(resource.getDocumentUrl()).pageCount(resource.getPageCount())
                .contentLength(resolveContentLength(resource))
                .ocrStatus(resource.getOcrStatus() == null ? OCR_NOT_NEEDED : resource.getOcrStatus())
                .ocrMessage(resource.getOcrMessage())
                .author(resource.getAuthor()).licenseCode(resource.getLicenseCode()).licenseUrl(resource.getLicenseUrl())
                .licenseNote(resource.getLicenseNote()).status(resource.getStatus())
                .contentText(detail && "INTERNAL".equals(resource.getResourceType()) ? resource.getContentText() : null)
                .bookmarked(link != null && Boolean.TRUE.equals(link.getBookmarked()))
                .viewCount(views)
                .bookmarkCount(Math.max(0L, bookmarkCount))
                .materialId(link == null ? null : link.getMaterialId()).recommendationReason(reason).build();
    }

    private static List<String> splitPoints(String points) {
        return points == null ? List.of() : Arrays.stream(points.split(",")).map(String::strip)
                .filter(point -> !point.isEmpty()).distinct().toList();
    }

    private static boolean matches(StudyResource resource, String term) {
        String search = term.toLowerCase(Locale.ROOT);
        return (resource.getTitle() != null && resource.getTitle().toLowerCase(Locale.ROOT).contains(search))
                || (resource.getKnowledgePoints() != null && resource.getKnowledgePoints().toLowerCase(Locale.ROOT).contains(search));
    }

    private void requireAdmin(Long userId) {
        requireUser(userId);
        SysUser user = userMapper.selectById(userId);
        if (!UserRoles.isAdmin(user) || !Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "仅管理员可以审核资源");
        }
    }

    private static void requireUser(Long userId) {
        if (userId == null || userId < 1) throw new BusinessException(401, "请先登录");
    }

    private static void requireId(Long resourceId) {
        if (resourceId == null || resourceId < 1) throw new BusinessException("资源编号不正确");
    }

    private static StudyResource requirePublished(StudyResource resource) {
        if (resource == null || !PUBLISHED.equals(resource.getStatus())) throw new BusinessException(404, "资源不存在或已下架");
        return resource;
    }

    private static void requireStatus(String status) {
        if (status == null || !STATUSES.contains(status)) throw new BusinessException("资源状态不正确");
    }

    private static void validatePage(ResourcePageQuery query) {
        if (query == null || query.getCurrent() == null || query.getCurrent() < 1 || query.getCurrent() > 1000000
                || query.getSize() == null || query.getSize() < 1 || query.getSize() > 50 || query.getBookmarkedOnly() == null) {
            throw new BusinessException("分页参数不正确");
        }
        query.setKeyword(normalizeIsbnKeyword(optionalText(query.getKeyword(), 100, "关键词")));
        query.setSubject(optionalText(query.getSubject(), 100, "学科"));
        if (query.getResourceKind() != null) requireResourceKind(query.getResourceKind());
        if (query.getAccessMode() != null) requireAccessMode(query.getAccessMode());
    }

    private static String normalizeIsbnKeyword(String keyword) {
        if (keyword == null || !keyword.matches("[0-9\\s-]+")) return keyword;
        String compact = keyword.replaceAll("[\\s-]", "");
        return compact.matches("97[89][0-9]{10}") ? compact : keyword;
    }

    private static void requireResourceKind(String kind) {
        if (kind == null || !RESOURCE_KINDS.contains(kind)) throw new BusinessException("资源类别不正确");
    }

    private static void requireAccessMode(String mode) {
        if (!ACCESS_MODES.contains(mode)) throw new BusinessException("资源访问方式不正确");
    }

    private static String accessMode(StudyResource resource) {
        return resource.getAccessMode() == null ? OPEN_RESOURCE : resource.getAccessMode();
    }

    private static String optionalText(String text, int maxLength, String label) {
        if (text == null) return null;
        if (text.length() > maxLength) throw new BusinessException(label + "长度不能超过" + maxLength + "个字符");
        String stripped = text.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static void requiredText(String text, int maxLength, String label) {
        if (optionalText(text, maxLength, label) == null) throw new BusinessException("发布前请补全" + label);
    }

    private static void validatePublication(StudyResource resource) {
        requireResourceKind(resource.getResourceKind());
        requireAccessMode(accessMode(resource));
        validateCatalogMetadata(resource);
        if (!"KNOWLEDGE_CARD".equals(resource.getResourceKind())) {
            requiredText(resource.getLanguageCode(), 35, "资料语言");
            requiredText(resource.getCoverageNote(), 1000, "课程覆盖范围");
        }
        String language = optionalText(resource.getLanguageCode(), 35, "资料语言");
        if (language != null && !language.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*")) {
            throw new BusinessException("资料语言请使用 zh-CN、en 等语言代码");
        }
        optionalText(resource.getCoverageNote(), 1000, "课程覆盖范围");
        requiredText(resource.getTitle(), 200, "标题");
        requiredText(resource.getSummary(), 500, "简介");
        requiredText(resource.getSubject(), 100, "学科");
        if (CATALOG_ONLY.equals(accessMode(resource))) {
            // Publisher catalogue categories do not establish the book's internal knowledge points.
            optionalText(resource.getKnowledgePoints(), 500, "知识点");
        } else {
            requiredText(resource.getKnowledgePoints(), 500, "知识点");
            if (splitPoints(resource.getKnowledgePoints()).isEmpty()) throw new BusinessException("发布前请补全知识点");
        }
        requiredText(resource.getSourceName(), 200, "来源");
        requiredText(resource.getAuthor(), 200, "作者");
        requiredText(resource.getLicenseNote(), 1000, "使用说明");
        int minimumMinutes = "KNOWLEDGE_CARD".equals(resource.getResourceKind()) ? 1 : 0;
        if (resource.getDifficultyLevel() == null || resource.getDifficultyLevel() < 1 || resource.getDifficultyLevel() > 5
                || resource.getEstimatedMinutes() == null || resource.getEstimatedMinutes() < minimumMinutes
                || resource.getEstimatedMinutes() > 10080) {
            throw new BusinessException("发布前请填写有效的难度和预计学习时长");
        }
        if (isImportable(resource)) {
            // Complete hosted textbooks may exceed a million characters. Keep
            // the existing limit for other resources and validate the PDF path below.
            requiredText(resource.getContentText(), resource.getDocumentUrl() == null ? 1000000 : 5000000, "资料正文");
            if (!"INTERNAL".equals(resource.getLicenseCode())) {
                requiredText(resource.getSourceUrl(), 1000, "原作来源链接");
                requiredText(resource.getLicenseUrl(), 1000, "开放许可依据链接");
            }
        } else if ("EXTERNAL".equals(resource.getResourceType()) && "LINK_ONLY".equals(resource.getLicenseCode())) {
            requiredText(resource.getSourceUrl(), 1000, "原站链接");
            if (resource.getContentText() != null && !resource.getContentText().isBlank()) {
                throw new BusinessException("仅链接资源不能收录原站正文");
            }
        } else {
            throw new BusinessException("资源类型与授权不匹配，请使用自编资料、已核验开放许可的本站资料或原站链接");
        }
        validateHostedDocument(resource);
        if (resource.getSourceUrl() != null && !resource.getSourceUrl().isBlank()) validateHttpsUrl(resource.getSourceUrl());
        if (resource.getLicenseUrl() != null && !resource.getLicenseUrl().isBlank()) validateHttpsUrl(resource.getLicenseUrl());
        if (resource.getDownloadUrl() != null && !resource.getDownloadUrl().isBlank()) validateHttpsUrl(resource.getDownloadUrl());
    }

    private static void validateCatalogMetadata(StudyResource resource) {
        optionalText(resource.getPublisher(), 200, "出版社");
        optionalText(resource.getEducationLevel(), 40, "教育层次");
        if (resource.getPublicationYear() != null
                && (resource.getPublicationYear() < 1 || resource.getPublicationYear() > 9999)) {
            throw new BusinessException("出版年不正确，未知时请留空");
        }
        String isbn = resource.getIsbn();
        if (isbn != null && !isbn.isBlank()) {
            if (!isbn.matches("97[89][0-9]{10}")) throw new BusinessException("ISBN 必须是有效的13位 ISBN");
            int checksum = 0;
            for (int index = 0; index < isbn.length(); index++) {
                checksum += (isbn.charAt(index) - '0') * (index % 2 == 0 ? 1 : 3);
            }
            if (checksum % 10 != 0) throw new BusinessException("ISBN 校验位不正确");
        }
        if (!CATALOG_ONLY.equals(accessMode(resource))) return;
        if (!"EXTERNAL".equals(resource.getResourceType()) || !"LINK_ONLY".equals(resource.getLicenseCode())
                || !"TEXTBOOK".equals(resource.getResourceKind())) {
            throw new BusinessException("教材书目仅支持外部教材的官方页面链接");
        }
        if (resource.getDownloadUrl() != null && !resource.getDownloadUrl().isBlank()
                || resource.getContentText() != null && !resource.getContentText().isBlank()) {
            throw new BusinessException("教材书目不能收录正文或下载链接");
        }
    }

    private static boolean isImportable(StudyResource resource) {
        return "INTERNAL".equals(resource.getResourceType()) && resource.getLicenseCode() != null
                && HOSTED_LICENSES.contains(resource.getLicenseCode());
    }

    private static Integer resolveContentLength(StudyResource resource) {
        if (resource == null) return null;
        if (resource.getFullCharCount() != null && resource.getFullCharCount() > 0) {
            return resource.getFullCharCount();
        }
        if (resource.getContentLength() != null && resource.getContentLength() > 0) {
            return resource.getContentLength();
        }
        if (resource.getContentText() != null && !resource.getContentText().isEmpty()) {
            return resource.getContentText().length();
        }
        return null;
    }

    private static void validateHostedDocument(StudyResource resource) {
        if (resource.getPageCount() != null && resource.getPageCount() < 1) {
            throw new BusinessException("教材页数必须为正数，未知时请留空");
        }
        String documentUrl = optionalText(resource.getDocumentUrl(), 255, "本站教材路径");
        if (documentUrl == null) return;
        boolean validStaticPath = documentUrl.matches("^/open-books/[a-z0-9-]+/(?:book\\.pdf|full\\.txt)$");
        boolean validUploadedPath = documentUrl.matches("^/api/resources/files/[a-z0-9-]+/(?:book\\.pdf|full\\.txt)$");
        if (!isImportable(resource) || !OPEN_RESOURCE.equals(accessMode(resource))
                || !documentUrl.equals(resource.getDocumentUrl())
                || (!validStaticPath && !validUploadedPath)) {
            throw new BusinessException("本站教材仅支持已核验许可的完整 PDF 或全文文件路径");
        }
    }

    /** Validate links without resolving DNS or fetching third-party content. Literal/private/local hosts are disallowed. */
    private static void validateHttpsUrl(String value) {
        if (value.length() > 1000) throw new BusinessException("资源链接过长");
        try {
            URI uri = new URI(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean publicDomain = host.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")
                    && !host.matches(".*\\.(localhost|local|internal|lan|home|test|invalid|example)$");
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || !publicDomain
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                throw new BusinessException("资源链接必须是公开网站的 HTTPS 地址");
            }
        } catch (URISyntaxException exception) {
            throw new BusinessException("资源链接格式不正确");
        }
    }

    private static String attribution(StudyResource resource) {
        StringBuilder text = new StringBuilder("来源：").append(resource.getSourceName())
                .append("\n作者：").append(resource.getAuthor())
                .append("\n授权：").append(resource.getLicenseCode())
                .append("\n资源类别：").append(resource.getResourceKind())
                .append("\n使用说明：").append(resource.getLicenseNote());
        if (resource.getLanguageCode() != null && !resource.getLanguageCode().isBlank()) text.append("\n资料语言：").append(resource.getLanguageCode());
        if (resource.getCoverageNote() != null && !resource.getCoverageNote().isBlank()) text.append("\n覆盖范围：").append(resource.getCoverageNote());
        if (resource.getDownloadUrl() != null && !resource.getDownloadUrl().isBlank()) text.append("\n官方下载：").append(resource.getDownloadUrl());
        if (resource.getDocumentUrl() != null && !resource.getDocumentUrl().isBlank()) text.append("\n本站原文件：").append(resource.getDocumentUrl());
        if (resource.getSourceUrl() != null && !resource.getSourceUrl().isBlank()) text.append("\n原文链接：").append(resource.getSourceUrl());
        if (resource.getLicenseUrl() != null && !resource.getLicenseUrl().isBlank()) text.append("\n授权链接：").append(resource.getLicenseUrl());
        return text.toString();
    }

    private static String truncate(String value, int length) {
        if (value == null || value.length() <= length) return value;
        int end = Character.isHighSurrogate(value.charAt(length - 1)) ? length - 1 : length;
        return value.substring(0, end);
    }
}
