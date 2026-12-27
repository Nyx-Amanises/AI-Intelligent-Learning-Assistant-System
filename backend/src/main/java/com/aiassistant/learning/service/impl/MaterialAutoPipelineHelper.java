package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.SharedVectorIndexSupport;
import com.aiassistant.learning.dto.ai.EmbeddingTaskRequest;
import com.aiassistant.learning.dto.ai.SummaryGenerateRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceVectorIndex;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiConfigService.ResolvedAiConfig;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.VectorStoreService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

/**
 * 资料就绪后流水线协作者：负责公共资源共享向量秒级绑定、自动摘要/向量任务派发与旧分段向量清理。
 */
final class MaterialAutoPipelineHelper {

    private static final Logger log = LoggerFactory.getLogger(MaterialAutoPipelineHelper.class);

    private final MaterialSegmentMapper materialSegmentMapper;
    private final VectorStoreService vectorStoreService;
    private final AiTaskService aiTaskService;
    private final AiConfigService aiConfigService;
    private final StudyResourceVectorIndexMapper sharedVectorIndexMapper;

    MaterialAutoPipelineHelper(
            MaterialSegmentMapper materialSegmentMapper,
            VectorStoreService vectorStoreService,
            AiTaskService aiTaskService,
            AiConfigService aiConfigService,
            StudyResourceVectorIndexMapper sharedVectorIndexMapper
    ) {
        this.materialSegmentMapper = materialSegmentMapper;
        this.vectorStoreService = vectorStoreService;
        this.aiTaskService = aiTaskService;
        this.aiConfigService = aiConfigService;
        this.sharedVectorIndexMapper = sharedVectorIndexMapper;
    }

