package com.aiassistant.learning.service.impl;

import lombok.extern.slf4j.Slf4j;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.SharedVectorIndexSupport;
import com.aiassistant.learning.config.QdrantProperties;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceVectorIndex;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiEmbeddingService;
import com.aiassistant.learning.service.TextEmbeddingService;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.vo.ai.EmbeddingTaskResultVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * 学习资料向量化服务实现类。
 *
 * <p>它会读取资料分段，调用 Embedding 模型生成向量，再写入向量库。</p>
 */
@Slf4j
@Service
public class AiEmbeddingServiceImpl implements AiEmbeddingService {

    /** 只有解析成功的资料才能向量化。 */
    private static final String PARSE_STATUS_SUCCESS = "SUCCESS";
    /** 分段已进入向量化队列。 */
    private static final String EMBEDDING_STATUS_QUEUED = "QUEUED";
    /** 分段向量化成功。 */
    private static final String EMBEDDING_STATUS_SUCCESS = "SUCCESS";
    /** 分段向量化失败。 */
    private static final String EMBEDDING_STATUS_FAILED = "FAILED";

    /** 学习资料 Mapper。 */
    private final StudyMaterialMapper studyMaterialMapper;
    /** 资料分段 Mapper。 */
    private final MaterialSegmentMapper materialSegmentMapper;
    /** AI 配置服务，用于解析默认 Embedding 模型。 */
    private final AiConfigService aiConfigService;
    /** 文本向量生成服务。 */
    private final TextEmbeddingService textEmbeddingService;
    /** 向量库服务。 */
    private final VectorStoreService vectorStoreService;
    /** Qdrant 配置。 */
    private final QdrantProperties qdrantProperties;
    /** 用于检查数据库字段是否已经迁移。 */
    private final DataSource dataSource;
    private final TransactionTemplate transactionTemplate;
    private final StudyResourceVectorIndexMapper sharedVectorIndexMapper;

    public AiEmbeddingServiceImpl(
            StudyMaterialMapper studyMaterialMapper,
            MaterialSegmentMapper materialSegmentMapper,
            AiConfigService aiConfigService,
            TextEmbeddingService textEmbeddingService,
            VectorStoreService vectorStoreService,
            QdrantProperties qdrantProperties,
            DataSource dataSource,
            PlatformTransactionManager transactionManager
    ) {
        this(studyMaterialMapper, materialSegmentMapper, aiConfigService, textEmbeddingService,
                vectorStoreService, qdrantProperties, dataSource, transactionManager, null);
    }

