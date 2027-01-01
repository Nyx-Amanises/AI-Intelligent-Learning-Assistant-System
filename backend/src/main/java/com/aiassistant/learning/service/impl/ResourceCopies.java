package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_FAILED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_PENDING;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_PROCESSING;
import static com.aiassistant.learning.service.impl.ResourcePublication.isImportable;
import static com.aiassistant.learning.service.impl.ResourcePublication.truncate;
import static com.aiassistant.learning.service.impl.ResourcePublication.validatePublication;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.entity.StudyResourceUser;
import com.aiassistant.learning.mapper.StudyResourceUserMapper;
import com.aiassistant.learning.service.StudyMaterialService;
import java.util.Locale;
import java.util.Objects;

/** 管理用户个人资料副本。导入和 OCR 同步共用来源校验，保留用户已修改的内容。 */
final class ResourceCopies {
    private final StudyResourceUserMapper userResourceMapper;
    private final StudyMaterialService materialService;
    private final ResourceBookFiles files;

    ResourceCopies(StudyResourceUserMapper userResourceMapper, StudyMaterialService materialService,
                   ResourceBookFiles files) {
        this.userResourceMapper = userResourceMapper;
        this.materialService = materialService;
        this.files = files;
    }

    Long importPublishedMaterial(Long userId, StudyResource resource, boolean bookmark) {
        Long resourceId = resource.getId();
        if (!isImportable(resource)) {
            throw new BusinessException("该资源仅支持前往原站学习，不能导入");
        }
        String status = resource.getOcrStatus();
        boolean unfinished = "PDF".equals(resolveImportedMaterialType(resource))
                && (OCR_PENDING.equals(status) || OCR_PROCESSING.equals(status) || OCR_FAILED.equals(status));
        // 有文字层的教材也可由管理员重试 OCR。标题或简介可能已编辑，需要核对可读正文。
        ParsedFile readable = unfinished && resource.getContentText() != null
                && !ResourceBookFiles.isScannedPlaceholderText(resource, resource.getContentText()) ? files.readBookPdf(resource) : null;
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
                    ParsedFile pdf = readable != null ? readable : files.readBookPdf(resource);
                    if (pdf != null) refreshCopy(resource, existing, pdf);
                }
                return existing.getId();
            }
        }
        return createCopy(userId, resource, readable != null ? readable : files.readBookPdf(resource));
    }

    /** 锁定关联后重查版本，避免自动重建已删除或重新绑定的副本。 */
    void syncAfterOcr(StudyResource previous, StudyResource resource, StudyResourceUser recipient, ParsedFile pdf) {
        Long userId = recipient.getUserId();
        Long id = resource.getId();
        StudyResourceUser link = userResourceMapper.lockLink(userId, id);
        if (link == null || !Objects.equals(link.getMaterialId(), recipient.getMaterialId())) return;
        if (link.getMaterialId() == null) {
            if (Boolean.TRUE.equals(link.getBookmarked())) createCopy(userId, resource, pdf);
        } else {
            StudyMaterial existing = materialService.getById(link.getMaterialId());
            if (existing != null && userId.equals(existing.getUserId())
                    && Integer.valueOf(0).equals(existing.getDeleted())) refreshCopy(previous, existing, pdf);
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

    private static String resolveImportedMaterialType(StudyResource resource) {
        String documentUrl = resource == null ? null : resource.getDocumentUrl();
        if (documentUrl != null && documentUrl.trim().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            return "PDF";
        }
        return "TEXT";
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
}