    boolean tryBindExistingSharedVectors(Long userId, StudyMaterial material, int segmentCount) {
        Long resourceId = material.getSharedVectorResourceId();
        if (resourceId == null || sharedVectorIndexMapper == null || aiConfigService == null || segmentCount <= 0) {
            return false;
        }
        try {
            ResolvedAiConfig config = aiConfigService.getResolvedConfig(userId);
            if (!isEmbeddingServiceReady(config)) {
                return false;
            }
            String targetModel = config.defaultEmbeddingModel();
            String targetMode = Boolean.TRUE.equals(config.mockMode()) ? "MOCK" : "LIVE";
            StudyResourceVectorIndex sharedIndex = sharedVectorIndexMapper.selectById(resourceId);
            if (!SharedVectorIndexSupport.matches(sharedIndex, material, segmentCount, targetModel, targetMode)) {
                return false;
            }
            List<MaterialSegment> savedSegments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .select(MaterialSegment::getId, MaterialSegment::getMaterialId, MaterialSegment::getSegmentNo)
                    .eq(MaterialSegment::getMaterialId, material.getId())
                    .orderByAsc(MaterialSegment::getSegmentNo));
            if (savedSegments.size() != segmentCount) {
                return false;
            }
            LocalDateTime embeddedAt = sharedIndex.getVectorUpdatedAt() != null
                    ? sharedIndex.getVectorUpdatedAt()
                    : LocalDateTime.now();
            Long vectorKey = SharedVectorIndexSupport.vectorMaterialId(material);
            for (MaterialSegment segment : savedSegments) {
                materialSegmentMapper.update(null, new LambdaUpdateWrapper<MaterialSegment>()
                        .eq(MaterialSegment::getId, segment.getId())
                        .eq(MaterialSegment::getMaterialId, material.getId())
                        .set(MaterialSegment::getEmbeddingStatus, SharedVectorIndexSupport.STATUS_SUCCESS)
                        .set(MaterialSegment::getEmbeddingModel, sharedIndex.getEmbeddingModel())
                        .set(MaterialSegment::getEmbeddingMode, sharedIndex.getEmbeddingMode())
                        .set(MaterialSegment::getVectorId,
                                SharedVectorIndexSupport.sharedVectorIdLabel(vectorKey, segment.getSegmentNo()))
                        .set(MaterialSegment::getEmbeddedAt, embeddedAt));
            }
            log.info("公共资源 [{}] 命中共享向量索引，资料 [{}] 秒级复用 {} 个分段向量（0 次 Embedding 调用）",
                    resourceId, material.getId(), savedSegments.size());
            return true;
        } catch (Exception ex) {
            log.warn("公共资源 [{}] 复用共享向量索引检查失败，回退常规流程: {}", resourceId, ex.getMessage());
            return false;
        }
    }

    void dispatchAutoTasksAfterReady(Long userId, Long materialId) {
        dispatchAutoTasksAfterReady(userId, materialId, true, true);
    }

    void dispatchAutoTasksAfterReady(
            Long userId,
            Long materialId,
            boolean allowAutoSummary,
            boolean allowAutoEmbedding
    ) {
        if (aiTaskService == null || aiConfigService == null) {
            return;
        }
        try {
            ResolvedAiConfig config = aiConfigService.getResolvedConfig(userId);
            if (allowAutoSummary && config != null && config.isAutoSummary()) {
                try {
                    SummaryGenerateRequest summaryRequest = new SummaryGenerateRequest();
                    summaryRequest.setSummaryType("KEY_POINTS");
                    summaryRequest.setSaveAsNote(false);
                    summaryRequest.setTemperature(0.5);
                    aiTaskService.submitSummaryTask(userId, materialId, summaryRequest);
                    log.info("已为资料 [{}] 自动派发 AI 摘要生成任务", materialId);
                } catch (Exception ex) {
                    log.warn("资料 [{}] 自动生成摘要派发失败: {}", materialId, ex.getMessage());
                }
            }

            if (allowAutoEmbedding && config != null && config.isAutoEmbedding()) {
                if (isEmbeddingServiceReady(config)) {
                    try {
                        aiTaskService.submitEmbeddingTask(userId, materialId, new EmbeddingTaskRequest());
                        log.info("已为资料 [{}] 自动派发向量索引任务", materialId);
                    } catch (Exception ex) {
                        log.warn("资料 [{}] 自动向量化任务派发失败: {}", materialId, ex.getMessage());
                    }
                } else {
                    log.info("当前未配置有效向量模型或向量服务未就绪，自动跳过资料 [{}] 的向量化", materialId);
                }
            }
        } catch (Exception ex) {
            log.warn("资料 [{}] 自动化流水线执行异常: {}", materialId, ex.getMessage());
        }
    }

    void cleanupMaterialVectors(Long userId, Long materialId) {
        try {
            vectorStoreService.deleteMaterialSegments(userId, materialId);
        } catch (Exception exception) {
            log.warn("failed to cleanup vectors for material {}: {}", materialId, exception.getMessage());
        }
    }

    /** 只清除被替换的分段，避免提交释放行锁后误删另一任务刚生成的新向量。 */
    void cleanupSegmentVectorsAfterCommit(Long userId, Long materialId, List<Long> previousSegmentIds) {
        if (previousSegmentIds.isEmpty()) return;
        List<Long> ids = List.copyOf(previousSegmentIds);
        Runnable cleanup = () -> {
            try {
                vectorStoreService.deleteSegmentVectors(userId, materialId, ids, null);
            } catch (Exception exception) {
                log.warn("failed to cleanup replaced segment vectors for material {}: {}", materialId, exception.getMessage());
            }
        };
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

    Long createTrackedMaterialOcrTaskQuietly(Long userId, Long materialId, String title, Integer pageCount, String message) {
        if (aiTaskService == null) return null;
        try {
            return aiTaskService.createTrackedOcrTask(userId, "MATERIAL", materialId, title, pageCount, message);
        } catch (Exception ex) {
            log.debug("创建个人资料 OCR 任务中心记录失败 materialId={}: {}", materialId, ex.getMessage());
            return null;
        }
    }

    void updateTrackedMaterialOcrTaskQuietly(Long taskId, String status, Integer progressRate, String resultMsg, String errMsg) {
        if (aiTaskService == null || taskId == null) return;
        try {
            aiTaskService.updateTrackedOcrTask(taskId, status, progressRate, resultMsg, errMsg);
        } catch (Exception ex) {
            log.debug("更新个人资料 OCR 任务中心记录失败 taskId={}: {}", taskId, ex.getMessage());
        }
    }

    private boolean isEmbeddingServiceReady(ResolvedAiConfig config) {
        if (config == null || !Boolean.TRUE.equals(config.enabled())) {
            return false;
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return true;
        }
        return StringUtils.hasText(config.defaultEmbeddingModel())
                && (StringUtils.hasText(config.embeddingApiKey()) || StringUtils.hasText(config.apiKey()));
    }
}