    @Autowired
    public AiEmbeddingServiceImpl(
            StudyMaterialMapper studyMaterialMapper,
            MaterialSegmentMapper materialSegmentMapper,
            AiConfigService aiConfigService,
            TextEmbeddingService textEmbeddingService,
            VectorStoreService vectorStoreService,
            QdrantProperties qdrantProperties,
            DataSource dataSource,
            PlatformTransactionManager transactionManager,
            @Autowired(required = false) StudyResourceVectorIndexMapper sharedVectorIndexMapper
    ) {
        this.studyMaterialMapper = studyMaterialMapper;
        this.materialSegmentMapper = materialSegmentMapper;
        this.aiConfigService = aiConfigService;
        this.textEmbeddingService = textEmbeddingService;
        this.vectorStoreService = vectorStoreService;
        this.qdrantProperties = qdrantProperties;
        this.dataSource = dataSource;
        this.sharedVectorIndexMapper = sharedVectorIndexMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 执行资料向量化。
     *
     * <p>采用“短事务准备(标 QUEUED 并释放行锁) -> 无事务调用 Embedding API 与 Qdrant 写入 -> 短事务核验 attemptId 并落库”
     * 的三段式架构，避免外部网络调用长时间占用数据库连接和资料行锁。</p>
     */
    @Override
    public EmbeddingTaskResultVO prepareMaterialEmbedding(
            Long userId,
            Long materialId,
            String modelName,
            Boolean forceRegenerate,
            Long taskId
    ) {
        EmbeddingAttempt attempt = new EmbeddingAttempt(userId, materialId, taskId);
        EmbeddingPlan plan = transactionTemplate.execute(status -> prepareEmbeddingPlan(
                attempt, modelName, forceRegenerate));
        if (plan == null) {
            throw new BusinessException(500, "向量化任务初始化失败");
        }
        if (plan.earlyResult() != null) {
            return plan.earlyResult();
        }
        if (plan.pendingSegments().isEmpty()) {
            return buildResult(plan.material(), plan.resolvedModel(), plan.allSegments(),
                    0, plan.skippedSegments(), 0);
        }

        // 阶段二：在事务外分批调用 Embedding API 并写入 Qdrant，期间不占用数据库连接与行锁。
        List<MaterialSegment> pendingSegments = plan.pendingSegments();
        boolean useSharedNamespace = plan.useSharedNamespace();
        Long sharedResourceId = plan.sharedResourceId();
        String resolvedModel = plan.resolvedModel();
        int batchSize = resolveBatchSize();
        boolean collectionChecked = false;
        boolean collectionRecreated = false;
        List<EmbeddedSegmentResult> embeddedResults = new ArrayList<>(pendingSegments.size());
        String finalEmbeddingModel = resolvedModel;
        String finalEmbeddingMode = plan.targetMode();

        try {
            for (int start = 0; start < pendingSegments.size(); start += batchSize) {
                int end = Math.min(start + batchSize, pendingSegments.size());
                List<MaterialSegment> batch = pendingSegments.subList(start, end);
                List<String> texts = batch.stream()
                        .map(MaterialSegment::getContentText)
                        .toList();

                TextEmbeddingService.EmbeddingBatchResult embeddingBatch =
                        textEmbeddingService.embedTexts(texts, resolvedModel);
                List<List<Double>> vectors = embeddingBatch.vectors();
                if (vectors.size() != batch.size()) {
                    throw new BusinessException("Embedding 向量数量与资料分段数量不一致");
                }
                if (!collectionChecked && !vectors.isEmpty() && vectors.get(0) != null && !vectors.get(0).isEmpty()) {
                    collectionChecked = true;
                    collectionRecreated = vectorStoreService.ensureCollectionCompatible(vectors.get(0).size());
                }
                finalEmbeddingModel = embeddingBatch.modelName();
                finalEmbeddingMode = embeddingBatch.mock() ? "MOCK" : "LIVE";

                List<VectorStoreService.MaterialSegmentVector> vectorBatch = new ArrayList<>(batch.size());
                for (int index = 0; index < batch.size(); index++) {
                    MaterialSegment segment = batch.get(index);
                    Long targetUserId = useSharedNamespace ? SharedVectorIndexSupport.SHARED_NAMESPACE_USER_ID : userId;
                    Long targetMaterialId = useSharedNamespace ? sharedResourceId : materialId;
                    String pointId = useSharedNamespace
                            ? SharedVectorIndexSupport.sharedPointId(sharedResourceId, segment.getSegmentNo())
                            : null;
                    vectorBatch.add(new VectorStoreService.MaterialSegmentVector(
                            segment.getId(),
                            targetUserId,
                            targetMaterialId,
                            segment.getSegmentNo(),
                            segment.getPageNo(),
                            segment.getSectionTitle(),
                            segment.getContentText(),
                            segment.getKeywords(),
                            embeddingBatch.modelName(),
                            attempt.id,
                            vectors.get(index),
                            pointId
                    ));
                }

                vectorStoreService.upsertMaterialSegments(vectorBatch);

                LocalDateTime embeddedAt = LocalDateTime.now();
                for (MaterialSegment segment : batch) {
                    String vectorId = useSharedNamespace
                            ? SharedVectorIndexSupport.sharedVectorIdLabel(sharedResourceId, segment.getSegmentNo())
                            : String.valueOf(segment.getId());
                    embeddedResults.add(new EmbeddedSegmentResult(
                            segment,
                            embeddingBatch.modelName(),
                            finalEmbeddingMode,
                            vectorId,
                            embeddedAt
                    ));
                }
            }
        } catch (RuntimeException exception) {
            log.error("资料向量化失败 taskId={} model={}: {}", taskId, resolvedModel, exception.getMessage(), exception);
            throw compensateAfterEmbeddingFailure(attempt, exception, false);
        }

        // 阶段三：短事务核验 attemptId 并原子写回成功状态。
        final boolean recreated = collectionRecreated;
        final String committedModel = finalEmbeddingModel;
        final String committedMode = finalEmbeddingMode;
        try {
            return transactionTemplate.execute(status -> commitEmbeddingSuccess(
                    attempt, plan, embeddedResults, recreated, committedModel, committedMode));
        } catch (RuntimeException exception) {
            log.error("向量化结果落库失败 taskId={} attemptId={}: {}", taskId, attempt.id, exception.getMessage(), exception);
            throw compensateAfterEmbeddingFailure(attempt, exception, true);
        }
    }

    private EmbeddingPlan prepareEmbeddingPlan(EmbeddingAttempt attempt, String modelName, Boolean forceRegenerate) {
        Long userId = attempt.userId;
        Long materialId = attempt.materialId;
        Long taskId = attempt.taskId;
        StudyMaterial material = lockOwnedMaterial(userId, materialId);
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }
        if (!PARSE_STATUS_SUCCESS.equalsIgnoreCase(material.getParseStatus())) {
            throw new BusinessException("资料解析尚未完成");
        }

        List<MaterialSegment> segments = materialSegmentMapper.selectList(segmentQuery(materialId));
        if (segments.isEmpty()) {
            throw new BusinessException("当前资料还没有可用于向量化的分段内容");
        }
        ensureEmbeddingColumnsReady();

        String resolvedModel = resolveEmbeddingModel(modelName);
        attempt.modelName = resolvedModel;
        String targetMode = Boolean.TRUE.equals(aiConfigService.getResolvedConfig().mockMode()) ? "MOCK" : "LIVE";
        boolean force = Boolean.TRUE.equals(forceRegenerate);
        Long sharedResourceId = material.getSharedVectorResourceId();
        boolean useSharedNamespace = sharedResourceId != null && sharedVectorIndexMapper != null;
        if (useSharedNamespace) {
            attempt.sharedResourceId = sharedResourceId;
            StudyResourceVectorIndex existingShared = sharedVectorIndexMapper.selectById(sharedResourceId);
            if (!force && SharedVectorIndexSupport.matches(existingShared, material, segments.size(), resolvedModel, targetMode)) {
                LocalDateTime reusedAt = existingShared.getVectorUpdatedAt() != null
                        ? existingShared.getVectorUpdatedAt()
                        : LocalDateTime.now();
                for (MaterialSegment segment : segments) {
                    segment.setEmbeddingStatus(EMBEDDING_STATUS_SUCCESS);
                    segment.setEmbeddingModel(existingShared.getEmbeddingModel());
                    segment.setEmbeddingMode(existingShared.getEmbeddingMode());
                    segment.setEmbeddingTaskId(taskId);
                    segment.setEmbeddingAttemptId(attempt.id);
                    segment.setVectorId(SharedVectorIndexSupport.sharedVectorIdLabel(sharedResourceId, segment.getSegmentNo()));
                    segment.setEmbeddedAt(reusedAt);
                    persistIndexState(segment, null);
                }
                log.info("任务 [{}] 命中公共资源 [{}] 共享向量索引，直接复用 {} 个分段向量（跳过重复 Embedding）",
                        taskId, sharedResourceId, segments.size());
                EmbeddingTaskResultVO reused = EmbeddingTaskResultVO.builder()
                        .materialId(material.getId())
                        .materialTitle(material.getTitle())
                        .modelName(existingShared.getEmbeddingModel())
                        .embeddingMode(existingShared.getEmbeddingMode())
                        .totalSegments(segments.size())
                        .queuedSegments(0)
                        .skippedSegments(segments.size())
                        .storedSegments(0)
                        .collectionName(qdrantProperties.getCollectionName())
                        .vectorStoreReady(Boolean.TRUE)
                        .createdAt(LocalDateTime.now())
                        .build();
                return new EmbeddingPlan(material, segments, List.of(), segments.size(), resolvedModel, targetMode,
                        useSharedNamespace, sharedResourceId, reused);
            }
        }

        int skippedSegments = 0;
        List<MaterialSegment> pendingSegments = attempt.pending;
        for (MaterialSegment segment : segments) {
            boolean alreadyEmbedded = EMBEDDING_STATUS_SUCCESS.equalsIgnoreCase(segment.getEmbeddingStatus())
                    && StringUtils.hasText(segment.getVectorId())
                    && resolvedModel.equals(segment.getEmbeddingModel())
                    && targetMode.equals(segment.getEmbeddingMode());
            if (alreadyEmbedded && !force) {
                skippedSegments++;
                continue;
            }
            attempt.before.put(segment.getId(), SegmentState.from(segment));
            pendingSegments.add(segment);
        }

        attempt.started = true;
        for (MaterialSegment segment : pendingSegments) {
            segment.setEmbeddingStatus(EMBEDDING_STATUS_QUEUED);
            segment.setEmbeddingModel(resolvedModel);
            segment.setEmbeddingMode("UNKNOWN");
            segment.setEmbeddingTaskId(taskId);
            segment.setEmbeddingAttemptId(attempt.id);
            segment.setVectorId(null);
            segment.setEmbeddedAt(null);
            persistIndexState(segment, null);
        }

        return new EmbeddingPlan(material, segments, pendingSegments, skippedSegments, resolvedModel, targetMode,
                useSharedNamespace, sharedResourceId, null);
    }

