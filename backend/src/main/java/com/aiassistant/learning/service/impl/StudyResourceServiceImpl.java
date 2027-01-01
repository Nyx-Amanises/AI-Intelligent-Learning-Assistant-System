package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.ResourcePublication.OPEN_RESOURCE;
import static com.aiassistant.learning.service.impl.ResourcePublication.PUBLISHED;
import static com.aiassistant.learning.service.impl.ResourcePublication.buildDefaultSummary;
import static com.aiassistant.learning.service.impl.ResourcePublication.normalizeOptionalIsbn;
import static com.aiassistant.learning.service.impl.ResourcePublication.optionalText;
import static com.aiassistant.learning.service.impl.ResourcePublication.requireResourceKind;
import static com.aiassistant.learning.service.impl.ResourcePublication.requireStatus;
import static com.aiassistant.learning.service.impl.ResourcePublication.validatePublication;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUpdateRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUploadRequest;
import com.aiassistant.learning.dto.resource.ResourceAdminPageQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.entity.StudyResource;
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
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** 公共资源的权限校验与事务边界。文件、编目查询、个人副本与异步 OCR 各自独立。 */
@Service
public class StudyResourceServiceImpl implements StudyResourceService {
    private static final Logger log = LoggerFactory.getLogger(StudyResourceServiceImpl.class);
    private final StudyResourceMapper resourceMapper;
    private final StudyResourceUserMapper userResourceMapper;
    private final SysUserMapper userMapper;
    private final AdminResourceMetadataExtractor metadataExtractor;
    private final LocalPdfOcrService localPdfOcrService;
    private final StudyResourceVectorIndexMapper sharedVectorIndexMapper;
    private final StudyResourceQuestionTemplateMapper questionTemplateMapper;
    private final ResourceCatalog catalog;
    private final ResourceBookFiles files;
    private final ResourceCopies copies;
    private final ResourceOcrWorkflow ocr;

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

    public StudyResourceServiceImpl(
            StudyResourceMapper resourceMapper,
            StudyResourceUserMapper userResourceMapper,
            StudyMaterialService materialService,
            KnowledgeMasteryService masteryService,
            SysUserMapper userMapper,
            FileStorageProperties fileStorageProperties,
            AdminResourceMetadataExtractor metadataExtractor,
            LocalPdfOcrService localPdfOcrService,
            StudyResourceVectorIndexMapper sharedVectorIndexMapper,
            AiTaskService aiTaskService) {
        this(resourceMapper, userResourceMapper, materialService, masteryService, userMapper, fileStorageProperties,
                metadataExtractor, localPdfOcrService, sharedVectorIndexMapper, aiTaskService, null, null);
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
            @Autowired(required = false) @Lazy AiTaskService aiTaskService,
            @Nullable StudyResourceQuestionTemplateMapper questionTemplateMapper,
            @Nullable PlatformTransactionManager transactionManager) {
        this.resourceMapper = resourceMapper;
        this.userResourceMapper = userResourceMapper;
        this.userMapper = userMapper;
        this.metadataExtractor = metadataExtractor;
        this.localPdfOcrService = localPdfOcrService;
        this.sharedVectorIndexMapper = sharedVectorIndexMapper;
        this.questionTemplateMapper = questionTemplateMapper;
        this.catalog = new ResourceCatalog(resourceMapper, userResourceMapper, masteryService);
        this.files = new ResourceBookFiles(fileStorageProperties == null ? defaultStorageProperties() : fileStorageProperties);
        this.copies = new ResourceCopies(userResourceMapper, materialService, files);
        this.ocr = new ResourceOcrWorkflow(resourceMapper, userResourceMapper, localPdfOcrService,
                sharedVectorIndexMapper, questionTemplateMapper, aiTaskService, transactionManager, copies);
    }

    private static FileStorageProperties defaultStorageProperties() {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir("./uploads");
        return props;
    }

    @Override
    public PageVO<ResourceVO> page(Long userId, ResourcePageQuery query) {
        ResourceCatalog.validatePage(query);
        if (Boolean.TRUE.equals(query.getBookmarkedOnly())) {
            requireUser(userId);
        }
        return catalog.queryPage(userId, query, PUBLISHED, query.getSubject(), Boolean.TRUE.equals(query.getBookmarkedOnly()), false);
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
        return catalog.detail(userId, resource, includeContent);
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
                materialId = copies.importPublishedMaterial(userId, resource, true);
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
        return copies.importPublishedMaterial(userId, resource, false);
    }

