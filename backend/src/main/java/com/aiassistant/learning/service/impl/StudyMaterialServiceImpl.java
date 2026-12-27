package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialCoverFiles;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.common.util.MaterialTextChunker.Options;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.dto.material.MaterialPageQuery;
import com.aiassistant.learning.dto.material.MaterialParseRequest;
import com.aiassistant.learning.dto.material.MaterialUpdateRequest;
import com.aiassistant.learning.dto.material.MaterialUrlImportRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiTaskService;
import org.springframework.context.annotation.Lazy;
import com.aiassistant.learning.vo.material.MaterialDetailVO;
import com.aiassistant.learning.vo.material.MaterialPageVO;
import com.aiassistant.learning.vo.material.MaterialSegmentVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 学习资料业务实现类。
 *
 * <p>这个类承担资料板块的主要业务：手动创建文本资料、上传文件、分页查询、
 * 解析文件、切分资料片段，以及删除资料时清理向量数据。</p>
 */
@Service
public class StudyMaterialServiceImpl extends ServiceImpl<com.aiassistant.learning.mapper.StudyMaterialMapper, StudyMaterial>
        implements StudyMaterialService {

    private static final Logger log = LoggerFactory.getLogger(StudyMaterialServiceImpl.class);

    private final MaterialSegmentMapper materialSegmentMapper;
    private final FileStorageProperties fileStorageProperties;
    private final TransactionTemplate parseTransaction;
    private final WebPageContentFetcher webPageContentFetcher;
    private final MultimodalOcrService multimodalOcrService;
    private final LocalPdfOcrService localPdfOcrService;
    private final MaterialFileStorageHelper fileStorageHelper;
    private final MaterialQueryAssembler queryAssembler;
    private final MaterialAutoPipelineHelper autoPipelineHelper;

    public StudyMaterialServiceImpl(
            MaterialSegmentMapper materialSegmentMapper,
            FileStorageProperties fileStorageProperties,
            VectorStoreService vectorStoreService,
            AiTaskService aiTaskService,
            AiConfigService aiConfigService,
            PlatformTransactionManager transactionManager
    ) {
        this(materialSegmentMapper, fileStorageProperties, vectorStoreService, aiTaskService, aiConfigService,
                transactionManager, null, null, null, null);
    }

    public StudyMaterialServiceImpl(
            MaterialSegmentMapper materialSegmentMapper,
            FileStorageProperties fileStorageProperties,
            VectorStoreService vectorStoreService,
            AiTaskService aiTaskService,
            AiConfigService aiConfigService,
            PlatformTransactionManager transactionManager,
            WebPageContentFetcher webPageContentFetcher,
            MultimodalOcrService multimodalOcrService
    ) {
        this(materialSegmentMapper, fileStorageProperties, vectorStoreService, aiTaskService, aiConfigService,
                transactionManager, webPageContentFetcher, multimodalOcrService, null, null);
    }

    public StudyMaterialServiceImpl(
            MaterialSegmentMapper materialSegmentMapper,
            FileStorageProperties fileStorageProperties,
            VectorStoreService vectorStoreService,
            AiTaskService aiTaskService,
            AiConfigService aiConfigService,
            PlatformTransactionManager transactionManager,
            WebPageContentFetcher webPageContentFetcher,
            MultimodalOcrService multimodalOcrService,
            StudyResourceVectorIndexMapper sharedVectorIndexMapper
    ) {
        this(materialSegmentMapper, fileStorageProperties, vectorStoreService, aiTaskService, aiConfigService,
                transactionManager, webPageContentFetcher, multimodalOcrService, sharedVectorIndexMapper, null);
    }

    @Autowired
    public StudyMaterialServiceImpl(
            MaterialSegmentMapper materialSegmentMapper,
            FileStorageProperties fileStorageProperties,
            VectorStoreService vectorStoreService,
            @Lazy AiTaskService aiTaskService,
            AiConfigService aiConfigService,
            PlatformTransactionManager transactionManager,
            @Autowired(required = false) WebPageContentFetcher webPageContentFetcher,
            @Autowired(required = false) MultimodalOcrService multimodalOcrService,
            @Autowired(required = false) StudyResourceVectorIndexMapper sharedVectorIndexMapper,
            @Autowired(required = false) LocalPdfOcrService localPdfOcrService
    ) {
        this.materialSegmentMapper = materialSegmentMapper;
        this.fileStorageProperties = fileStorageProperties;
        this.webPageContentFetcher = webPageContentFetcher;
        this.multimodalOcrService = multimodalOcrService;
        this.localPdfOcrService = localPdfOcrService;
        this.fileStorageHelper = new MaterialFileStorageHelper(fileStorageProperties);
        this.queryAssembler = new MaterialQueryAssembler(materialSegmentMapper);
        this.autoPipelineHelper = new MaterialAutoPipelineHelper(
                materialSegmentMapper, vectorStoreService, aiTaskService, aiConfigService, sharedVectorIndexMapper);
        this.parseTransaction = new TransactionTemplate(transactionManager);
        this.parseTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 手动创建文本资料。
     *
     * <p>用户直接输入文本时，不需要等待文件解析，资料状态会直接设为 SUCCESS，
     * 并使用默认窗口切分正文，同时保存完整原文以支持之后调整分块。</p>
     *
     * @param userId 当前登录用户 ID
     * @param request 创建资料请求
     * @return 新资料 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createTextMaterial(Long userId, MaterialCreateRequest request) {
        Options options = MaterialTextChunker.options(null, null);
        MaterialFileParser.ParsedFile pdf = request.getParsedPdf();
        ParsedContent parsedContent = pdf == null ? buildParsedContent(request.getContentText(), null, options)
                : buildParsedContentFromFile(pdf, options);
        StudyMaterial material = new StudyMaterial();
        material.setUserId(userId);
        material.setTitle(request.getTitle());
        material.setMaterialType(request.getMaterialType());
        material.setSourceType("MANUAL");
        material.setParseStatus("SUCCESS");
        material.setSummaryStatus("PENDING");
        material.setDifficultyLevel(request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel());
        material.setTags(normalizeTags(request.getTags()));
        material.setDescription(trimToNull(request.getDescription()));
        material.setTotalCharacters(parsedContent.text().length());
        material.setTotalPages(parsedContent.totalPages());
        material.setSourceText(pdf == null ? parsedContent.text() : pdfSource(pdf));
        applyChunkMetadata(material, parsedContent, options);
        if (pdf != null) material.setContentHash(pdfHash(material.getSourceText()));
        material.setSharedVectorResourceId(request.getSharedVectorResourceId());
        material.setDeleted(0);
        this.save(material);

        saveSegments(material.getId(), parsedContent.segments());
        dispatchImportTasks(userId, material, parsedContent.segments().size());
        return material.getId();
    }

    private void dispatchImportTasks(Long userId, StudyMaterial material, int count) {
        boolean reused = autoPipelineHelper.tryBindExistingSharedVectors(userId, material, count);
        autoPipelineHelper.dispatchAutoTasksAfterReady(userId, material.getId(),
                material.getSharedVectorResourceId() == null, !reused);
    }

    // 原始文本按物理页用换页符分隔。不可 trim，否则首尾空白页会丢失。
    private static String pdfSource(MaterialFileParser.ParsedFile pdf) {
        return pdf.pages().stream().map(page -> page.text().replace('\f', '\n'))
                .collect(java.util.stream.Collectors.joining("\f"));
    }

    private static String pdfHash(String source) {
        return MaterialTextChunker.contentHash("PDF[" + source + "]");
    }

    private ParsedContent parseSnapshot(StudyMaterial material, String source, Options options) {
        if (!"PDF".equals(material.getMaterialType()) || material.getTotalPages() == null) {
            return buildParsedContent(source, null, options);
        }
        MaterialFileParser.ParsedFile pdf = MaterialFileParser.fromPdfSource(source, material.getTotalPages());
        if (pdf == null) {
            throw new BusinessException("PDF 原文页数与资料记录不一致，请重新导入");
        }
        return buildParsedContentFromFile(pdf, options);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refreshImportedPdf(Long userId, Long materialId, Long resourceId, String expectedHash,
            MaterialFileParser.ParsedFile pdf) {
        StudyMaterial material = getOne(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial.class, field -> true)
                .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, userId)
                .eq(StudyMaterial::getSharedVectorResourceId, resourceId).last("limit 1 for update"));
        if (material == null || !"MANUAL".equals(material.getSourceType())
                || !"SUCCESS".equals(material.getParseStatus()) || !StringUtils.hasText(expectedHash)
                || !expectedHash.equals(material.getContentHash()) || !StringUtils.hasText(material.getSourceText())) return;
        String actualHash = material.getTotalPages() == null ? MaterialTextChunker.contentHash(material.getSourceText())
                : pdfHash(material.getSourceText());
        if (!expectedHash.equals(actualHash)) return;
        String source = pdfSource(pdf);
        if (actualHash.equals(pdfHash(source))) return;
        Options options = MaterialTextChunker.options(null, null);
        ParsedContent parsed = buildParsedContentFromFile(pdf, options);
        applyChunkMetadata(material, parsed, options);
        material.setMaterialType("PDF");
        material.setSourceText(source);
        material.setContentHash(pdfHash(source));
        material.setTotalPages(pdf.totalPages());
        material.setTotalCharacters(parsed.text().length());
        material.setSummaryStatus("PENDING");
        material.setParseAttemptId(UUID.randomUUID().toString());
        if (!updateById(material)) throw new BusinessException(409, "资料已变化，请重新导入");
        saveSegments(materialId, parsed.segments());
        dispatchImportTasks(userId, material, parsed.segments().size());
    }

    /**
     * 上传文件资料。
     *
     * <p>这个方法负责校验文件类型与文件头、保存文件、创建资料记录并立即尝试解析；
     * 如果事务最终回滚，已经写到磁盘上的文件也会被删掉，避免留下孤儿文件。</p>
     *
     * @param userId 当前登录用户 ID
     * @param file 上传文件
     * @return 新资料 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadMaterial(Long userId, MultipartFile file) {
        MaterialFileStorageHelper.StoredMaterialFile stored = fileStorageHelper.storeUploadedFile(file);
        String originalFilename = stored.originalFilename();
        String materialType = stored.materialType();
        Path targetPath = stored.targetPath();

        StudyMaterial material = new StudyMaterial();
        material.setUserId(userId);
        material.setTitle(stored.baseName());
        material.setMaterialType(materialType);
        material.setSourceType("UPLOAD");
        material.setFileName(originalFilename);
        material.setFileUrl(targetPath.toString());
        material.setFileSize(file.getSize());
        material.setParseStatus("PENDING");
        material.setSummaryStatus("PENDING");
        material.setDifficultyLevel(3);
        material.setDeleted(0);
        if (!this.save(material)) throw new BusinessException(500, "资料保存失败，请稍后重试");

        Options options = MaterialTextChunker.options(null, null);
        if ("PDF".equals(materialType)) {
            MaterialFileParser.PdfTextProbe probe = probeScannedPdfForLocalOcr(targetPath);
            if (probe != null) {
                String attemptId = UUID.randomUUID().toString();
                material.setParseStatus("PROCESSING");
                material.setParseAttemptId(attemptId);
                material.setTotalPages(probe.totalPages() > 0 ? probe.totalPages() : null);
                material.setParseErrorMessage("检测到扫描版 PDF（无文字层），正在后台自动执行本地 OCR 识别并生成可搜索文字层…");
                if (!this.updateById(material)) {
                    throw new BusinessException(500, "解析中状态保存失败，请稍后重试");
                }
                Long ocrTaskId = autoPipelineHelper.createTrackedMaterialOcrTaskQuietly(
                        userId, material.getId(), material.getTitle(), probe.totalPages(), material.getParseErrorMessage());
                dispatchMaterialOcrAfterCommit(userId, material.getId(), targetPath, probe.totalPages(), options, attemptId, ocrTaskId);
                return material.getId();
            }
        }
        ParsedContent parsedContent;
        try {
            parsedContent = parseFile(material, options);
            applyChunkMetadata(material, parsedContent, options);
        } catch (Exception exception) {
            log.error("资料上传后自动解析失败: {}", exception.getMessage(), exception);
            material.setParseStatus("FAILED");
            material.setParseErrorMessage(parseFailureMessage(exception));
            if (!this.updateById(material)) throw new BusinessException(500, "解析失败状态未能保存，请稍后重试");
            return material.getId();
        }
        // 数据库存储错误必须冒泡并回滚，不能把半套分块当作可继续使用的资料。
        saveSegments(material.getId(), parsedContent.segments());
        material.setParseStatus("SUCCESS");
        material.setTotalPages(parsedContent.totalPages());
        material.setTotalCharacters(parsedContent.text().length());
        if (!this.updateById(material)) throw new BusinessException(500, "解析结果保存失败，请稍后重试");
        autoPipelineHelper.dispatchAutoTasksAfterReady(userId, material.getId());

        return material.getId();
    }

    /**
     * 抓取网页链接正文并保存为可检索、可重新分块的学习资料。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long importUrlMaterial(Long userId, MaterialUrlImportRequest request) {
        if (webPageContentFetcher == null) {
            throw new BusinessException(500, "网页抓取服务未初始化");
        }
        WebPageContentFetcher.FetchedWebPage fetched = webPageContentFetcher.fetch(request.getUrl());
        Options options = MaterialTextChunker.options(null, null);
        ParsedContent parsedContent = buildParsedContent(fetched.contentText(), null, options);

        StudyMaterial material = new StudyMaterial();
        material.setUserId(userId);
        material.setTitle(StringUtils.hasText(request.getTitle()) ? request.getTitle().trim() : fetched.title());
        material.setMaterialType("WEB");
        material.setSourceType("MANUAL");
        material.setParseStatus("SUCCESS");
        material.setSummaryStatus("PENDING");
        material.setDifficultyLevel(request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel());
        material.setTags(normalizeTags(request.getTags()));
        String desc = StringUtils.hasText(request.getDescription())
                ? request.getDescription().trim()
                : "来源网页：" + fetched.finalUrl();
        material.setDescription(desc.length() > 500 ? desc.substring(0, 500) : desc);
        material.setTotalCharacters(parsedContent.text().length());
        material.setSourceText(parsedContent.text());
        applyChunkMetadata(material, parsedContent, options);
        material.setDeleted(0);
        this.save(material);

        saveSegments(material.getId(), parsedContent.segments());
        autoPipelineHelper.dispatchAutoTasksAfterReady(userId, material.getId());
        return material.getId();
    }

    /**
     * 分页查询资料列表。
     *
     * @param userId 当前登录用户 ID
     * @param query 查询条件
     * @return 资料分页结果
     */
    @Override
    public PageVO<MaterialPageVO> pageMaterials(Long userId, MaterialPageQuery query) {
        String keyword = StringUtils.hasText(query.getKeyword())
                ? query.getKeyword().trim()
                : (StringUtils.hasText(query.getTitle()) ? query.getTitle().trim() : null);
        Page<StudyMaterial> page = this.page(
                new Page<>(query.getCurrent(), query.getSize()),
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getUserId, userId)
                        .and(keyword != null, wrapper -> wrapper
                                .like(StudyMaterial::getTitle, keyword)
                                .or()
                                .like(StudyMaterial::getTags, keyword)
                                .or()
                                .like(StudyMaterial::getDescription, keyword))
                        .eq(StringUtils.hasText(query.getMaterialType()), StudyMaterial::getMaterialType, query.getMaterialType())
                        .eq(StringUtils.hasText(query.getParseStatus()), StudyMaterial::getParseStatus, query.getParseStatus())
                        .orderByDesc(StudyMaterial::getCreatedAt)
        );

        List<MaterialPageVO> records = queryAssembler.buildMaterialPageRecords(getBaseMapper(), page.getRecords());

        return PageVO.<MaterialPageVO>builder()
                .current(page.getCurrent())
                .size(page.getSize())
                .total(page.getTotal())
                .pages(page.getPages())
                .records(records)
                .build();
    }

    /**
     * 给 AI 助手使用的资料搜索。
     *
     * <p>只返回解析成功的资料，避免助手选中还不能用于检索的资料。</p>
     *
     * @param userId 当前登录用户 ID
     * @param keyword 搜索关键词
     * @param limit 最多返回条数
     * @return 匹配的资料列表
     */
    @Override
    public List<MaterialPageVO> searchAssistantMaterials(Long userId, String keyword, int limit) {
        int resolvedLimit = Math.max(1, Math.min(limit, 10));
        String normalizedKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        List<StudyMaterial> records = this.list(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial.class, info -> !info.getProperty().equals("sourceText"))
                .eq(StudyMaterial::getUserId, userId)
                .eq(StudyMaterial::getParseStatus, "SUCCESS")
                .orderByDesc(StudyMaterial::getLastStudyTime)
                .orderByDesc(StudyMaterial::getCreatedAt));
        if (!StringUtils.hasText(normalizedKeyword)) {
            return queryAssembler.buildMaterialPageRecords(getBaseMapper(), records.stream()
                    .limit(resolvedLimit)
                    .toList());
        }
        String normalizedSearchText = queryAssembler.normalizeMaterialSearchText(normalizedKeyword);
        List<StudyMaterial> matchedRecords = records.stream()
                .filter(material -> queryAssembler.materialMatchesKeyword(material, normalizedKeyword, normalizedSearchText))
                .sorted((left, right) -> Integer.compare(
                        queryAssembler.computeMaterialSearchScore(right, normalizedKeyword, normalizedSearchText),
                        queryAssembler.computeMaterialSearchScore(left, normalizedKeyword, normalizedSearchText)
                ))
                .limit(resolvedLimit)
                .toList();
        return queryAssembler.buildMaterialPageRecords(getBaseMapper(), matchedRecords);
    }

    /**
     * 给 AI 助手浏览资料使用的便捷重载。
     *
     * @param userId 当前登录用户 ID
     * @param keyword 可选关键词
     * @param limit 最多返回条数
     * @return 简化分页结果
     */
    @Override
    public PageVO<MaterialPageVO> browseAssistantMaterials(Long userId, String keyword, int limit) {
        return browseAssistantMaterials(userId, keyword, limit, false);
    }

    /**
     * 给 AI 助手浏览资料使用。
     *
     * <p>这里先按用户和关键词查出资料，再根据 embeddingReadyOnly 过滤是否已有可用向量分段。</p>
     *
     * @param userId 当前登录用户 ID
     * @param keyword 可选关键词
     * @param limit 最多返回条数
     * @param embeddingReadyOnly 是否只返回向量已准备好的资料
     * @return 简化分页结果
     */
    @Override
    public PageVO<MaterialPageVO> browseAssistantMaterials(Long userId, String keyword, int limit, boolean embeddingReadyOnly) {
        long resolvedLimit = Math.max(1, Math.min(limit, 10));
        String normalizedKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        List<StudyMaterial> materials = this.list(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getUserId, userId)
                .and(StringUtils.hasText(normalizedKeyword), wrapper -> wrapper
                        .like(StudyMaterial::getTitle, normalizedKeyword)
                        .or()
                        .like(StudyMaterial::getTags, normalizedKeyword))
                .orderByDesc(StudyMaterial::getLastStudyTime)
                .orderByDesc(StudyMaterial::getCreatedAt));

        List<MaterialPageVO> allRecords = queryAssembler.buildMaterialPageRecords(getBaseMapper(), materials);
        List<MaterialPageVO> filteredRecords = allRecords.stream()
                .filter(item -> !embeddingReadyOnly || (item.getEmbeddedSegmentCount() != null && item.getEmbeddedSegmentCount() > 0))
                .toList();
        List<MaterialPageVO> records = filteredRecords.stream()
                .limit(resolvedLimit)
                .toList();

        return PageVO.<MaterialPageVO>builder()
                .current(1L)
                .size(resolvedLimit)
                .total((long) filteredRecords.size())
                .pages(filteredRecords.isEmpty() ? 0L : (long) Math.ceil((double) filteredRecords.size() / resolvedLimit))
                .records(records)
                .build();
    }

    @Override
    public ParseStatus getParseStatus(Long userId, Long materialId) {
        StudyMaterial material = getOne(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial::getParseStatus, StudyMaterial::getParseErrorMessage)
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId));
        if (material == null) throw new BusinessException(404, "资料不存在");
        return new ParseStatus(material.getParseStatus(), material.getParseErrorMessage());
    }

    /**
     * 查询资料详情。
     *
     * <p>会校验资料归属，优先提供已发布教材原文，并保留分段列表供总结等页面预览。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @return 资料详情
     */
    @Override
    public MaterialDetailVO getMaterialDetail(Long userId, Long materialId) {
        return getMaterialDetail(userId, materialId, false);
    }

    @Override
    public MaterialDetailVO getMaterialDetail(Long userId, Long materialId, boolean readingView) {
        StudyMaterial material = getUserOwnedMaterial(userId, materialId);
        StudyResource sourceDocument = getBaseMapper().findPublishedSourceDocument(userId, materialId);
        MaterialQueryAssembler.SourceResourceMeta sourceMeta = sourceDocument == null
                ? queryAssembler.buildSourceResourceMetaMap(getBaseMapper(), List.of(materialId)).get(materialId)
                : new MaterialQueryAssembler.SourceResourceMeta(sourceDocument.getCoverUrl(), sourceDocument.getDocumentUrl());
        String contentText = sourceDocument == null ? getBaseMapper().findOwnedSourceText(userId, materialId) : null;
        if (contentText != null && material.getTotalPages() != null && "PDF".equals(material.getMaterialType())) {
            contentText = contentText.replace('\f', '\n');
        }
        String resolvedCoverUrl = queryAssembler.resolveEffectiveCoverUrl(
                material, sourceMeta == null ? null : sourceMeta.coverUrl());
        String resolvedMaterialType = queryAssembler.resolveEffectiveMaterialType(
                material.getMaterialType(), sourceMeta == null ? null : sourceMeta.documentUrl());
        MaterialQueryAssembler.EmbeddingStats embeddingStats = queryAssembler.buildEmbeddingStatsMap(List.of(materialId))
                .getOrDefault(materialId, MaterialQueryAssembler.EmbeddingStats.empty());
        // 阅读已有 PDF 或完整原文时不用下载检索分段；旧资料只有分段时仍用它们显示正文。
        boolean readablePdf = sourceDocument != null && sourceDocument.getDocumentUrl() != null
                && sourceDocument.getDocumentUrl().matches("/open-books/[a-z0-9-]+/book\\.pdf");
        List<MaterialSegmentVO> segments = readingView && (readablePdf || StringUtils.hasText(contentText))
                ? List.of() : loadDetailSegments(materialId);
        return MaterialDetailVO.builder()
                .id(material.getId())
                .coverUrl(resolvedCoverUrl)
                .resourceId(sourceDocument == null ? null : sourceDocument.getId())
                .documentUrl(sourceDocument == null ? null : sourceDocument.getDocumentUrl())
                .contentText(contentText)
                .title(material.getTitle())
                .materialType(resolvedMaterialType)
                .sourceType(material.getSourceType())
                .fileName(material.getFileName())
                .fileSize(material.getFileSize())
                .parseStatus(material.getParseStatus())
                .parseErrorMessage(material.getParseErrorMessage())
                .summaryStatus(material.getSummaryStatus())
                .summaryGenerationMode(GenerationModes.normalize(material.getSummaryGenerationMode()))
                .chunkStrategy(queryAssembler.normalizeChunkStrategy(material.getChunkStrategy()))
                .chunkSize(material.getChunkSize())
                .chunkOverlap(material.getChunkOverlap())
                .contentHash(material.getContentHash())
                .difficultyLevel(material.getDifficultyLevel())
                .tags(material.getTags())
                .description(material.getDescription())
                .totalPages(material.getTotalPages())
                .totalCharacters(material.getTotalCharacters())
                .embeddingStatus(queryAssembler.resolveEmbeddingStatus(material.getParseStatus(), embeddingStats))
                .embeddedSegmentCount(embeddingStats.embeddedSegments())
                .totalSegmentCount(embeddingStats.totalSegments())
                .lastStudyTime(material.getLastStudyTime())
                .createdAt(material.getCreatedAt())
                .segments(segments)
                .build();
    }

    private List<MaterialSegmentVO> loadDetailSegments(Long materialId) {
        return materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                        .select(MaterialSegment::getId, MaterialSegment::getSegmentNo, MaterialSegment::getPageNo,
                                MaterialSegment::getSectionTitle, MaterialSegment::getContentText)
                        .eq(MaterialSegment::getMaterialId, materialId)
                        .orderByAsc(MaterialSegment::getSegmentNo))
                .stream().map(segment -> MaterialSegmentVO.builder()
                        .id(segment.getId()).segmentNo(segment.getSegmentNo()).pageNo(segment.getPageNo())
                        .sectionTitle(segment.getSectionTitle()).contentText(segment.getContentText()).build())
                .toList();
    }

    /**
     * 修改资料标题。
     *
     * <p>如果第一个分段标题刚好等于旧资料名，也会同步更新，避免详情页显示旧标题。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @param title 新标题
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void renameMaterial(Long userId, Long materialId, String title) {
        StudyMaterial material = getUserOwnedMaterial(userId, materialId);
        String previousTitle = material.getTitle();
        String normalizedTitle = normalizeTitle(title, "资料标题不能为空");
        material.setTitle(normalizedTitle);
        this.updateById(material);
        syncFirstSegmentTitle(materialId, previousTitle, normalizedTitle);
    }

    /**
     * 编辑资料信息。
     *
     * <p>用显式 set 写入可编辑列：标签、说明传空时会被清空（updateById 会跳过 null 字段，做不到这一点），
     * 也不会覆盖解析状态、文件路径等其他字段。难度不传时保持原值。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @param request 新的资料信息
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMaterialInfo(Long userId, Long materialId, MaterialUpdateRequest request) {
        StudyMaterial material = getUserOwnedMaterial(userId, materialId);
        String normalizedTitle = normalizeTitle(request.getTitle(), "资料标题不能为空");
        String normalizedTags = normalizeTags(request.getTags());
        if (normalizedTags != null && normalizedTags.length() > 255) {
            throw new BusinessException("标签长度不能超过255个字符");
        }
        this.update(new LambdaUpdateWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, material.getId())
                .eq(StudyMaterial::getUserId, userId)
                .set(StudyMaterial::getTitle, normalizedTitle)
                .set(StudyMaterial::getTags, normalizedTags)
                .set(StudyMaterial::getDescription, trimToNull(request.getDescription()))
                .set(request.getDifficultyLevel() != null, StudyMaterial::getDifficultyLevel, request.getDifficultyLevel()));
        syncFirstSegmentTitle(materialId, material.getTitle(), normalizedTitle);
    }

    /**
     * 文本资料的第一个分段标题默认等于资料名，资料改名时一并更新，避免详情页显示旧标题。
     */
    private void syncFirstSegmentTitle(Long materialId, String previousTitle, String newTitle) {
        if (newTitle.equals(previousTitle)) {
            return;
        }
        materialSegmentMapper.update(null, Wrappers.<MaterialSegment>lambdaUpdate()
                .eq(MaterialSegment::getMaterialId, materialId)
                .eq(MaterialSegment::getSegmentNo, 1)
                .eq(StringUtils.hasText(previousTitle), MaterialSegment::getSectionTitle, previousTitle)
                .set(MaterialSegment::getSectionTitle, newTitle));
    }

    /**
     * 解析资料文件并生成分段。
     *
     * <p>解析前先把状态改为 PROCESSING。解析成功后删除旧分段和旧向量，
     * 再保存新的分段；失败时把状态改为 FAILED 并抛出业务异常。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     */
    @Override
    public void parseMaterial(Long userId, Long materialId) {
        parseMaterial(userId, materialId, new MaterialParseRequest());
    }

    @Override
    public void parseMaterial(Long userId, Long materialId, MaterialParseRequest request) {
        MaterialParseRequest resolved = request == null ? new MaterialParseRequest() : request;
        Options options = MaterialTextChunker.options(resolved.getChunkSize(), resolved.getChunkOverlap());
        ParseAttempt attempt = new ParseAttempt(UUID.randomUUID().toString());
        AsyncOcrPlan asyncOcrPlan = tryPrepareAsyncPdfOcr(userId, materialId, attempt.id);
        if (asyncOcrPlan != null) {
            Long ocrTaskId = autoPipelineHelper.createTrackedMaterialOcrTaskQuietly(
                    userId, materialId, asyncOcrPlan.title(), asyncOcrPlan.totalPages(),
                    "检测到扫描版 PDF（无文字层），正在后台执行本地 OCR 识别…");
            boolean submitted = localPdfOcrService.submitAsync(() ->
                    runAsyncMaterialPdfOcr(userId, materialId, asyncOcrPlan.pdfPath(), asyncOcrPlan.totalPages(), options, attempt.id, ocrTaskId));
            if (!submitted) {
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, "后台 OCR 队列已满，请稍后重试");
                parseTransaction.executeWithoutResult(status -> {
                    StudyMaterial current = lockParseMaterial(userId, materialId);
                    if (attempt.id.equals(current.getParseAttemptId())) {
                        persistParseFailure(userId, current, attempt.id,
                                new BusinessException(503, "后台 OCR 队列已满，请稍后重试"));
                    }
                });
                throw new BusinessException(503, "后台 OCR 队列已满，请稍后重试");
            }
            return;
        }
        BusinessException failure;
        try {
            failure = parseTransaction.execute(status -> parseWithinTransaction(userId, materialId, options, attempt, status));
        } catch (RuntimeException exception) {
            if (attempt.started) {
                try {
                    parseTransaction.executeWithoutResult(status -> {
                        StudyMaterial current = lockParseMaterial(userId, materialId);
                        if (attempt.id.equals(current.getParseAttemptId())
                                || java.util.Objects.equals(attempt.previousId, current.getParseAttemptId())) {
                            persistParseFailure(userId, current, attempt.id, exception);
                        }
                    });
                } catch (Exception recoveryFailure) {
                    log.error("解析失败状态保存未完成 materialId={}", materialId, recoveryFailure);
                    throw new BusinessException(500, "资料解析失败，失败状态保存未完成，请稍后重试");
                }
            }
            throw exception;
        }
        // 失败状态已经提交；抛错只影响接口响应，不再回滚状态。
        if (failure != null) throw failure;
    }

    private BusinessException parseWithinTransaction(Long userId, Long materialId, Options options,
            ParseAttempt attempt, TransactionStatus status) {
        StudyMaterial material = lockParseMaterial(userId, materialId);
        String sourceText = null;
        if (!StringUtils.hasText(material.getFileUrl())) {
            if (!"MANUAL".equals(material.getSourceType())) {
                throw new BusinessException("当前资料没有可重新解析的原始文件；导入资料请保留原始 context 分块");
            }
            // 不能拼接已有分段：重叠会被重复计算，且旧分段不一定保留完整原文。
            StudyMaterial original = getOne(new LambdaQueryWrapper<StudyMaterial>()
                    .select(StudyMaterial::getId, StudyMaterial::getSourceText)
                    .eq(StudyMaterial::getId, materialId)
                    .eq(StudyMaterial::getUserId, userId)
                    .last("limit 1"));
            sourceText = original == null ? null : original.getSourceText();
            if (!StringUtils.hasText(sourceText)) {
                throw new BusinessException("这份历史文本资料未保存完整原文，请用原文新建资料后再调整分块");
            }
        }

        attempt.previousId = material.getParseAttemptId();
        boolean wasSharedVector = material.getSharedVectorResourceId() != null;
        Object savepoint = status.createSavepoint();
        attempt.started = true;
        List<Long> previousSegmentIds;
        try {
            material.setParseStatus("PROCESSING");
            material.setParseAttemptId(attempt.id);
            if (!this.updateById(material)) throw new BusinessException(409, "资料状态已变化，请刷新后重试");
            ParsedContent parsedContent = sourceText == null ? parseFile(material, options)
                    : parseSnapshot(material, sourceText, options);
            applyChunkMetadata(material, parsedContent, options);
            if (sourceText != null && parsedContent.totalPages() != null) {
                material.setContentHash(pdfHash(sourceText));
            }
            previousSegmentIds = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .select(MaterialSegment::getId).eq(MaterialSegment::getMaterialId, materialId))
                    .stream().map(MaterialSegment::getId).toList();
            saveSegments(materialId, parsedContent.segments());
            material.setParseStatus("SUCCESS");
            material.setTotalPages(parsedContent.totalPages());
            material.setTotalCharacters(parsedContent.text().length());
            if (!this.updateById(material)) throw new BusinessException(409, "资料状态已变化，请刷新后重试");
            boolean cleared = this.update(new LambdaUpdateWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, userId)
                    .set(StudyMaterial::getParseErrorMessage, null)
                    .set(wasSharedVector, StudyMaterial::getSharedVectorResourceId, null));
            if (!cleared) throw new BusinessException(409, "资料状态已变化，请刷新后重试");
            material.setParseErrorMessage(null);
            if (wasSharedVector) {
                material.setSharedVectorResourceId(null);
            }
        } catch (Exception exception) {
            log.error("资料解析失败 materialId={} userId={}: {}", materialId, userId, exception.getMessage(), exception);
            // 回滚分段替换和临时元数据；资料行锁保留到失败标记提交，避免新任务被旧失败覆盖。
            status.rollbackToSavepoint(savepoint);
            status.releaseSavepoint(savepoint);
            persistParseFailure(userId, material, attempt.id, exception);
            return new BusinessException(exception instanceof BusinessException business ? business.getCode() : 500,
                    "资料解析失败: " + parseFailureMessage(exception));
        }
        status.releaseSavepoint(savepoint);
        if (!wasSharedVector) {
            autoPipelineHelper.cleanupSegmentVectorsAfterCommit(userId, materialId, previousSegmentIds);
        }
        autoPipelineHelper.dispatchAutoTasksAfterReady(userId, materialId);
        return null;
    }

    private StudyMaterial lockParseMaterial(Long userId, Long materialId) {
        StudyMaterial material = this.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial.class, info -> !info.getProperty().equals("sourceText"))
                .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, userId)
                .last("limit 1 for update"));
        if (material == null) throw new BusinessException(404, "资料不存在");
        return material;
    }

    private void persistParseFailure(Long userId, StudyMaterial material, String attemptId, Exception exception) {
        String reason = parseFailureMessage(exception);
        boolean saved = this.update(new LambdaUpdateWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, material.getId()).eq(StudyMaterial::getUserId, userId)
                .set(StudyMaterial::getParseStatus, "FAILED")
                .set(StudyMaterial::getParseAttemptId, attemptId)
                .set(StudyMaterial::getParseErrorMessage, reason));
        if (!saved) throw new BusinessException(409, "解析失败状态未能保存，请刷新后重试");
        material.setParseStatus("FAILED");
        material.setParseAttemptId(attemptId);
        material.setParseErrorMessage(reason);
    }

    private String parseFailureMessage(Exception exception) {
        String reason = exception instanceof BusinessException ? exception.getMessage()
                : "文件读取或分段保存失败，请检查文件后重试";
        if (!StringUtils.hasText(reason)) reason = "文件解析失败，请检查文件后重试";
        return reason.length() > 1000 ? reason.substring(0, 1000) : reason;
    }

    private static final class ParseAttempt {
        private final String id;
        private String previousId;
        private boolean started;

        private ParseAttempt(String id) { this.id = id; }
    }

    /**
     * 删除资料。
     *
     * <p>删除顺序是：校验资料归属、清理向量库、删除数据库分段、删除资料本身；
     * 上传的原始文件在事务提交后再删除，事务回滚时文件仍然保留。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMaterial(Long userId, Long materialId) {
        StudyMaterial material = lockParseMaterial(userId, materialId);
        // 共享公共资源向量归属全局命名空间，单用户删除个人副本时严禁删除共享向量。
        if (material.getSharedVectorResourceId() == null) {
            autoPipelineHelper.cleanupMaterialVectors(userId, materialId);
        }
        materialSegmentMapper.delete(Wrappers.<MaterialSegment>lambdaQuery()
                .eq(MaterialSegment::getMaterialId, material.getId()));
        this.removeById(material.getId());
        fileStorageHelper.deleteStoredFileAfterCommit(material.getFileUrl());
        new MaterialCoverFiles(fileStorageProperties).deleteAfterCommit(material.getCoverUrl());
    }

    /**
     * 查询当前用户拥有的资料。
     *
     * <p>所有按资料 ID 操作的入口都应先经过这个方法，避免越权访问。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @return 资料实体
     */
    private StudyMaterial getUserOwnedMaterial(Long userId, Long materialId) {
        StudyMaterial material = this.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }
        return material;
    }

    /**
     * 根据资料类型选择具体解析方式。
     *
     * @param material 资料实体
     * @return 解析出的全文、页数和分段
     */
    private ParsedContent parseFile(StudyMaterial material, Options options) {
        MaterialFileParser.OcrExtractor ocrExtractor =
                multimodalOcrService == null ? null : multimodalOcrService.forUser(material.getUserId());
        MaterialFileParser.ParsedFile parsed =
                MaterialFileParser.parse(Path.of(material.getFileUrl()), material.getMaterialType(), ocrExtractor);
        return buildParsedContentFromFile(parsed, options);
    }

    private ParsedContent buildParsedContentFromFile(MaterialFileParser.ParsedFile parsed, Options options) {
        List<ParsedSegment> segments = new ArrayList<>();
        for (MaterialFileParser.ParsedPage page : parsed.pages()) {
            if (StringUtils.hasText(page.text())) {
                segments.addAll(splitText(page.text(), page.pageNo(), options));
            }
        }
        return new ParsedContent(parsed.text(), parsed.totalPages(), segments);
    }

    private record AsyncOcrPlan(Path pdfPath, int totalPages, String title) {}

    private MaterialFileParser.PdfTextProbe probeScannedPdfForLocalOcr(Path pdfPath) {
        if (localPdfOcrService == null || !localPdfOcrService.isAvailable() || pdfPath == null || !Files.isRegularFile(pdfPath)) {
            return null;
        }
        MaterialFileParser.PdfTextProbe probe = MaterialFileParser.probePdfTextLayer(pdfPath);
        if (probe.totalPages() > 0 && !probe.hasTextLayer()) {
            return probe;
        }
        return null;
    }

    private AsyncOcrPlan tryPrepareAsyncPdfOcr(Long userId, Long materialId, String attemptId) {
        if (localPdfOcrService == null || !localPdfOcrService.isAvailable()) {
            return null;
        }
        StudyMaterial snapshot = getUserOwnedMaterial(userId, materialId);
        if (!"PDF".equalsIgnoreCase(snapshot.getMaterialType()) || !StringUtils.hasText(snapshot.getFileUrl())) {
            return null;
        }
        Path pdfPath = Path.of(snapshot.getFileUrl());
        MaterialFileParser.PdfTextProbe probe = probeScannedPdfForLocalOcr(pdfPath);
        if (probe == null) {
            return null;
        }
        parseTransaction.executeWithoutResult(status -> {
            StudyMaterial current = lockParseMaterial(userId, materialId);
            current.setParseStatus("PROCESSING");
            current.setParseAttemptId(attemptId);
            current.setTotalPages(probe.totalPages());
            current.setParseErrorMessage("检测到扫描版 PDF（无文字层），正在后台执行本地 OCR 识别并生成可搜索文字层…");
            if (!this.updateById(current)) {
                throw new BusinessException(409, "资料状态已变化，请刷新后重试");
            }
        });
        return new AsyncOcrPlan(pdfPath, probe.totalPages(), snapshot.getTitle());
    }

    private void dispatchMaterialOcrAfterCommit(
            Long userId,
            Long materialId,
            Path pdfPath,
            int totalPages,
            Options options,
            String attemptId,
            Long ocrTaskId
    ) {
        Runnable trigger = () -> {
            boolean submitted = localPdfOcrService.submitAsync(() ->
                    runAsyncMaterialPdfOcr(userId, materialId, pdfPath, totalPages, options, attemptId, ocrTaskId));
            if (!submitted) {
                String msg = "后台 OCR 队列已满，请稍后点击「解析资料」重试";
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, msg);
                failAsyncMaterialOcr(userId, materialId, attemptId, msg);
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

    void runAsyncMaterialPdfOcr(
            Long userId,
            Long materialId,
            Path pdfPath,
            int totalPages,
            Options options,
            String attemptId,
            Long ocrTaskId
    ) {
        try {
            autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "RUNNING", 1, "后台本地 OCR 正在逐页识别文字层…", null);
            LocalPdfOcrService.OcrExecutionResult result = localPdfOcrService.ocrPdfInPlace(
                    pdfPath,
                    totalPages,
                    (completed, total) -> {
                        int percent = total > 0 ? Math.min(99, (int) Math.round(completed * 100.0 / total)) : 0;
                        String progressMsg = String.format("后台本地 OCR 识别中：已完成 %d / %d 页（%d%%）…", completed, total, percent);
                        this.update(new LambdaUpdateWrapper<StudyMaterial>()
                                .eq(StudyMaterial::getId, materialId)
                                .eq(StudyMaterial::getUserId, userId)
                                .eq(StudyMaterial::getParseAttemptId, attemptId)
                                .eq(StudyMaterial::getParseStatus, "PROCESSING")
                                .set(StudyMaterial::getParseErrorMessage, progressMsg));
                        autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "RUNNING", percent, progressMsg, null);
                    }
            );
            if (!result.success() || result.parsedFile() == null) {
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, result.message());
                failAsyncMaterialOcr(userId, materialId, attemptId, result.message());
                return;
            }
            ParsedContent parsedContent = buildParsedContentFromFile(result.parsedFile(), options);
            if (parsedContent.segments().isEmpty()) {
                String msg = "本地 OCR 完成，但未生成有效文本分段";
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, msg);
                failAsyncMaterialOcr(userId, materialId, attemptId, msg);
                return;
            }

            Boolean committed = parseTransaction.execute(status -> {
                StudyMaterial current;
                try {
                    current = lockParseMaterial(userId, materialId);
                } catch (BusinessException notFound) {
                    return false;
                }
                if (!"PROCESSING".equals(current.getParseStatus()) || !attemptId.equals(current.getParseAttemptId())) {
                    return false;
                }
                boolean wasSharedVector = current.getSharedVectorResourceId() != null;
                List<Long> previousSegmentIds = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                                .select(MaterialSegment::getId).eq(MaterialSegment::getMaterialId, materialId))
                        .stream().map(MaterialSegment::getId).toList();
                applyChunkMetadata(current, parsedContent, options);
                saveSegments(materialId, parsedContent.segments());
                current.setParseStatus("SUCCESS");
                current.setTotalPages(parsedContent.totalPages());
                current.setTotalCharacters(parsedContent.text().length());
                if (!this.updateById(current)) {
                    throw new BusinessException(409, "资料状态已变化，请刷新后重试");
                }
                this.update(new LambdaUpdateWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getId, materialId)
                        .eq(StudyMaterial::getUserId, userId)
                        .set(StudyMaterial::getParseErrorMessage, null)
                        .set(wasSharedVector, StudyMaterial::getSharedVectorResourceId, null));
                if (!wasSharedVector) {
                    autoPipelineHelper.cleanupSegmentVectorsAfterCommit(userId, materialId, previousSegmentIds);
                }
                autoPipelineHelper.dispatchAutoTasksAfterReady(userId, materialId);
                return true;
            });
            if (Boolean.TRUE.equals(committed)) {
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "SUCCESS", 100, result.message(), null);
                log.info("用户扫描版 PDF 后台本地 OCR 完成并已触发自动任务 materialId={} userId={}", materialId, userId);
            } else {
                autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null,
                        "资料已删除或本次解析已失效，未写入 OCR 结果");
            }
        } catch (Exception ex) {
            log.error("用户扫描版 PDF 后台本地 OCR 失败 materialId={} userId={}: {}", materialId, userId, ex.getMessage(), ex);
            String errMsg = parseFailureMessage(ex);
            autoPipelineHelper.updateTrackedMaterialOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, errMsg);
            failAsyncMaterialOcr(userId, materialId, attemptId, errMsg);
        }
    }

    private void failAsyncMaterialOcr(Long userId, Long materialId, String attemptId, String reason) {
        try {
            parseTransaction.executeWithoutResult(status -> {
                StudyMaterial current;
                try {
                    current = lockParseMaterial(userId, materialId);
                } catch (BusinessException notFound) {
                    return;
                }
                if (!"PROCESSING".equals(current.getParseStatus()) || !attemptId.equals(current.getParseAttemptId())) {
                    return;
                }
                persistParseFailure(userId, current, attemptId, new BusinessException(500, reason));
            });
        } catch (Exception recoveryEx) {
            log.error("保存异步 OCR 失败状态异常 materialId={}: {}", materialId, recoveryEx.getMessage(), recoveryEx);
        }
    }

    @Override
    public int recoverInterruptedParseTasks() {
        return getBaseMapper().update(null, new LambdaUpdateWrapper<StudyMaterial>()
                .eq(StudyMaterial::getParseStatus, "PROCESSING")
                .set(StudyMaterial::getParseStatus, "FAILED")
                .set(StudyMaterial::getParseErrorMessage, "服务重启导致后台解析/OCR 中断，请点击「解析资料」重新执行"));
    }

    /**
     * 根据纯文本构建解析结果。
     *
     * @param text 原始文本
     * @param totalPages 总页数；没有页码概念时传 null
     * @return 解析结果
     */
    private ParsedContent buildParsedContent(String text, Integer totalPages, Options options) {
        String normalized = MaterialTextChunker.normalize(text);
        return new ParsedContent(normalized, totalPages, splitText(normalized, null, options));
    }

    private void applyChunkMetadata(StudyMaterial material, ParsedContent parsed, Options options) {
        if (parsed.segments().isEmpty()) {
            throw new BusinessException("解析结果为空，无法生成分段");
        }
        material.setChunkStrategy(MaterialTextChunker.STRATEGY);
        material.setChunkSize(options.chunkSize());
        material.setChunkOverlap(options.chunkOverlap());
        material.setContentHash(MaterialTextChunker.contentHash(parsed.text()));
    }

    private String normalizeChunkStrategy(String strategy) {
        return StringUtils.hasText(strategy) ? strategy : "UNKNOWN";
    }

    /**
     * 保存解析后的资料分段。
     *
     * <p>保存前会先删除旧分段，保证重新解析后数据库中只有最新版本的分段。</p>
     *
     * @param materialId 资料 ID
     * @param segments 解析出的分段列表
     */
    private void saveSegments(Long materialId, List<ParsedSegment> segments) {
        materialSegmentMapper.delete(Wrappers.<MaterialSegment>lambdaQuery()
                .eq(MaterialSegment::getMaterialId, materialId));

        int segmentNo = 1;
        for (ParsedSegment parsedSegment : segments) {
            MaterialSegment segment = new MaterialSegment();
            segment.setMaterialId(materialId);
            segment.setSegmentNo(segmentNo++);
            segment.setPageNo(parsedSegment.pageNo());
            segment.setSectionTitle(parsedSegment.sectionTitle());
            segment.setContentText(parsedSegment.contentText());
            segment.setTokenEstimate(Math.max(1, parsedSegment.contentText().length() / 4));
            segment.setEmbeddingStatus("PENDING");
            materialSegmentMapper.insert(segment);
        }
    }

    /**
     * 将长文本切分成多个资料片段。
     *
     * <p>切分策略会尽量识别章节标题，并在分段之间保留少量重叠内容，
     * 这样后续 AI 检索时更容易拿到完整上下文。</p>
     *
     * @param text 原始文本
     * @param pageNo 页码；非 PDF 或无页码时为 null
     * @return 分段列表
     */
    private List<ParsedSegment> splitText(String text, Integer pageNo, Options options) {
        return MaterialTextChunker.split(text, pageNo, options).stream()
                .map(chunk -> new ParsedSegment(chunk.contentText(), chunk.pageNo(), chunk.sectionTitle()))
                .toList();
    }

    /**
     * 规范化资料标题。
     *
     * @param title 原始标题
     * @param emptyMessage 标题为空时的错误提示
     * @return 去除首尾空白后的标题
     */
    private String normalizeTitle(String title, String emptyMessage) {
        if (!StringUtils.hasText(title)) {
            throw new BusinessException(emptyMessage);
        }
        String normalized = title.trim();
        if (normalized.length() > 200) {
            throw new BusinessException("标题长度不能超过200个字符");
        }
        return normalized;
    }

    /**
     * 整理标签：按逗号、顿号、分号、竖线或换行拆开，去掉空白和重复项，再用英文逗号连接。
     *
     * @param tags 原始标签字符串
     * @return 整理后的标签；没有有效标签时返回 null
     */
    private String normalizeTags(String tags) {
        if (!StringUtils.hasText(tags)) {
            return null;
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String tag : tags.split("[,，、;；|\\n]+")) {
            if (StringUtils.hasText(tag)) {
                values.add(tag.trim());
            }
        }
        return values.isEmpty() ? null : String.join(",", values);
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 文件解析后的完整结果。
     *
     * @param text 解析出的全文
     * @param totalPages 总页数；没有页码概念时为 null
     * @param segments 切分后的分段列表
     */
    private record ParsedContent(String text, Integer totalPages, List<ParsedSegment> segments) {
    }

    /**
     * 解析后的单个分段。
     *
     * @param contentText 分段正文
     * @param pageNo 页码
     * @param sectionTitle 分段标题
     */
    private record ParsedSegment(String contentText, Integer pageNo, String sectionTitle) {
    }

}