    private EmbeddingTaskResultVO commitEmbeddingSuccess(
            EmbeddingAttempt attempt,
            EmbeddingPlan plan,
            List<EmbeddedSegmentResult> embeddedResults,
            boolean collectionRecreated,
            String finalEmbeddingModel,
            String finalEmbeddingMode
    ) {
        StudyMaterial currentMaterial = lockOwnedMaterial(attempt.userId, attempt.materialId);
        if (currentMaterial == null) {
            throw new BusinessException(409, "资料已被删除，本次向量化结果未保存");
        }
        if (!PARSE_STATUS_SUCCESS.equalsIgnoreCase(currentMaterial.getParseStatus())) {
            throw new BusinessException(409, "资料正在重新解析或状态已变化，本次向量化结果未保存");
        }
        if (collectionRecreated) {
            invalidateStaleIndexesAfterCollectionRebuild(attempt.materialId);
        }

        int storedSegments = 0;
        for (EmbeddedSegmentResult item : embeddedResults) {
            MaterialSegment segment = item.segment();
            segment.setEmbeddingStatus(EMBEDDING_STATUS_SUCCESS);
            segment.setEmbeddingModel(item.embeddingModel());
            segment.setEmbeddingMode(item.embeddingMode());
            segment.setEmbeddingTaskId(attempt.taskId);
            segment.setEmbeddingAttemptId(attempt.id);
            segment.setVectorId(item.vectorId());
            segment.setEmbeddedAt(item.embeddedAt());
            // 带 attemptId 乐观锁：若并发发起了更新的向量化/重新解析任务，则拒绝覆盖。
            persistIndexState(segment, attempt.id);
            storedSegments++;
        }

        if (plan.useSharedNamespace() && !embeddedResults.isEmpty()) {
            upsertSharedVectorIndexMetadata(currentMaterial, plan.sharedResourceId(), plan.allSegments().size(),
                    finalEmbeddingModel, finalEmbeddingMode);
        }

        return buildResult(currentMaterial, plan.resolvedModel(), plan.allSegments(),
                plan.pendingSegments().size(), plan.skippedSegments(), storedSegments);
    }