    @Override
    public List<ResourceVO> recommendations(Long userId, String knowledgePoint, int limit) {
        return catalog.recommendations(userId, knowledgePoint, limit);
    }

    @Override
    public PageVO<ResourceVO> adminPage(Long userId, ResourceAdminPageQuery query) {
        requireAdmin(userId);
        ResourceCatalog.validatePage(query);
        if (query.getStatus() != null) requireStatus(query.getStatus());
        return catalog.queryPage(userId, query, query.getStatus(), null, false, true);
    }

    @Override
    public ResourceVO adminDetail(Long userId, Long resourceId) {
        requireAdmin(userId);
        requireId(resourceId);
        StudyResource resource = resourceMapper.findById(resourceId);
        if (resource == null) throw new BusinessException(404, "资源不存在");
        ResourceVO detail = catalog.detail(userId, resource, true);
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
        AdminResourceAutofillRequest request = files.sampleForAutofill(resource, overrides);
        return metadataExtractor.extract(userId, request);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ResourceVO adminUpload(Long userId, AdminResourceUploadRequest request, MultipartFile file, MultipartFile coverFile) {
        requireAdmin(userId);
        if (request == null) throw new BusinessException("请填写书籍信息");
        String fileType = ResourceBookFiles.fileType(file);
        String title = optionalText(request.getTitle(), 200, "书名");
        if (title == null) {
            title = ResourceBookFiles.inferTitleFromFilename(file.getOriginalFilename());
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
        Path resourceDir = files.resolveResourcesRootDir().resolve(slug);
        try {
            StudyResource entity = new StudyResource();
            entity.setTitle(title);
            ResourceBookFiles.StoredBook stored = files.store(slug, resourceDir, entity, fileType, file, coverFile,
                    request.getSummary(), localPdfOcrService);
            String summary = optionalText(request.getSummary(), 500, "简介");
            if (summary == null) {
                summary = buildDefaultSummary(title, subject, author, entity.getPageCount(), entity.getContentText());
            }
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
            entity.setViewCount(0L);
            entity.setSourceName(sourceName);
            entity.setAuthor(author);
            entity.setLicenseCode("INTERNAL");
            entity.setLicenseNote("本站管理员上传的学习资料，仅供站内学习与检索使用。");
            entity.setStatus(publishNow ? PUBLISHED : "DRAFT");
            entity.setReviewNote(publishNow ? "管理员上传并直接上架" : "管理员上传至草稿箱");
            entity.setReviewedBy(userId);
            entity.setReviewedAt(LocalDateTime.now());

            validatePublication(entity);
            if (resourceMapper.insertResource(entity) != 1 || entity.getId() == null) {
                throw new BusinessException(500, "书籍保存失败，请重试");
            }
            if (stored.needsOcr()) {
                ocr.queueAfterUpload(userId, entity, stored.pdfPath());
            }
            return catalog.uploaded(entity);
        } catch (BusinessException ex) {
            ResourceBookFiles.cleanupDirectoryQuietly(resourceDir);
            throw ex;
        } catch (Exception ex) {
            ResourceBookFiles.cleanupDirectoryQuietly(resourceDir);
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
        ocr.manualRetry(userId, resource, files.hostedPdf(resource));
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
        return catalog.detail(userId, existing, false);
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
        String hostedSlug = ResourceBookFiles.extractHostedSlug(resource.getDocumentUrl());
        if (hostedSlug == null) {
            hostedSlug = ResourceBookFiles.extractHostedSlug(resource.getCoverUrl());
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
            Path rootDir = files.resolveResourcesRootDir();
            Path targetDir = rootDir.resolve(hostedSlug).normalize();
            if (targetDir.startsWith(rootDir) && !targetDir.equals(rootDir)) {
                Runnable cleanup = () -> ResourceBookFiles.cleanupDirectoryQuietly(targetDir);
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

    @Override
    public int recoverInterruptedOcrTasks() {
        return resourceMapper.recoverInterruptedOcrTasks("服务重启导致后台 OCR 任务中断，请在资料详情页重新点击「执行 OCR」");
    }

    void runResourceOcrTask(Long resourceId, Path pdfPath, Integer pageCount, Long ocrTaskId) {
        ocr.runResourceOcrTask(resourceId, pdfPath, pageCount, ocrTaskId);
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
}
