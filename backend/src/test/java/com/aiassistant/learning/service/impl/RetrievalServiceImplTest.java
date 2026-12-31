package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.QdrantProperties;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.RetrievalService.RetrievalResult;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.TextEmbeddingService;
import com.aiassistant.learning.service.TextEmbeddingService.EmbeddingBatchResult;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class RetrievalServiceImplTest {

    private static final long USER_ID = 7L;
    private static final long MATERIAL_ID = 42L;

    private final StudyMaterialService materials = mock(StudyMaterialService.class);
    private final MaterialSegmentMapper segments = mock(MaterialSegmentMapper.class);
    private final TextEmbeddingService embeddings = mock(TextEmbeddingService.class);
    private final VectorStoreService vectorStore = mock(VectorStoreService.class);
    private final QdrantProperties qdrant = new QdrantProperties();
    private List<MaterialSegment> storedSegments;
    private final RetrievalServiceImpl service =
            new RetrievalServiceImpl(materials, segments, embeddings, vectorStore, qdrant);

    @BeforeAll
    static void initializeTableMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "retrieval-test");
        TableInfoHelper.initTableInfo(assistant, StudyMaterial.class);
        TableInfoHelper.initTableInfo(assistant, MaterialSegment.class);
    }

    @BeforeEach
    void setUp() {
        qdrant.setEnabled(true);
        qdrant.setBaseUrl("http://qdrant.test:6333");
        StudyMaterial material = new StudyMaterial();
        material.setId(MATERIAL_ID);
        material.setUserId(USER_ID);
        material.setTitle("生物必修1");
        when(materials.getOne(any())).thenReturn(material);
        storedSegments = List.of(
                segment(1L, 1, "细胞膜由磷脂双分子层构成。"),
                segment(2L, 2, "光合作用的场所是叶绿体，光反应发生在类囊体薄膜上。"),
                segment(3L, 3, "酶是活细胞产生的具有催化作用的有机物。")
        );
        when(segments.selectList(any())).thenReturn(storedSegments);
    }

    @Test
    void usesVectorSearchWithLexicalRerankWhenEverythingIsAvailable() {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt())).thenReturn(List.of(
                retrieved(3L, "酶是活细胞产生的具有催化作用的有机物。", 0.62),
                retrieved(2L, "光合作用的场所是叶绿体，光反应发生在类囊体薄膜上。", 0.60)
        ));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2);

        assertEquals(RetrievalService.MODE_VECTOR, result.mode());
        assertEquals(RetrievalService.STRATEGY_VECTOR_RERANK, result.strategy());
        assertEquals("emb", result.embeddingModel());
        assertFalse(result.degraded());
        assertNull(result.degradeReason());
        assertFalse(result.mockEmbedding());
        assertEquals("生物必修1", result.materialTitle());
        assertEquals(2L, result.hits().get(0).segment().segmentId(), "词面重排应把真正相关的分段排到前面");
        assertEquals(0.60, result.hits().get(0).semanticScore(), 1e-9);
        assertTrue(result.hits().get(0).lexicalScore() > result.hits().get(1).lexicalScore());
    }

    @Test
    void explicitTextSearchDoesNotCallEmbeddingOrReportDegradation() {
        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2,
                RetrievalService.STRATEGY_TEXT);

        assertEquals(RetrievalService.MODE_TEXT, result.mode());
        assertEquals(RetrievalService.STRATEGY_TEXT, result.strategy());
        assertFalse(result.degraded());
        assertNull(result.degradeReason());
        assertFalse(result.mockEmbedding());
        assertEquals(2L, result.hits().get(0).segment().segmentId());
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void pureVectorSearchUsesVectorScoresAndDoesNotApplyLexicalReranking() {
        storedSegments.forEach(segment -> segment.setEmbeddingMode("MOCK"));
        when(embeddings.embedTexts(anyList(), isNull()))
                .thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1)), true));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt())).thenReturn(List.of(
                retrieved(2L, "光合作用的场所是叶绿体。", 0.60),
                retrieved(3L, "酶是活细胞产生的具有催化作用的有机物。", 0.62)
        ));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2,
                RetrievalService.STRATEGY_VECTOR_ONLY);

        assertEquals(RetrievalService.STRATEGY_VECTOR_ONLY, result.strategy());
        assertEquals(RetrievalService.MODE_VECTOR, result.mode());
        assertTrue(result.mockEmbedding());
        assertFalse(result.degraded());
        assertEquals(3L, result.hits().get(0).segment().segmentId());
        assertEquals(0.62D, result.hits().get(0).relevanceScore());
        assertEquals(0D, result.hits().get(0).lexicalScore());
        verify(vectorStore).searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), eq(2));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "VECTOR_RERANK", " vector_rerank "})
    void defaultOrExplicitRerankPreservesOversampling(String strategy) {
        when(embeddings.embedTexts(anyList(), isNull()))
                .thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt()))
                .thenReturn(List.of(retrieved(2L, "光合作用的场所是叶绿体。", 0.60)));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2, strategy);

        assertEquals(RetrievalService.STRATEGY_VECTOR_RERANK, result.strategy());
        verify(vectorStore).searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), eq(12));
    }

    @Test
    void unavailablePureVectorSearchReportsItsActualTextStrategy() {
        qdrant.setEnabled(false);

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2,
                RetrievalService.STRATEGY_VECTOR_ONLY);

        assertTextFallback(result, "向量检索服务未启用");
        assertEquals(RetrievalService.STRATEGY_TEXT, result.strategy());
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void unknownStrategiesAreRejectedInsteadOfRunningAnUnrequestedExperiment() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.retrieve(USER_ID, MATERIAL_ID, "问题", 2, "unsupported"));

        assertEquals(400, error.getCode());
        verifyNoInteractions(materials, segments, embeddings, vectorStore);
    }

    @Test
    void textStrategyStillChecksMaterialOwnership() {
        when(materials.getOne(any())).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.retrieve(USER_ID, MATERIAL_ID, "问题", 2, RetrievalService.STRATEGY_TEXT));

        assertEquals(404, error.getCode());
        verifyNoInteractions(segments, embeddings, vectorStore);
    }

    @Test
    void legacyResultConstructorInfersTheHistoricalStrategy() {
        assertEquals(RetrievalService.STRATEGY_VECTOR_RERANK,
                new RetrievalResult(1L, "资料", "VECTOR", false, null, false, List.of()).strategy());
        assertEquals(RetrievalService.STRATEGY_TEXT,
                new RetrievalResult(1L, "资料", "TEXT", true, "降级", false, List.of()).strategy());
    }

    @Test
    void reportsMockVectorsSoTheirScoresAreNotMistakenForSemanticSimilarity() {
        storedSegments.forEach(segment -> segment.setEmbeddingMode("MOCK"));
        when(embeddings.embedTexts(anyList(), isNull()))
                .thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1)), true));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt()))
                .thenReturn(List.of(retrieved(1L, "细胞膜由磷脂双分子层构成。", 0.3)));

        assertTrue(service.retrieve(USER_ID, MATERIAL_ID, "细胞膜", 3).mockEmbedding());
    }

    @Test
    void degradesToTextSearchWhenVectorStoreIsDisabled() {
        qdrant.setEnabled(false);

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2);

        assertTextFallback(result, "向量检索服务未启用");
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void degradesToTextSearchWhenEmbeddingServiceFails() {
        when(embeddings.embedTexts(anyList(), isNull())).thenThrow(new BusinessException(500, "调用 Embedding 接口失败: HTTP 503"));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2);

        assertTextFallback(result, "向量模型调用失败");
        verifyNoInteractions(vectorStore);
    }

    @Test
    void degradesToTextSearchWhenVectorStoreQueryFails() {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt()))
                .thenThrow(new IllegalStateException("connection refused"));

        assertTextFallback(service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2), "向量数据库查询失败");
    }

    @Test
    void emptyVectorResponseDoesNotProveAnIndexWasNeverBuilt() {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt())).thenReturn(List.of());

        assertTextFallback(service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2), "未返回可用片段");
    }

    @Test
    void missingIndexForOneOfSeveralMaterialsDoesNotInvokeTheEmbeddingProvider() {
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "生物必修1"), attachment(43L, "生物必修2")));
        RetrievalResult result = service.retrieveAcrossMaterials(USER_ID, List.of(42L, 43L),
                "光合作用的场所", 2, RetrievalService.STRATEGY_VECTOR_RERANK);
        assertTrue(result.degraded());
        assertTrue(result.degradeReason().contains("未完整建立"));
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void refusesMaterialsOfOtherUsers() {
        when(materials.getOne(any())).thenReturn(null);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.retrieve(USER_ID, 99L, "问题", 3));

        assertEquals(404, exception.getCode());
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void legacySegmentListApiStillWorks() {
        qdrant.setEnabled(false);

        List<RetrievedSegment> result = service.retrieveMaterialSegments(USER_ID, MATERIAL_ID, "酶", 1);

        assertEquals(List.of(3L), result.stream().map(RetrievedSegment::segmentId).toList());
    }

    @Test
    void hybridRrfStrategyFusesVectorAndBm25Rankings() {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt())).thenReturn(List.of(
                retrieved(1L, "细胞膜由磷脂双分子层构成。", 0.65),
                retrieved(2L, "光合作用的场所是叶绿体，光反应发生在类囊体薄膜上。", 0.63),
                retrieved(3L, "酶是活细胞产生的具有催化作用的有机物。", 0.50)
        ));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "叶绿体类囊体薄膜光反应", 2,
                RetrievalService.STRATEGY_HYBRID_RRF);

        assertEquals(RetrievalService.MODE_VECTOR, result.mode());
        assertEquals(RetrievalService.STRATEGY_HYBRID_RRF, result.strategy());
        assertFalse(result.degraded());
        assertEquals(2L, result.hits().get(0).segment().segmentId(), "BM25+RRF 应综合向量与词面排名把精确匹配段排第一");
        assertTrue(result.hits().get(0).relevanceScore() > 0D && result.hits().get(0).relevanceScore() <= 1D);
    }

    @Test
    void invalidOrEmptyAttachmentScopesNeverDefaultToTheEntireLibrary() {
        assertThrows(BusinessException.class, () -> service.retrieveAttachments(USER_ID, null, "对照", 5));
        for (List<Long> ids : List.of(List.<Long>of(), List.of(42L), List.of(42L, 42L),
                List.of(42L, -1L), Arrays.asList(42L, null), List.of(1L, 2L, 3L, 4L, 5L, 6L))) {
            assertThrows(BusinessException.class, () -> service.retrieveAttachments(USER_ID, ids, "对照", 5));
        }
        assertThrows(BusinessException.class, () -> service.retrieveAttachments(USER_ID, List.of(42L, 43L), " ", 5));
        verifyNoInteractions(materials, segments, embeddings, vectorStore);
    }

    @Test
    void anUnavailableAttachmentCannotBeSilentlyOmitted() {
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(attachment(42L, "细胞")));

        assertThrows(BusinessException.class, () ->
                service.retrieveAttachments(USER_ID, List.of(42L, 43L), "对照", 5));

        verifyNoInteractions(segments, embeddings, vectorStore);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void attachmentSearchScopesEveryQueryAndFetchesOnlyMissingOpeningsInOneBatch() {
        qdrant.setEnabled(false);
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "细胞"), attachment(43L, "遗传"), attachment(44L, "代谢")));
        MaterialSegment cell = segment(10L, 1, "细胞膜由磷脂双分子层构成。");
        MaterialSegment dna = segment(20L, 2, "DNA 双螺旋结构由沃森和克里克提出。");
        dna.setMaterialId(43L);
        MaterialSegment enzyme = segment(30L, 1, "酶的催化作用。");
        enzyme.setMaterialId(44L);
        when(segments.selectList(any())).thenReturn(List.of(cell, dna, enzyme)).thenReturn(List.of(cell, enzyme));

        RetrievalResult result = service.retrieveAttachments(USER_ID, List.of(44L, 43L, 42L, 43L), "DNA 双螺旋结构", 1);

        assertNull(result.materialId());
        assertTrue(result.degraded());
        assertEquals(List.of(44L, 43L, 42L), result.segments().stream().map(RetrievedSegment::materialId).toList());
        assertEquals(List.of(30L, 20L, 10L), result.segments().stream().map(RetrievedSegment::segmentId).toList());
        assertEquals(List.of("代谢", "遗传", "细胞"), result.hits().stream()
                .map(RetrievalService.RetrievalHit::materialTitle).toList());
        assertTrue(result.hits().get(1).relevanceScore() > 0D);
        for (int index : List.of(0, 2)) {
            assertEquals(0D, result.hits().get(index).relevanceScore());
            assertNull(result.hits().get(index).semanticScore());
        }
        ArgumentCaptor<LambdaQueryWrapper<StudyMaterial>> materialQuery = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(materials).list(materialQuery.capture());
        var visible = materialQuery.getValue();
        assertTrue(visible.getSqlSegment().contains("user_id"));
        assertTrue(visible.getSqlSegment().contains("parse_status"));
        assertTrue(visible.getSqlSegment().contains("id IN"));
        assertEquals(Set.of(USER_ID, "SUCCESS", 42L, 43L, 44L), Set.copyOf(visible.getParamNameValuePairs().values()));
        ArgumentCaptor<LambdaQueryWrapper<MaterialSegment>> segmentQueries = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(segments, times(2)).selectList(segmentQueries.capture());
        var scoped = segmentQueries.getAllValues().get(0);
        assertTrue(scoped.getSqlSegment().contains("material_id IN"));
        assertEquals(Set.of(42L, 43L, 44L), Set.copyOf(scoped.getParamNameValuePairs().values()));
        var openings = segmentQueries.getAllValues().get(1);
        assertTrue(openings.getSqlSegment().contains("segment_no"));
        assertEquals(Set.of(42L, 44L, 1), Set.copyOf(openings.getParamNameValuePairs().values()));
        verifyNoInteractions(embeddings, vectorStore);
    }

    @Test
    void noReadableOpeningFailsInsteadOfPresentingPartialResults() {
        qdrant.setEnabled(false);
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "细胞"), attachment(43L, "遗传")));
        when(segments.selectList(any())).thenReturn(List.of());
        assertThrows(BusinessException.class, () ->
                service.retrieveAttachments(USER_ID, List.of(42L, 43L), "比较差异", 5));
    }

    @Test
    void aBlankOpeningCannotStandInForAnUnreadableAttachment() {
        qdrant.setEnabled(false);
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "细胞"), attachment(43L, "遗传")));
        MaterialSegment empty = segment(20L, 1, " \n\t ");
        empty.setMaterialId(43L);
        when(segments.selectList(any())).thenReturn(List.of(storedSegments.get(0), empty)).thenReturn(List.of(empty));

        assertThrows(BusinessException.class, () ->
                service.retrieveAttachments(USER_ID, List.of(42L, 43L), "细胞膜", 5));
    }

    @Test
    void attachmentResultsDropOutOfScopeSnippetsIncludingAdditionalRankedHits() {
        qdrant.setEnabled(false);
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "细胞"), attachment(43L, "遗传")));
        MaterialSegment visible = segment(20L, 1, "DNA 双螺旋");
        visible.setMaterialId(43L);
        MaterialSegment outside = segment(30L, 1, "DNA 双螺旋");
        outside.setMaterialId(99L);
        when(segments.selectList(any())).thenReturn(List.of(visible, outside))
                .thenReturn(List.of(storedSegments.get(0), outside));

        var result = service.retrieveAttachments(USER_ID, List.of(42L, 43L), "DNA 双螺旋", 5);
        assertEquals(List.of(42L, 43L), result.segments().stream().map(RetrievedSegment::materialId).toList());
    }

    @Test
    void vectorSearchUsesBoundAttachmentsOnlyAndDoesNotDuplicateLeadingHits() {
        when(materials.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                attachment(42L, "细胞"), attachment(43L, "遗传")));
        MaterialSegment dna = segment(20L, 1, "遗传物质");
        dna.setMaterialId(43L);
        when(segments.selectList(any())).thenReturn(List.of(storedSegments.get(0), storedSegments.get(1), dna));
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchAcrossMaterials(eq(USER_ID), eq(List.of(42L, 43L)), anyList(), anyInt())).thenReturn(List.of(
                new RetrievedSegment(1L, 42L, 1, 1, "第一节", "细胞膜", null, 0.91),
                new RetrievedSegment(2L, 42L, 2, 1, "第二节", "叶绿体", null, 0.88),
                new RetrievedSegment(20L, 43L, 1, 1, "第一节", "遗传物质", null, 0.84)));

        RetrievalResult result = service.retrieveAttachments(USER_ID, List.of(43L, 42L), "比较差异", 3);

        assertEquals(RetrievalService.MODE_VECTOR, result.mode());
        assertEquals(List.of(43L, 42L, 42L), result.segments().stream().map(RetrievedSegment::materialId).toList());
        assertEquals(Set.of(1L, 2L, 20L), Set.copyOf(result.segments().stream().map(RetrievedSegment::segmentId).toList()));
        verify(segments).selectList(any());
        verify(vectorStore).searchAcrossMaterials(eq(USER_ID), eq(List.of(42L, 43L)), anyList(), anyInt());
    }

    private StudyMaterial attachment(long id, String title) {
        StudyMaterial item = new StudyMaterial();
        item.setId(id);
        item.setUserId(USER_ID);
        item.setTitle(title);
        item.setParseStatus("SUCCESS");
        return item;
    }

    @Test
    void crossMaterialRetrievalPreservesMaterialTitlePerHit() {
        qdrant.setEnabled(false);
        StudyMaterial m1 = new StudyMaterial();
        m1.setId(42L);
        m1.setUserId(USER_ID);
        m1.setTitle("生物必修1");
        StudyMaterial m2 = new StudyMaterial();
        m2.setId(43L);
        m2.setUserId(USER_ID);
        m2.setTitle("生物必修2");
        when(materials.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of(m1, m2));

        MaterialSegment segA = segment(10L, 1, "细胞膜由磷脂双分子层构成。");
        segA.setMaterialId(42L);
        MaterialSegment segB = segment(20L, 1, "DNA 双螺旋结构由沃森和克里克提出。");
        segB.setMaterialId(43L);
        when(segments.selectList(any())).thenReturn(List.of(segA, segB));

        RetrievalResult result = service.retrieveAcrossMaterials(
                USER_ID, List.of(42L, 43L), "DNA 双螺旋结构", 2, RetrievalService.STRATEGY_TEXT);

        assertEquals(RetrievalService.MODE_TEXT, result.mode());
        assertEquals(1, result.hits().size());
        assertEquals(20L, result.hits().get(0).segment().segmentId());
        assertEquals("生物必修2", result.hits().get(0).materialTitle());
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "MOCK", "OTHER_MODEL", "PENDING", "MISSING_VECTOR"})
    void incompatibleOrIncompleteIndexMetadataFallsBackBeforeVectorSearch(String issue) {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        MaterialSegment segment = storedSegments.get(0);
        switch (issue) {
            case "UNKNOWN" -> segment.setEmbeddingMode(null);
            case "MOCK" -> segment.setEmbeddingMode("MOCK");
            case "OTHER_MODEL" -> segment.setEmbeddingModel("other-model");
            case "PENDING" -> segment.setEmbeddingStatus("PENDING");
            case "MISSING_VECTOR" -> segment.setVectorId(null);
            default -> throw new IllegalArgumentException(issue);
        }

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2, "VECTOR_ONLY");

        assertTrue(result.degraded());
        assertEquals("TEXT", result.strategy());
        if (Set.of("UNKNOWN", "PENDING", "MISSING_VECTOR").contains(issue)) {
            assertNull(result.embeddingModel());
            verifyNoInteractions(embeddings);
        } else {
            assertEquals("emb", result.embeddingModel());
        }
        assertFalse(result.mockEmbedding());
        verifyNoInteractions(vectorStore);
    }

    @Test
    void mockQueryCannotSearchRealIndexAndItsProvenanceSurvivesFallback() {
        when(embeddings.embedTexts(anyList(), isNull()))
                .thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1)), true));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2);

        assertTrue(result.degraded());
        assertTrue(result.mockEmbedding());
        assertEquals("TEXT", result.strategy());
        assertEquals("emb", result.embeddingModel());
        verifyNoInteractions(vectorStore);
    }

    @Test
    void staleVectorIdsCannotBePresentedAsCurrentMaterialChunks() {
        when(embeddings.embedTexts(anyList(), isNull())).thenReturn(new EmbeddingBatchResult("emb", List.of(List.of(0.1))));
        when(vectorStore.searchMaterialSegments(eq(USER_ID), eq(MATERIAL_ID), anyList(), anyInt()))
                .thenReturn(List.of(retrieved(999L, "已删除的旧分块", 0.9)));

        RetrievalResult result = service.retrieve(USER_ID, MATERIAL_ID, "光合作用的场所", 2);

        assertTextFallback(result, "旧分块");
        assertFalse(result.segments().stream().anyMatch(segment -> segment.segmentId() == 999L));
    }

    private void assertTextFallback(RetrievalResult result, String reasonFragment) {
        assertEquals(RetrievalService.MODE_TEXT, result.mode());
        assertEquals(RetrievalService.STRATEGY_TEXT, result.strategy());
        assertTrue(result.degraded());
        assertTrue(result.degradeReason().contains(reasonFragment), result.degradeReason());
        assertTrue(result.degradeReason().contains("数据库文本检索"));
        assertEquals(2L, result.hits().get(0).segment().segmentId(), "文本检索按词面匹配排序");
        assertNull(result.hits().get(0).semanticScore());
        assertTrue(result.hits().get(0).lexicalScore() > 0);
    }

    private MaterialSegment segment(Long id, int segmentNo, String content) {
        MaterialSegment segment = new MaterialSegment();
        segment.setId(id);
        segment.setMaterialId(MATERIAL_ID);
        segment.setSegmentNo(segmentNo);
        segment.setPageNo(segmentNo);
        segment.setSectionTitle("第" + segmentNo + "段");
        segment.setContentText(content);
        segment.setEmbeddingStatus("SUCCESS");
        segment.setEmbeddingMode("LIVE");
        segment.setEmbeddingModel("emb");
        segment.setVectorId(id.toString());
        return segment;
    }

    private RetrievedSegment retrieved(Long id, String content, double score) {
        return new RetrievedSegment(id, id.intValue(), id.intValue(), "第" + id + "段", content, null, score);
    }
}