    private EmbeddingTaskResultVO buildResult(
            StudyMaterial material,
            String resolvedModel,
            List<MaterialSegment> segments,
            int queuedSegments,
            int skippedSegments,
            int storedSegments
    ) {
        return EmbeddingTaskResultVO.builder()
                .materialId(material.getId())
                .materialTitle(material.getTitle())
                .modelName(resolvedModel)
                .embeddingMode(resolveResultMode(segments))
                .totalSegments(segments.size())
                .queuedSegments(queuedSegments)
                .skippedSegments(skippedSegments)
                .storedSegments(storedSegments)
                .collectionName(qdrantProperties.getCollectionName())
                .vectorStoreReady(Boolean.TRUE)
                .createdAt(LocalDateTime.now())
                .build();
    }

    private record EmbeddingPlan(
            StudyMaterial material,
            List<MaterialSegment> allSegments,
            List<MaterialSegment> pendingSegments,
            int skippedSegments,
            String resolvedModel,
            String targetMode,
            boolean useSharedNamespace,
            Long sharedResourceId,
            EmbeddingTaskResultVO earlyResult
    ) {}

    private record EmbeddedSegmentResult(
            MaterialSegment segment,
            String embeddingModel,
            String embeddingMode,
            String vectorId,
            LocalDateTime embeddedAt
    ) {}

