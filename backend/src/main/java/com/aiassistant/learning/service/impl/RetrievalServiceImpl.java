package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.SharedVectorIndexSupport;
import com.aiassistant.learning.config.QdrantProperties;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.TextEmbeddingService;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * RAG 检索服务实现。
 *
 * <p>整体流程是：校验资料归属 -> 将查询文本转成向量 -> 从 Qdrant 召回候选分段 -> 用关键词匹配做一次轻量重排序。
 * 向量链路任何一环不可用时，降级为数据库文本检索，并在结果中标明降级原因。</p>
 */
@Service
public class RetrievalServiceImpl implements RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalServiceImpl.class);

    /** 召回候选数量相对最终返回数量的放大倍数，候选多一些，后面重排序才有空间。 */
    private static final int OVERSAMPLE_FACTOR = 3;
    /** 最小候选数量，避免用户只要 1 条时召回池过小。 */
    private static final int MIN_OVERSAMPLE_LIMIT = 12;
    /** Okapi BM25 词频饱和参数 k1。 */
    private static final double BM25_K1 = 1.5D;
    /** Okapi BM25 文档长度归一化参数 b。 */
    private static final double BM25_B = 0.75D;
    /** 倒数排名融合（RRF）平滑常数 k。 */
    private static final double RRF_K = 60D;
    /** 跨资料全库检索时最多覆盖的资料数量，防止单次全库扫描过大。 */
    private static final int MAX_CROSS_MATERIALS = 30;

    /** 学习资料服务，用于校验资料是否属于当前用户。 */
    private final StudyMaterialService studyMaterialService;
    private final MaterialSegmentMapper materialSegmentMapper;
    /** 文本向量化服务，用于把用户问题转换成 embedding。 */
    private final TextEmbeddingService textEmbeddingService;
    /** 向量数据库服务，用于在 Qdrant 中检索资料分段。 */
    private final VectorStoreService vectorStoreService;
    /** Qdrant 配置项，包含是否启用和默认检索数量。 */
    private final QdrantProperties qdrantProperties;

    public RetrievalServiceImpl(
            StudyMaterialService studyMaterialService,
            MaterialSegmentMapper materialSegmentMapper,
            TextEmbeddingService textEmbeddingService,
            VectorStoreService vectorStoreService,
            QdrantProperties qdrantProperties
    ) {
        this.studyMaterialService = studyMaterialService;
        this.materialSegmentMapper = materialSegmentMapper;
        this.textEmbeddingService = textEmbeddingService;
        this.vectorStoreService = vectorStoreService;
        this.qdrantProperties = qdrantProperties;
    }

    /**
     * 检索指定资料中与问题最相关的分段。
     *
     * <p>优先走向量检索；以下情况降级为数据库文本检索，并在结果里写明原因：
     * 向量库未启用、向量模型调用失败、向量库查询失败、资料在向量库中没有向量（尚未建立索引）。</p>
     */
    @Override
    public RetrievalResult retrieve(Long userId, Long materialId, String queryText, Integer limit) {
        return retrieve(userId, materialId, queryText, limit, STRATEGY_VECTOR_RERANK);
    }

    @Override
    public RetrievalResult retrieve(Long userId, Long materialId, String queryText, Integer limit, String strategy) {
        if (!StringUtils.hasText(queryText)) {
            throw new BusinessException("检索语句不能为空");
        }
        String resolvedStrategy = resolveStrategy(strategy);

        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }

        int resolvedLimit = resolveLimit(limit);
        if (STRATEGY_TEXT.equals(resolvedStrategy)) {
            return retrieveText(material, queryText, resolvedLimit, false, null);
        }
        if (!isQdrantReady()) {
            return degradeToText(material, queryText, resolvedLimit, "向量检索服务未启用", null);
        }

        // 先查分块状态。未建好索引的资料无需调用向量模型，也不能把原因归为服务失败。
        List<MaterialSegment> indexedSegments = loadIndexMetadata(List.of(materialId));
        String unavailable = indexUnavailableReason(indexedSegments, 1);
        if (unavailable != null) {
            return degradeToText(material, queryText, resolvedLimit, unavailable, null);
        }

        TextEmbeddingService.EmbeddingBatchResult embedding;
        List<Double> queryVector;
        try {
            embedding = textEmbeddingService.embedTexts(List.of(queryText.trim()), null);
            queryVector = embedding.vectors().stream()
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("未生成检索向量"));
        } catch (RuntimeException exception) {
            return degradeToText(material, queryText, resolvedLimit, "向量模型调用失败", exception);
        }

        String invalidIndexReason = validateIndex(indexedSegments, embedding);
        if (invalidIndexReason != null) {
            return degradeAfterEmbedding(material, queryText, resolvedLimit, invalidIndexReason, embedding);
        }

        // 先多召回一些候选，再用本地规则重排，能提升关键词型问题的命中率。
        int candidateLimit = STRATEGY_VECTOR_ONLY.equals(resolvedStrategy)
                ? resolvedLimit : Math.max(resolvedLimit * OVERSAMPLE_FACTOR, MIN_OVERSAMPLE_LIMIT);
        List<RetrievedSegment> candidates;
        Long sharedResourceId = SharedVectorIndexSupport.vectorMaterialId(material);
        try {
            if (sharedResourceId != null) {
                List<RetrievedSegment> sharedCandidates = vectorStoreService.searchMaterialSegments(
                        SharedVectorIndexSupport.SHARED_NAMESPACE_USER_ID,
                        sharedResourceId,
                        queryVector,
                        candidateLimit
                );
                candidates = remapSharedCandidatesToLocalSegments(sharedCandidates, indexedSegments, materialId);
            } else {
                candidates = vectorStoreService.searchMaterialSegments(userId, materialId, queryVector, candidateLimit);
            }
        } catch (RuntimeException exception) {
            return degradeAfterEmbedding(material, queryText, resolvedLimit, "向量数据库查询失败", embedding);
        }
        if (candidates.isEmpty()) {
            return degradeAfterEmbedding(material, queryText, resolvedLimit, "向量索引未返回可用片段", embedding);
        }
        Set<Long> currentSegmentIds = indexedSegments.stream().map(MaterialSegment::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (candidates.stream().anyMatch(candidate -> !currentSegmentIds.contains(candidate.segmentId()))) {
            return degradeAfterEmbedding(material, queryText, resolvedLimit,
                    "向量索引仍包含旧分块，请重新生成向量索引", embedding);
        }
        List<RetrievalHit> hits;
        if (STRATEGY_VECTOR_ONLY.equals(resolvedStrategy)) {
            hits = vectorOnlyHits(candidates, resolvedLimit, Map.of(material.getId(), material.getTitle()));
        } else if (STRATEGY_HYBRID_RRF.equals(resolvedStrategy)) {
            List<MaterialSegment> fullSegments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .eq(MaterialSegment::getMaterialId, materialId)
                    .orderByAsc(MaterialSegment::getSegmentNo));
            hits = fuseVectorAndBm25Rrf(
                    queryText,
                    candidates,
                    fullSegments,
                    resolvedLimit,
                    Map.of(material.getId(), material.getTitle())
            );
        } else {
            hits = rerankSegments(queryText, candidates, resolvedLimit, true, Map.of(material.getId(), material.getTitle()));
        }
        return new RetrievalResult(
                material.getId(),
                material.getTitle(),
                MODE_VECTOR,
                false,
                null,
                embedding.mock(),
                hits,
                resolvedStrategy,
                embedding.modelName()
        );
    }

    @Override
    public RetrievalResult retrieveAcrossMaterials(
            Long userId,
            List<Long> materialIds,
            String queryText,
            Integer limit,
            String strategy
    ) {
        if (!StringUtils.hasText(queryText)) {
            throw new BusinessException("检索语句不能为空");
        }
        String resolvedStrategy = resolveStrategy(strategy);
        int resolvedLimit = resolveLimit(limit);

        List<Long> requestedIds = materialIds == null ? List.of()
                : materialIds.stream().filter(id -> id != null && id > 0).distinct().toList();
        if (requestedIds.size() == 1) {
            return retrieve(userId, requestedIds.get(0), queryText, resolvedLimit, resolvedStrategy);
        }

        List<StudyMaterial> targetMaterials;
        if (requestedIds.isEmpty()) {
            targetMaterials = studyMaterialService.list(new LambdaQueryWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getUserId, userId)
                    .eq(StudyMaterial::getParseStatus, "SUCCESS")
                    .orderByDesc(StudyMaterial::getUpdatedAt)
                    .last("limit " + MAX_CROSS_MATERIALS));
        } else {
            targetMaterials = studyMaterialService.list(new LambdaQueryWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getUserId, userId)
                    .in(StudyMaterial::getId, requestedIds));
            if (targetMaterials.size() != requestedIds.size()) {
                throw new BusinessException(404, "部分指定的资料不存在或无权访问");
            }
        }
        if (targetMaterials.isEmpty()) {
            return new RetrievalResult(null, "全部个人资料", MODE_TEXT, false, null, false, List.of(), STRATEGY_TEXT);
        }

        List<Long> targetIds = targetMaterials.stream().map(StudyMaterial::getId).toList();
        Map<Long, String> titleMap = new LinkedHashMap<>();
        for (StudyMaterial material : targetMaterials) {
            titleMap.put(material.getId(), material.getTitle());
        }
        String scopeTitle = requestedIds.isEmpty()
                ? "全部个人资料（" + targetMaterials.size() + " 份）"
                : "跨资料联合检索（" + targetMaterials.size() + " 份）";
        return retrieveSelected(userId, queryText, resolvedLimit, resolvedStrategy, targetMaterials, targetIds, titleMap, scopeTitle);
    }

    @Override
    public RetrievalResult retrieveAttachments(Long userId, List<Long> materialIds, String queryText, int limit) {
        if (!StringUtils.hasText(queryText) || materialIds == null || materialIds.size() > 5
                || materialIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new BusinessException("附件或问题无效");
        }
        List<Long> ids = materialIds.stream().distinct().toList();
        if (ids.size() < 2) throw new BusinessException("缺少多附件检索范围");
        List<StudyMaterial> materials = studyMaterialService.list(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial::getId, StudyMaterial::getTitle, StudyMaterial::getSharedVectorResourceId,
                        StudyMaterial::getContentHash, StudyMaterial::getTotalPages)
                .eq(StudyMaterial::getUserId, userId).eq(StudyMaterial::getParseStatus, "SUCCESS")
                .in(StudyMaterial::getId, ids));
        if (materials.size() != ids.size()) throw new BusinessException("部分附件已不可用，请重新选择资料");
        Map<Long, String> titles = new LinkedHashMap<>();
        materials.forEach(item -> titles.put(item.getId(), item.getTitle()));
        int size = Math.max(ids.size(), resolveLimit(limit));
        RetrievalResult result = retrieveSelected(userId, queryText, size, STRATEGY_VECTOR_RERANK,
                materials, ids, titles, "本次附件（" + ids.size() + " 份）");
        // 总结/比较类问题可能没有词面重叠。每份至少留一个位置，补充首段时不赋予相关度。
        Map<Long, RetrievalHit> first = new LinkedHashMap<>();
        List<RetrievalHit> usable = result.hits().stream()
                .filter(hit -> titles.containsKey(hit.segment().materialId()) && StringUtils.hasText(hit.segment().contentText()))
                .toList();
        for (RetrievalHit hit : usable) first.putIfAbsent(hit.segment().materialId(), hit);
        List<Long> missing = ids.stream().filter(id -> !first.containsKey(id)).toList();
        if (!missing.isEmpty()) {
            List<MaterialSegment> openings = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .in(MaterialSegment::getMaterialId, missing).eq(MaterialSegment::getSegmentNo, 1));
            for (MaterialSegment item : openings) {
                Long id = item.getMaterialId();
                if (!missing.contains(id) || !StringUtils.hasText(item.getContentText())) continue;
                RetrievedSegment segment = new RetrievedSegment(item.getId(), id, item.getSegmentNo(), item.getPageNo(),
                        item.getSectionTitle(), item.getContentText(), item.getKeywords(), 0D);
                first.putIfAbsent(id, new RetrievalHit(segment, null, 0D, 0D, titles.get(id)));
            }
        }
        if (!first.keySet().containsAll(ids)) throw new BusinessException("部分附件没有可读片段，请检查资料解析结果");
        List<RetrievalHit> hits = new ArrayList<>();
        ids.forEach(id -> hits.add(first.get(id)));
        for (RetrievalHit hit : usable) {
            if (hits.size() == size) break;
            if (!hits.contains(hit)) hits.add(hit);
        }
        return new RetrievalResult(null, result.materialTitle(), result.mode(), result.degraded(), result.degradeReason(),
                result.mockEmbedding(), hits, result.strategy(), result.embeddingModel());
    }

    private RetrievalResult retrieveSelected(Long userId, String queryText, int resolvedLimit, String resolvedStrategy,
            List<StudyMaterial> targetMaterials, List<Long> targetIds, Map<Long, String> titleMap, String scopeTitle) {

        if (STRATEGY_TEXT.equals(resolvedStrategy)) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit, false, null, false, null);
        }
        if (!isQdrantReady()) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, "向量检索服务未启用，已改用跨资料 BM25 文本检索", false, null);
        }

        List<MaterialSegment> indexedMeta = loadIndexMetadata(targetIds);
        String unavailable = indexUnavailableReason(indexedMeta, targetIds.size());
        if (unavailable != null) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, unavailable + "，已改用跨资料 BM25 文本检索", false, null);
        }

        TextEmbeddingService.EmbeddingBatchResult embedding;
        List<Double> queryVector;
        try {
            embedding = textEmbeddingService.embedTexts(List.of(queryText.trim()), null);
            queryVector = embedding.vectors().stream()
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("未生成检索向量"));
        } catch (RuntimeException exception) {
            log.warn("跨资料向量模型调用失败 reason={}", exception.getMessage());
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, "向量模型调用失败，已改用跨资料 BM25 文本检索", false, null);
        }

        String invalidReason = validateIndex(indexedMeta, embedding);
        if (invalidReason != null) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, invalidReason + "，已改用跨资料 BM25 文本检索", embedding.mock(), embedding.modelName());
        }

        int candidateLimit = STRATEGY_VECTOR_ONLY.equals(resolvedStrategy)
                ? resolvedLimit : Math.max(resolvedLimit * OVERSAMPLE_FACTOR, MIN_OVERSAMPLE_LIMIT);
        List<Long> privateMaterialIds = targetMaterials.stream()
                .filter(m -> m.getSharedVectorResourceId() == null)
                .map(StudyMaterial::getId)
                .toList();
        List<StudyMaterial> sharedMaterials = targetMaterials.stream()
                .filter(m -> m.getSharedVectorResourceId() != null)
                .toList();

        List<RetrievedSegment> candidates = new ArrayList<>();
        try {
            if (!privateMaterialIds.isEmpty()) {
                candidates.addAll(vectorStoreService.searchAcrossMaterials(userId, privateMaterialIds, queryVector, candidateLimit));
            }
            if (!sharedMaterials.isEmpty()) {
                List<Long> sharedResourceIds = sharedMaterials.stream()
                        .map(SharedVectorIndexSupport::vectorMaterialId)
                        .distinct()
                        .toList();
                List<RetrievedSegment> sharedHits = vectorStoreService.searchAcrossMaterials(
                        SharedVectorIndexSupport.SHARED_NAMESPACE_USER_ID,
                        sharedResourceIds,
                        queryVector,
                        candidateLimit
                );
                Map<Long, List<MaterialSegment>> segmentsByMaterialId = new HashMap<>();
                for (MaterialSegment seg : indexedMeta) {
                    segmentsByMaterialId.computeIfAbsent(seg.getMaterialId(), k -> new ArrayList<>()).add(seg);
                }
                for (StudyMaterial sm : sharedMaterials) {
                    Long resId = SharedVectorIndexSupport.vectorMaterialId(sm);
                    List<RetrievedSegment> forResource = sharedHits.stream()
                            .filter(hit -> resId.equals(hit.materialId()))
                            .toList();
                    candidates.addAll(remapSharedCandidatesToLocalSegments(
                            forResource,
                            segmentsByMaterialId.getOrDefault(sm.getId(), List.of()),
                            sm.getId()
                    ));
                }
                candidates.sort(Comparator.comparingDouble((RetrievedSegment s) -> s.score() == null ? 0D : s.score()).reversed());
                if (candidates.size() > candidateLimit) {
                    candidates = new ArrayList<>(candidates.subList(0, candidateLimit));
                }
            }
        } catch (RuntimeException exception) {
            log.warn("跨资料向量数据库查询失败 reason={}", exception.getMessage());
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, "向量数据库查询失败，已改用跨资料 BM25 文本检索", embedding.mock(), embedding.modelName());
        }
        if (candidates.isEmpty()) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, "向量索引未返回可用片段，已改用跨资料 BM25 文本检索", embedding.mock(), embedding.modelName());
        }

        Set<Long> currentSegmentIds = indexedMeta.stream().map(MaterialSegment::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (candidates.stream().anyMatch(candidate -> !currentSegmentIds.contains(candidate.segmentId()))) {
            return retrieveTextAcrossMaterials(targetIds, titleMap, scopeTitle, queryText, resolvedLimit,
                    true, "向量索引包含旧分块，已改用跨资料 BM25 文本检索", embedding.mock(), embedding.modelName());
        }

        List<RetrievalHit> hits;
        if (STRATEGY_VECTOR_ONLY.equals(resolvedStrategy)) {
            hits = vectorOnlyHits(candidates, resolvedLimit, titleMap);
        } else if (STRATEGY_HYBRID_RRF.equals(resolvedStrategy)) {
            List<MaterialSegment> fullSegments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .in(MaterialSegment::getMaterialId, targetIds)
                    .orderByAsc(MaterialSegment::getMaterialId)
                    .orderByAsc(MaterialSegment::getSegmentNo));
            hits = fuseVectorAndBm25Rrf(queryText, candidates, fullSegments, resolvedLimit, titleMap);
        } else {
            hits = rerankSegments(queryText, candidates, resolvedLimit, true, titleMap);
        }
        return new RetrievalResult(
                null,
                scopeTitle,
                MODE_VECTOR,
                false,
                null,
                embedding.mock(),
                hits,
                resolvedStrategy,
                embedding.modelName()
        );
    }

    /**
     * 将 Qdrant 公共共享命名空间召回的分段（按 segmentNo 对齐）映射回当前用户个人资料副本的本地 segmentId 与 materialId，
     * 使下游引用展示、RAG 评测与 BM25+RRF 融合对共享/私有索引完全透明。
     */
    private List<RetrievedSegment> remapSharedCandidatesToLocalSegments(
            List<RetrievedSegment> sharedCandidates,
            List<MaterialSegment> localSegments,
            Long localMaterialId
    ) {
        if (sharedCandidates == null || sharedCandidates.isEmpty()) {
            return List.of();
        }
        Map<Integer, MaterialSegment> localBySegmentNo = new HashMap<>();
        for (MaterialSegment seg : localSegments) {
            if (seg.getSegmentNo() != null) {
                localBySegmentNo.putIfAbsent(seg.getSegmentNo(), seg);
            }
        }
        List<RetrievedSegment> remapped = new ArrayList<>(sharedCandidates.size());
        for (RetrievedSegment hit : sharedCandidates) {
            MaterialSegment local = hit.segmentNo() == null ? null : localBySegmentNo.get(hit.segmentNo());
            if (local == null) {
                // 共享索引与本地分块号无法对齐（视为旧分块），保留原始 segmentId 触发下游安全降级。
                remapped.add(hit);
                continue;
            }
            remapped.add(new RetrievedSegment(
                    local.getId(),
                    localMaterialId,
                    local.getSegmentNo(),
                    hit.pageNo(),
                    hit.sectionTitle(),
                    hit.contentText(),
                    hit.keywords(),
                    hit.score()
            ));
        }
        return remapped;
    }

    private List<MaterialSegment> loadIndexMetadata(List<Long> materialIds) {
        return materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .select(MaterialSegment::getId, MaterialSegment::getMaterialId, MaterialSegment::getSegmentNo,
                        MaterialSegment::getEmbeddingStatus, MaterialSegment::getEmbeddingModel,
                        MaterialSegment::getEmbeddingMode, MaterialSegment::getVectorId)
                .in(MaterialSegment::getMaterialId, materialIds));
    }

    private String indexUnavailableReason(List<MaterialSegment> segments, int materialCount) {
        if (segments.stream().map(MaterialSegment::getMaterialId).distinct().count() < materialCount
                || segments.stream().anyMatch(segment -> !"SUCCESS".equals(segment.getEmbeddingStatus())
                || !StringUtils.hasText(segment.getVectorId()))) {
            return "资料向量索引未完整建立，请先完成所有分块的向量化";
        }
        if (segments.stream().anyMatch(segment -> !Set.of("MOCK", "LIVE").contains(
                Objects.toString(segment.getEmbeddingMode(), "UNKNOWN")))) {
            return "历史索引未记录向量来源，请重新生成向量索引";
        }
        return null;
    }

    private String validateIndex(List<MaterialSegment> segments, TextEmbeddingService.EmbeddingBatchResult query) {
        String queryMode = query.mock() ? "MOCK" : "LIVE";
        if (segments.stream().anyMatch(segment -> !queryMode.equals(segment.getEmbeddingMode()))) {
            return "查询向量与资料索引的模拟/真实模式不一致，请重新生成向量索引";
        }
        if (!StringUtils.hasText(query.modelName()) || segments.stream().anyMatch(
                segment -> !query.modelName().equals(segment.getEmbeddingModel()))) {
            return "查询向量模型与资料索引模型不一致，请使用相同模型重新生成索引";
        }
        return null;
    }

    private RetrievalResult degradeAfterEmbedding(StudyMaterial material, String queryText, int limit,
            String reason, TextEmbeddingService.EmbeddingBatchResult embedding) {
        RetrievalResult result = degradeToText(material, queryText, limit, reason, null);
        return new RetrievalResult(result.materialId(), result.materialTitle(), result.mode(), result.degraded(),
                result.degradeReason(), embedding.mock(), result.hits(), result.strategy(), embedding.modelName());
    }

    private String resolveStrategy(String strategy) {
        String resolved = StringUtils.hasText(strategy) ? strategy.trim().toUpperCase(Locale.ROOT) : STRATEGY_VECTOR_RERANK;
        if (!Set.of(STRATEGY_TEXT, STRATEGY_VECTOR_ONLY, STRATEGY_VECTOR_RERANK, STRATEGY_HYBRID_RRF).contains(resolved)) {
            throw new BusinessException("不支持的检索方案，请选择文本检索、纯向量检索、向量加重排或 BM25+RRF 混合检索");
        }
        return resolved;
    }

    /** 纯向量方案的排序仅取向量分数，不计算或混入词面分。 */
    private List<RetrievalHit> vectorOnlyHits(List<RetrievedSegment> candidates, int limit, Map<Long, String> titleMap) {
        return candidates.stream()
                .map(segment -> {
                    double score = segment.score() == null ? 0D : segment.score();
                    String title = segment.materialId() == null ? null : titleMap.get(segment.materialId());
                    return new RetrievalHit(segment, score, 0D, score, title);
                })
                .sorted(Comparator.comparingDouble(RetrievalHit::relevanceScore).reversed())
                .limit(limit)
                .toList();
    }

    /**
     * BM25 + 向量双路倒数排名融合（Reciprocal Rank Fusion, k = 60）。
     *
     * <p>第一路使用 Qdrant 语义召回排名，第二路对全部分段执行 Okapi BM25 词面排序，
     * 通过 {@code RRF(d) = 1/(k + r_vec) + 1/(k + r_bm25)} 融合并归一化到 [0, 1] 区间，
     * 既不依赖手工魔数权重，又能同时兼顾精确术语与语义同义召回。</p>
     */
    private List<RetrievalHit> fuseVectorAndBm25Rrf(
            String queryText,
            List<RetrievedSegment> vectorCandidates,
            List<MaterialSegment> allSegments,
            int limit,
            Map<Long, String> titleMap
    ) {
        String normalizedQuery = normalizeForComparison(queryText);
        List<String> terms = StringUtils.hasText(normalizedQuery)
                ? buildLexicalTerms(queryText, normalizedQuery)
                : List.of();

        Map<Long, RetrievedSegment> segmentById = new LinkedHashMap<>();
        Map<Long, Integer> vectorRankById = new HashMap<>();
        Map<Long, Double> vectorScoreById = new HashMap<>();

        List<RetrievedSegment> sortedVector = vectorCandidates.stream()
                .sorted(Comparator.comparingDouble((RetrievedSegment s) -> s.score() == null ? 0D : s.score()).reversed())
                .toList();
        for (int i = 0; i < sortedVector.size(); i++) {
            RetrievedSegment seg = sortedVector.get(i);
            if (seg.segmentId() == null) continue;
            segmentById.putIfAbsent(seg.segmentId(), seg);
            vectorRankById.putIfAbsent(seg.segmentId(), i + 1);
            vectorScoreById.putIfAbsent(seg.segmentId(), seg.score() == null ? 0D : seg.score());
        }

        List<RetrievedSegment> bm25Pool = allSegments.stream()
                .map(seg -> new RetrievedSegment(
                        seg.getId(),
                        seg.getMaterialId(),
                        seg.getSegmentNo(),
                        seg.getPageNo(),
                        seg.getSectionTitle(),
                        seg.getContentText(),
                        seg.getKeywords(),
                        null
                ))
                .toList();
        // 兼容单元测试仅 mock 向量候选而未额外填充全量分段的情况。
        if (bm25Pool.isEmpty()) {
            bm25Pool = sortedVector;
        }
        Map<Long, Double> bm25Scores = computeBm25Scores(bm25Pool, terms);
        double maxBm25 = bm25Scores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0D);
        int bm25Limit = Math.max(limit * OVERSAMPLE_FACTOR, MIN_OVERSAMPLE_LIMIT);
        List<RetrievedSegment> bm25Ranked = bm25Pool.stream()
                .filter(seg -> seg.segmentId() != null && bm25Scores.getOrDefault(seg.segmentId(), 0D) > 0D)
                .sorted(Comparator.comparingDouble(
                        (RetrievedSegment seg) -> bm25Scores.getOrDefault(seg.segmentId(), 0D)).reversed())
                .limit(bm25Limit)
                .toList();

        Map<Long, Integer> bm25RankById = new HashMap<>();
        for (int i = 0; i < bm25Ranked.size(); i++) {
            RetrievedSegment seg = bm25Ranked.get(i);
            segmentById.putIfAbsent(seg.segmentId(), seg);
            bm25RankById.putIfAbsent(seg.segmentId(), i + 1);
        }

        double maxPossibleRrf = 2.0D / (RRF_K + 1.0D);
        List<RankedSegment> fused = new ArrayList<>(segmentById.size());
        int idx = 0;
        for (Map.Entry<Long, RetrievedSegment> entry : segmentById.entrySet()) {
            Long segId = entry.getKey();
            RetrievedSegment seg = entry.getValue();
            Integer vecRank = vectorRankById.get(segId);
            Integer bm25Rank = bm25RankById.get(segId);
            double rrf = (vecRank == null ? 0D : 1.0D / (RRF_K + vecRank))
                    + (bm25Rank == null ? 0D : 1.0D / (RRF_K + bm25Rank));
            double normalizedRrf = rrf / maxPossibleRrf;
            Double semScore = vectorScoreById.get(segId);
            double rawBm25 = bm25Scores.getOrDefault(segId, 0D);
            double normLexical = maxBm25 > 0D ? Math.min(1D, rawBm25 / maxBm25) : 0D;
            String title = seg.materialId() == null ? null : titleMap.get(seg.materialId());
            fused.add(new RankedSegment(new RetrievalHit(seg, semScore, normLexical, normalizedRrf, title), idx++));
        }

        return fused.stream()
                .sorted(Comparator
                        .comparingDouble((RankedSegment r) -> r.hit().relevanceScore()).reversed()
                        .thenComparingInt(RankedSegment::originalIndex))
                .map(RankedSegment::hit)
                .limit(limit)
                .toList();
    }

    /**
     * 计算标准 Okapi BM25 词面相关性分数（k1 = 1.5, b = 0.75）。
     */
    private Map<Long, Double> computeBm25Scores(List<RetrievedSegment> documents, List<String> terms) {
        Map<Long, Double> scores = new HashMap<>();
        if (documents == null || documents.isEmpty() || terms == null || terms.isEmpty()) {
            return scores;
        }
        int totalDocs = documents.size();
        List<String> normalizedDocs = new ArrayList<>(totalDocs);
        double totalDocLength = 0D;
        for (RetrievedSegment doc : documents) {
            String combined = normalizeForComparison(
                    (doc.sectionTitle() == null ? "" : doc.sectionTitle() + " ")
                            + (doc.contentText() == null ? "" : doc.contentText())
            );
            normalizedDocs.add(combined);
            totalDocLength += Math.max(1, combined.length());
        }
        double avgDocLen = totalDocLength / totalDocs;

        Map<String, Integer> docFreq = new HashMap<>();
        for (String term : terms) {
            int df = 0;
            for (String docText : normalizedDocs) {
                if (docText.contains(term)) {
                    df++;
                }
            }
            if (df > 0) {
                docFreq.put(term, df);
            }
        }
        if (docFreq.isEmpty()) {
            return scores;
        }

        for (int i = 0; i < totalDocs; i++) {
            RetrievedSegment doc = documents.get(i);
            if (doc.segmentId() == null) continue;
            String docText = normalizedDocs.get(i);
            double dl = Math.max(1, docText.length());
            double score = 0D;
            for (Map.Entry<String, Integer> termEntry : docFreq.entrySet()) {
                String term = termEntry.getKey();
                int tf = countOccurrences(docText, term);
                if (tf <= 0) continue;
                int df = termEntry.getValue();
                double idf = Math.log(1.0D + (totalDocs - df + 0.5D) / (df + 0.5D));
                double denom = tf + BM25_K1 * (1.0D - BM25_B + BM25_B * (dl / avgDocLen));
                score += idf * ((tf * (BM25_K1 + 1.0D)) / denom);
            }
            scores.put(doc.segmentId(), score);
        }
        return scores;
    }

    private int countOccurrences(String text, String term) {
        if (!StringUtils.hasText(text) || !StringUtils.hasText(term)) {
            return 0;
        }
        int count = 0;
        int fromIndex = 0;
        while ((fromIndex = text.indexOf(term, fromIndex)) >= 0) {
            count++;
            fromIndex += term.length();
        }
        return count;
    }

    private RetrievalResult retrieveTextAcrossMaterials(
            List<Long> targetIds,
            Map<Long, String> titleMap,
            String scopeTitle,
            String queryText,
            int limit,
            boolean degraded,
            String reason,
            boolean mockEmbedding,
            String embeddingModel
    ) {
        List<MaterialSegment> segments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .in(MaterialSegment::getMaterialId, targetIds)
                .orderByAsc(MaterialSegment::getMaterialId)
                .orderByAsc(MaterialSegment::getSegmentNo));
        List<RetrievedSegment> candidates = segments.stream()
                .map(segment -> new RetrievedSegment(
                        segment.getId(),
                        segment.getMaterialId(),
                        segment.getSegmentNo(),
                        segment.getPageNo(),
                        segment.getSectionTitle(),
                        segment.getContentText(),
                        segment.getKeywords(),
                        0D
                ))
                .toList();
        String normalizedQuery = normalizeForComparison(queryText);
        List<String> terms = StringUtils.hasText(normalizedQuery)
                ? buildLexicalTerms(queryText, normalizedQuery)
                : List.of();
        Map<Long, Double> bm25Scores = computeBm25Scores(candidates, terms);
        double maxBm25 = bm25Scores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0D);
        List<RetrievalHit> hits = candidates.stream()
                .map(seg -> {
                    double raw = seg.segmentId() == null ? 0D : bm25Scores.getOrDefault(seg.segmentId(), 0D);
                    double norm = maxBm25 > 0D ? Math.min(1D, raw / maxBm25) : 0D;
                    String title = seg.materialId() == null ? null : titleMap.get(seg.materialId());
                    return new RetrievalHit(seg, null, norm, norm, title);
                })
                .filter(hit -> hit.relevanceScore() > 0D)
                .sorted(Comparator.comparingDouble(RetrievalHit::relevanceScore).reversed())
                .limit(limit)
                .toList();
        return new RetrievalResult(
                null,
                scopeTitle,
                MODE_TEXT,
                degraded,
                reason,
                mockEmbedding,
                hits,
                STRATEGY_TEXT,
                embeddingModel
        );
    }

    /**
     * 确保向量数据库功能已开启。
     */
    private boolean isQdrantReady() {
        return Boolean.TRUE.equals(qdrantProperties.getEnabled())
                && StringUtils.hasText(qdrantProperties.getBaseUrl());
    }

    /**
     * 降级为数据库文本检索：读取该资料的全部分段，按词面匹配程度排序。
     *
     * @param reason 给用户看的降级原因
     * @param cause 触发降级的异常，没有时为 null；只写日志，不返回给前端
     */
    private RetrievalResult degradeToText(
            StudyMaterial material,
            String queryText,
            int limit,
            String reason,
            Exception cause
    ) {
        if (cause == null) {
            log.info("RAG 检索降级为数据库文本检索 materialId={} reason={}", material.getId(), reason);
        } else {
            log.warn("RAG 检索降级为数据库文本检索 materialId={} reason={} cause={}",
                    material.getId(), reason, cause.getMessage());
        }
        return retrieveText(material, queryText, limit, true, reason + "，已改用数据库文本检索");
    }

    private RetrievalResult retrieveText(StudyMaterial material, String queryText, int limit,
            boolean degraded, String reason) {
        List<MaterialSegment> segments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .eq(MaterialSegment::getMaterialId, material.getId())
                .orderByAsc(MaterialSegment::getSegmentNo));
        List<RetrievedSegment> candidates = segments.stream()
                .map(segment -> new RetrievedSegment(
                        segment.getId(),
                        segment.getMaterialId(),
                        segment.getSegmentNo(),
                        segment.getPageNo(),
                        segment.getSectionTitle(),
                        segment.getContentText(),
                        segment.getKeywords(),
                        0D
                ))
                .toList();
        return new RetrievalResult(
                material.getId(),
                material.getTitle(),
                MODE_TEXT,
                degraded,
                reason,
                false,
                rerankSegments(queryText, candidates, limit, false, Map.of(material.getId(), material.getTitle())),
                STRATEGY_TEXT
        );
    }

    /**
     * 解析本次检索的返回数量。
     */
    private int resolveLimit(Integer limit) {
        if (limit != null && limit > 0) {
            return limit;
        }
        Integer configuredLimit = qdrantProperties.getRetrievalLimit();
        return configuredLimit == null || configuredLimit <= 0 ? 6 : configuredLimit;
    }

    /**
     * 对候选分段做轻量重排序。
     *
     * <p>向量相似度擅长语义召回，关键词匹配擅长精确术语命中；这里把两种分数混合起来排序。
     * 文本检索时没有向量分，只按词面得分排序。</p>
     *
     * @param hasSemanticScore 候选分段的 score 是否为向量相似度
     */
    private List<RetrievalHit> rerankSegments(
            String queryText,
            List<RetrievedSegment> candidates,
            int limit,
            boolean hasSemanticScore,
            Map<Long, String> titleMap
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        String normalizedQuery = normalizeForComparison(queryText);
        List<String> lexicalTerms = StringUtils.hasText(normalizedQuery)
                ? buildLexicalTerms(queryText, normalizedQuery)
                : List.of();
        List<RankedSegment> rankedSegments = new ArrayList<>(candidates.size());
        for (int index = 0; index < candidates.size(); index++) {
            RetrievedSegment candidate = candidates.get(index);
            String normalizedContent = normalizeForComparison(candidate.contentText());
            String normalizedTitle = normalizeForComparison(candidate.sectionTitle());
            double lexicalScore = StringUtils.hasText(normalizedQuery)
                    ? computeLexicalScore(normalizedQuery, lexicalTerms, normalizedContent, normalizedTitle)
                    : 0D;
            Double semanticScore = hasSemanticScore ? (candidate.score() == null ? 0D : candidate.score()) : null;
            // 标题或正文完整包含查询时，额外加一点分，帮助精确问题靠前。
            double titleBoost = StringUtils.hasText(normalizedQuery) && normalizedTitle.contains(normalizedQuery) ? 0.12D : 0D;
            double exactBoost = StringUtils.hasText(normalizedQuery) && normalizedContent.contains(normalizedQuery) ? 0.18D : 0D;
            double finalScore = (semanticScore == null ? 0D : semanticScore) * 0.72D
                    + lexicalScore * 0.90D + titleBoost + exactBoost;
            String title = candidate.materialId() == null ? null : titleMap.get(candidate.materialId());
            rankedSegments.add(new RankedSegment(
                    new RetrievalHit(candidate, semanticScore, lexicalScore, finalScore, title), index));
        }

        return rankedSegments.stream()
                .sorted(Comparator
                        .comparingDouble((RankedSegment ranked) -> ranked.hit().relevanceScore()).reversed()
                        .thenComparingInt(RankedSegment::originalIndex))
                .map(RankedSegment::hit)
                .limit(limit)
                .toList();
    }

    /**
     * 计算查询词和候选分段之间的词面匹配分数。
     */
    private double computeLexicalScore(
            String normalizedQuery,
            List<String> lexicalTerms,
            String normalizedContent,
            String normalizedTitle
    ) {
        if (!StringUtils.hasText(normalizedContent) && !StringUtils.hasText(normalizedTitle)) {
            return 0D;
        }

        double totalWeight = 0D;
        double matchedWeight = 0D;
        for (String term : lexicalTerms) {
            double weight = Math.max(1D, Math.min(4D, term.length() * 0.45D));
            totalWeight += weight;
            if (normalizedContent.contains(term)) {
                matchedWeight += weight;
                continue;
            }
            if (normalizedTitle.contains(term)) {
                matchedWeight += weight * 0.9D;
            }
        }

        double coverageScore = totalWeight <= 0 ? 0D : matchedWeight / totalWeight;
        if (normalizedTitle.contains(normalizedQuery)) {
            coverageScore += 0.08D;
        }
        return coverageScore;
    }

    /**
     * 从原始查询中拆出可用于关键词匹配的词项。
     *
     * <p>英文会按连续字母数字提取，中文会生成 2 到 5 字的短片段，适合简单匹配。</p>
     */
    private List<String> buildLexicalTerms(String rawQuery, String normalizedQuery) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        String lowerRaw = rawQuery == null ? "" : rawQuery.toLowerCase(Locale.ROOT);
        java.util.regex.Matcher alphaMatcher = java.util.regex.Pattern.compile("[a-z0-9]{2,}").matcher(lowerRaw);
        while (alphaMatcher.find()) {
            terms.add(alphaMatcher.group());
        }

        int queryLength = normalizedQuery.length();
        if (queryLength <= 20) {
            terms.add(normalizedQuery);
        }
        for (int n = 2; n <= Math.min(5, queryLength); n++) {
            for (int i = 0; i <= queryLength - n; i++) {
                String gram = normalizedQuery.substring(i, i + n);
                if (isUsefulLexicalTerm(gram)) {
                    terms.add(gram);
                }
            }
        }
        return new ArrayList<>(terms);
    }

    /**
     * 判断一个短词项是否值得参与匹配。
     */
    private boolean isUsefulLexicalTerm(String term) {
        if (!StringUtils.hasText(term)) {
            return false;
        }
        if (term.length() <= 1) {
            return false;
        }
        if (term.chars().distinct().count() == 1) {
            return false;
        }
        return !Set.of("什么", "如何", "一下", "这个", "那个", "以及", "我们", "你们").contains(term);
    }

    /**
     * 将文本统一成便于比较的形式：小写，并移除空白和常见标点。
     */
    private String normalizeForComparison(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？；：、“”‘’（）()【】《》<>·—…-]+", "");
    }

    /**
     * 重排序时的临时结构，保存命中结果和原始顺序。
     */
    private record RankedSegment(RetrievalHit hit, int originalIndex) {
    }
}