    private String resolveResultMode(List<MaterialSegment> segments) {
        List<String> modes = segments.stream().map(MaterialSegment::getEmbeddingMode).distinct().toList();
        if (modes.size() == 1 && ("MOCK".equals(modes.get(0)) || "LIVE".equals(modes.get(0)))) {
            return modes.get(0);
        }
        return modes.stream().anyMatch(mode -> mode == null || "UNKNOWN".equals(mode)) ? "UNKNOWN" : "MIXED";
    }

    /**
     * 一次执行整体失败时，已写入批次和未开始批次都失效，保留本次跳过的旧索引。
     */
    private void markPendingSegmentsFailed(List<MaterialSegment> pendingSegments, EmbeddingAttempt attempt) {
        for (MaterialSegment segment : pendingSegments) {
            segment.setEmbeddingStatus(EMBEDDING_STATUS_FAILED);
            segment.setEmbeddingModel(attempt.modelName);
            segment.setEmbeddingMode("UNKNOWN");
            segment.setEmbeddingTaskId(attempt.taskId);
            segment.setEmbeddingAttemptId(attempt.id);
            segment.setVectorId(null);
            segment.setEmbeddedAt(null);
            persistIndexState(segment, null);
        }
    }

    private void persistIndexState(MaterialSegment segment, String expectedAttemptId) {
        LambdaUpdateWrapper<MaterialSegment> update = new LambdaUpdateWrapper<MaterialSegment>()
                .eq(MaterialSegment::getId, segment.getId())
                .eq(MaterialSegment::getMaterialId, segment.getMaterialId())
                .eq(expectedAttemptId != null, MaterialSegment::getEmbeddingAttemptId, expectedAttemptId)
                .set(MaterialSegment::getEmbeddingStatus, segment.getEmbeddingStatus())
                .set(MaterialSegment::getEmbeddingModel, segment.getEmbeddingModel())
                .set(MaterialSegment::getEmbeddingMode, segment.getEmbeddingMode())
                .set(MaterialSegment::getEmbeddingTaskId, segment.getEmbeddingTaskId())
                .set(MaterialSegment::getEmbeddingAttemptId, segment.getEmbeddingAttemptId())
                .set(MaterialSegment::getVectorId, segment.getVectorId())
                .set(MaterialSegment::getEmbeddedAt, segment.getEmbeddedAt());
        int updated = materialSegmentMapper.update(null, update);
        if (updated != 1) throw new BusinessException(409, "资料分段已变化，请刷新后重试向量化");
    }

    private RuntimeException compensateAfterEmbeddingFailure(
            EmbeddingAttempt attempt,
            RuntimeException original,
            boolean commitStageFailure
    ) {
        try {
            return transactionTemplate.execute(status -> {
                StudyMaterial material = lockOwnedMaterial(attempt.userId, attempt.materialId);
                List<MaterialSegment> eligible = material == null ? List.of()
                        : materialSegmentMapper.selectList(segmentQuery(attempt.materialId)
                                .in(MaterialSegment::getId, attempt.before.keySet())).stream()
                        .filter(segment -> attempt.before.containsKey(segment.getId()))
                        .filter(segment -> attempt.id.equals(segment.getEmbeddingAttemptId())
                                || attempt.before.get(segment.getId()).equals(SegmentState.from(segment)))
                        .toList();
                // 仅清理本次尝试仍拥有所有权的分段向量，避免并发新任务已被覆盖时误删新向量。
                String warning = cleanupVectors(attempt, eligible.stream().map(MaterialSegment::getId).toList(), null);
                // 若分段被并发重新解析或删除，按 attemptId 精准清理本次遗留的孤儿向量，不影响新尝试。
                List<Long> ineligibleIds = attempt.pending.stream()
                        .map(MaterialSegment::getId)
                        .filter(id -> eligible.stream().noneMatch(e -> id.equals(e.getId())))
                        .toList();
                String orphanWarning = cleanupVectors(attempt, ineligibleIds, attempt.id);
                markPendingSegmentsFailed(eligible, attempt);
                String prefix = commitStageFailure ? "数据库提交未完成，请重试向量化" : null;
                return processingFailure(original, joinWarnings(prefix, warning, orphanWarning));
            });
        } catch (RuntimeException compensationError) {
            log.error("向量化失败状态补偿未完成 attemptId={}", attempt.id, compensationError);
            String warning = cleanupVectors(attempt, attempt.pending.stream().map(MaterialSegment::getId).toList(), attempt.id);
            return processingFailure(original, joinWarnings("失败状态保存未完成，请重试向量化；不能确认索引已清理", warning));
        }
    }

    private StudyMaterial lockOwnedMaterial(Long userId, Long materialId) {
        return studyMaterialMapper.selectOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, userId)
                .last("limit 1 for update"));
    }

    private LambdaQueryWrapper<MaterialSegment> segmentQuery(Long materialId) {
        return new LambdaQueryWrapper<MaterialSegment>()
                .select(MaterialSegment::getId, MaterialSegment::getMaterialId, MaterialSegment::getSegmentNo,
                        MaterialSegment::getPageNo, MaterialSegment::getSectionTitle, MaterialSegment::getContentText,
                        MaterialSegment::getKeywords, MaterialSegment::getEmbeddingStatus, MaterialSegment::getEmbeddingModel,
                        MaterialSegment::getEmbeddingMode, MaterialSegment::getVectorId, MaterialSegment::getEmbeddedAt,
                        MaterialSegment::getEmbeddingTaskId, MaterialSegment::getEmbeddingAttemptId)
                .eq(MaterialSegment::getMaterialId, materialId).orderByAsc(MaterialSegment::getSegmentNo);
    }

    private void invalidateStaleIndexesAfterCollectionRebuild(Long currentMaterialId) {
        log.warn("Qdrant 集合已按新向量维度重建，正在将历史旧维度向量索引状态重置为待重建（保留当前资料 materialId={}）",
                currentMaterialId);
        materialSegmentMapper.update(null, new LambdaUpdateWrapper<MaterialSegment>()
                .ne(MaterialSegment::getMaterialId, currentMaterialId)
                .eq(MaterialSegment::getEmbeddingStatus, EMBEDDING_STATUS_SUCCESS)
                .set(MaterialSegment::getEmbeddingStatus, "PENDING")
                .set(MaterialSegment::getVectorId, null)
                .set(MaterialSegment::getEmbeddedAt, null));
        if (sharedVectorIndexMapper != null) {
            sharedVectorIndexMapper.update(null, new LambdaUpdateWrapper<StudyResourceVectorIndex>()
                    .eq(StudyResourceVectorIndex::getEmbeddingStatus, EMBEDDING_STATUS_SUCCESS)
                    .set(StudyResourceVectorIndex::getEmbeddingStatus, "STALE")
                    .set(StudyResourceVectorIndex::getUpdatedAt, LocalDateTime.now()));
        }
    }

    private void upsertSharedVectorIndexMetadata(
            StudyMaterial material,
            Long resourceId,
            int segmentCount,
            String embeddingModel,
            String embeddingMode
    ) {
        if (sharedVectorIndexMapper == null || resourceId == null || !StringUtils.hasText(material.getContentHash())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        StudyResourceVectorIndex existing = sharedVectorIndexMapper.selectById(resourceId);
        StudyResourceVectorIndex record = existing == null ? new StudyResourceVectorIndex() : existing;
        record.setResourceId(resourceId);
        record.setContentHash(material.getContentHash());
        record.setChunkStrategy(StringUtils.hasText(material.getChunkStrategy()) ? material.getChunkStrategy() : "CHAR_WINDOW_V2");
        record.setChunkSize(material.getChunkSize() == null ? 900 : material.getChunkSize());
        record.setChunkOverlap(material.getChunkOverlap() == null ? 120 : material.getChunkOverlap());
        record.setSegmentCount(segmentCount);
        record.setEmbeddingModel(embeddingModel);
        record.setEmbeddingMode(embeddingMode);
        record.setEmbeddingStatus(EMBEDDING_STATUS_SUCCESS);
        record.setVectorUpdatedAt(now);
        record.setUpdatedAt(now);
        if (existing == null) {
            record.setCreatedAt(now);
            sharedVectorIndexMapper.insert(record);
        } else {
            sharedVectorIndexMapper.updateById(record);
        }
    }

    private String cleanupVectors(EmbeddingAttempt attempt, List<Long> ids, String onlyAttemptId) {
        if (ids.isEmpty()) return null;
        if (attempt.sharedResourceId != null) {
            // 共享公共向量由全局命名空间持有，单次尝试失败时不可按私有 ID 误删共享空间中的既有向量。
            return null;
        }
        try {
            vectorStoreService.deleteSegmentVectors(attempt.userId, attempt.materialId, ids, onlyAttemptId);
            return null;
        } catch (RuntimeException exception) {
            log.error("向量化补偿清理失败 attemptId={} segmentIds={}", attempt.id, ids, exception);
            return "向量清理未完成，可能残留部分索引，请重试向量化";
        }
    }

    private RuntimeException processingFailure(RuntimeException original, String warning) {
        if (!StringUtils.hasText(warning)) return original;
        BusinessException failure = new BusinessException(500,
                Objects.toString(original.getMessage(), "资料向量化失败") + "；" + warning);
        failure.initCause(original);
        return failure;
    }

    private String joinWarnings(String... warnings) {
        return java.util.Arrays.stream(warnings).filter(StringUtils::hasText).distinct()
                .collect(java.util.stream.Collectors.joining("；"));
    }

    private static class EmbeddingAttempt {
        private final String id = UUID.randomUUID().toString();
        private final Long userId;
        private final Long materialId;
        private final Long taskId;
        private final List<MaterialSegment> pending = new ArrayList<>();
        private final Map<Long, SegmentState> before = new LinkedHashMap<>();
        private String modelName;
        private Long sharedResourceId;
        private boolean started;
        private RuntimeException failure;

        private EmbeddingAttempt(Long userId, Long materialId, Long taskId) {
            this.userId = userId;
            this.materialId = materialId;
            this.taskId = taskId;
        }
    }

    private record SegmentState(String status, String model, String mode, Long taskId,
            String attemptId, String vectorId, LocalDateTime embeddedAt) {
        private static SegmentState from(MaterialSegment segment) {
            return new SegmentState(segment.getEmbeddingStatus(), segment.getEmbeddingModel(), segment.getEmbeddingMode(),
                    segment.getEmbeddingTaskId(), segment.getEmbeddingAttemptId(), segment.getVectorId(), segment.getEmbeddedAt());
        }
    }

    /**
     * 解析本次要使用的 Embedding 模型名称。
     */
    private String resolveEmbeddingModel(String modelName) {
        if (StringUtils.hasText(modelName)) {
            return modelName.trim();
        }
        String defaultEmbeddingModel = aiConfigService.getResolvedConfig().defaultEmbeddingModel();
        if (!StringUtils.hasText(defaultEmbeddingModel)) {
            throw new BusinessException("未配置默认 Embedding 模型");
        }
        return defaultEmbeddingModel.trim();
    }

    /**
     * 获取写入向量库时的批量大小。
     */
    private int resolveBatchSize() {
        Integer batchSize = qdrantProperties.getUpsertBatchSize();
        return batchSize == null || batchSize <= 0 ? 16 : batchSize;
    }

    /**
     * 向量化依赖新增字段，这里提前检查数据库迁移是否已经执行。
     */
    private void ensureEmbeddingColumnsReady() {
        try (java.sql.Connection connection = dataSource.getConnection()) {
            java.sql.DatabaseMetaData metaData = connection.getMetaData();
            String catalog = connection.getCatalog();
            if ((columnExists(metaData, catalog, "material_segment", "embedding_model")
                    || columnExists(metaData, catalog, "MATERIAL_SEGMENT", "EMBEDDING_MODEL"))
                    && (columnExists(metaData, catalog, "material_segment", "embedding_mode")
                    || columnExists(metaData, catalog, "MATERIAL_SEGMENT", "EMBEDDING_MODE"))
                    && (columnExists(metaData, catalog, "material_segment", "embedding_attempt_id")
                    || columnExists(metaData, catalog, "MATERIAL_SEGMENT", "EMBEDDING_ATTEMPT_ID"))) {
                return;
            }
        } catch (java.sql.SQLException exception) {
            throw new BusinessException(500, "检查 material_segment 表结构失败: " + exception.getMessage());
        }
        throw new BusinessException(
                "Embedding 相关字段尚未就绪，请先完成数据库迁移 V17"
        );
    }

    /**
     * 判断指定表字段是否存在。
     */
    private boolean columnExists(
            java.sql.DatabaseMetaData metaData,
            String catalog,
            String tableName,
            String columnName
    ) throws java.sql.SQLException {
        try (java.sql.ResultSet resultSet = metaData.getColumns(catalog, null, tableName, columnName)) {
            return resultSet.next();
        }
    }
}
