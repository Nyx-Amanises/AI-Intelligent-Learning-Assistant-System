package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.util.SharedVectorIndexSupport;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.config.QdrantProperties;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceVectorIndex;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.TextEmbeddingService;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.VectorStoreService.MaterialSegmentVector;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.ai.EmbeddingTaskResultVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * 公共学习资源共享向量索引指针全链路测试：
 * 首次建索引写公共命名空间 -> 后续用户零成本秒级复用 -> 检索按 segmentNo 透明映射 -> 删个人副本不毁共享索引。
 */
class SharedVectorIndexPointerTest {

    @BeforeAll
    static void initMybatisTables() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "shared-vector-test");
        TableInfoHelper.initTableInfo(assistant, StudyMaterial.class);
        TableInfoHelper.initTableInfo(assistant, MaterialSegment.class);
        TableInfoHelper.initTableInfo(assistant, StudyResourceVectorIndex.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void firstSharedResourceEmbeddingWritesToSharedNamespaceAndSecondUserReusesWithoutCallingEmbeddingApi(boolean paged) throws Exception {
        StudyMaterialMapper materials = mock(StudyMaterialMapper.class);
        MaterialSegmentMapper segments = mock(MaterialSegmentMapper.class);
        AiConfigService aiConfig = mock(AiConfigService.class);
        TextEmbeddingService textEmbeddings = mock(TextEmbeddingService.class);
        VectorStoreService vectorStore = mock(VectorStoreService.class);
        StudyResourceVectorIndexMapper sharedIndexMapper = mock(StudyResourceVectorIndexMapper.class);
        DataSource dataSource = mockDataSourceWithEmbeddingColumns();
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        QdrantProperties qdrantProps = new QdrantProperties();
        qdrantProps.setEnabled(true);
        qdrantProps.setBaseUrl("http://qdrant.test:6333");
        qdrantProps.setCollectionName("material_segment_vectors");

        AiConfigService.ResolvedAiConfig liveCfg = new AiConfigService.ResolvedAiConfig(
                true, false, true, true, "DEEPSEEK", "https://api.deepseek.com", "/v1/chat/completions",
                "OPENAI_COMPATIBLE", "https://api.openai.com", "/v1/embeddings",
                "sk-chat", "sk-emb", "deepseek-chat", "text-embedding-3-small"
        );
        when(aiConfig.getResolvedConfig()).thenReturn(liveCfg);

        // 用户 1 导入的公共资源 #55
        StudyMaterial user1Copy = new StudyMaterial();
        user1Copy.setId(101L);
        user1Copy.setUserId(1L);
        user1Copy.setTitle("Hello 算法");
        user1Copy.setParseStatus("SUCCESS");
        user1Copy.setContentHash("hash-hello-algo");
        user1Copy.setChunkStrategy("CHAR_WINDOW_V2");
        user1Copy.setChunkSize(900);
        user1Copy.setChunkOverlap(120);
        user1Copy.setSharedVectorResourceId(55L);
        if (paged) user1Copy.setTotalPages(142);

        MaterialSegment user1Seg = new MaterialSegment();
        user1Seg.setId(1001L);
        user1Seg.setMaterialId(101L);
        user1Seg.setSegmentNo(1);
        user1Seg.setContentText("红黑树是一种自平衡二叉搜索树。");
        user1Seg.setEmbeddingStatus("PENDING");

        when(materials.selectOne(any())).thenReturn(user1Copy);
        when(segments.selectList(any())).thenReturn(List.of(user1Seg));
        when(segments.update(isNull(), any())).thenReturn(1);
        when(sharedIndexMapper.selectById(55L)).thenReturn(null);
        when(textEmbeddings.embedTexts(anyList(), eq("text-embedding-3-small")))
                .thenReturn(new TextEmbeddingService.EmbeddingBatchResult("text-embedding-3-small", List.of(List.of(0.1, 0.2)), false));

        AiEmbeddingServiceImpl embeddingService = new AiEmbeddingServiceImpl(
                materials, segments, aiConfig, textEmbeddings, vectorStore, qdrantProps, dataSource, txManager, sharedIndexMapper
        );

        // 1. 用户 1 首次向量化：写入 Qdrant 公共命名空间 (userId=0, materialId=55, pointId=UUID)，并登记元数据
        EmbeddingTaskResultVO firstResult = embeddingService.prepareMaterialEmbedding(1L, 101L, null, false, 10L);
        assertEquals(1, firstResult.getStoredSegments());
        assertEquals(0, firstResult.getSkippedSegments());

        ArgumentCaptor<List<MaterialSegmentVector>> vectorCaptor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).upsertMaterialSegments(vectorCaptor.capture());
        MaterialSegmentVector uploaded = vectorCaptor.getValue().get(0);
        assertEquals(SharedVectorIndexSupport.SHARED_NAMESPACE_USER_ID, uploaded.userId());
        Long vectorKey = SharedVectorIndexSupport.vectorMaterialId(user1Copy);
        if (paged) assertTrue(vectorKey < 0);
        else assertEquals(55L, vectorKey);
        assertEquals(vectorKey, uploaded.materialId());
        assertEquals(SharedVectorIndexSupport.sharedPointId(vectorKey, 1), uploaded.pointId());

        ArgumentCaptor<StudyResourceVectorIndex> indexCaptor = ArgumentCaptor.forClass(StudyResourceVectorIndex.class);
        verify(sharedIndexMapper).insert(indexCaptor.capture());
        StudyResourceVectorIndex savedIndex = indexCaptor.getValue();
        assertEquals(55L, savedIndex.getResourceId());
        assertEquals("text-embedding-3-small", savedIndex.getEmbeddingModel());
        assertEquals("LIVE", savedIndex.getEmbeddingMode());

        // 2. 用户 2 并发或后续执行向量化：命中 study_resource_vector_index，0 次 Embedding API、0 次 Qdrant 写入
        StudyMaterial user2Copy = new StudyMaterial();
        user2Copy.setId(202L);
        user2Copy.setUserId(2L);
        user2Copy.setTitle("Hello 算法");
        user2Copy.setParseStatus("SUCCESS");
        user2Copy.setContentHash("hash-hello-algo");
        user2Copy.setChunkStrategy("CHAR_WINDOW_V2");
        user2Copy.setChunkSize(900);
        user2Copy.setChunkOverlap(120);
        user2Copy.setSharedVectorResourceId(55L);
        if (paged) user2Copy.setTotalPages(142);

        MaterialSegment user2Seg = new MaterialSegment();
        user2Seg.setId(2001L);
        user2Seg.setMaterialId(202L);
        user2Seg.setSegmentNo(1);
        user2Seg.setContentText("红黑树是一种自平衡二叉搜索树。");
        user2Seg.setEmbeddingStatus("PENDING");

        when(materials.selectOne(any())).thenReturn(user2Copy);
        when(segments.selectList(any())).thenReturn(List.of(user2Seg));
        when(sharedIndexMapper.selectById(55L)).thenReturn(savedIndex);

        TextEmbeddingService secondUserTextEmbeddings = mock(TextEmbeddingService.class);
        VectorStoreService secondUserVectorStore = mock(VectorStoreService.class);
        AiEmbeddingServiceImpl secondService = new AiEmbeddingServiceImpl(
                materials, segments, aiConfig, secondUserTextEmbeddings, secondUserVectorStore,
                qdrantProps, dataSource, txManager, sharedIndexMapper
        );

        EmbeddingTaskResultVO reusedResult = secondService.prepareMaterialEmbedding(2L, 202L, null, false, 11L);
        assertEquals(0, reusedResult.getStoredSegments());
        assertEquals(1, reusedResult.getSkippedSegments());
        assertEquals(SharedVectorIndexSupport.sharedVectorIdLabel(vectorKey, 1), user2Seg.getVectorId());
        verifyNoInteractions(secondUserTextEmbeddings, secondUserVectorStore);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void retrievalQueriesSharedNamespaceAndRemapsToCurrentUsersLocalSegmentId(boolean paged) {
        StudyMaterialService materialService = mock(StudyMaterialService.class);
        MaterialSegmentMapper segmentMapper = mock(MaterialSegmentMapper.class);
        TextEmbeddingService textEmbeddings = mock(TextEmbeddingService.class);
        VectorStoreService vectorStore = mock(VectorStoreService.class);
        QdrantProperties qdrantProps = new QdrantProperties();
        qdrantProps.setEnabled(true);
        qdrantProps.setBaseUrl("http://qdrant.test:6333");

        StudyMaterial user2Copy = new StudyMaterial();
        user2Copy.setId(202L);
        user2Copy.setUserId(2L);
        user2Copy.setTitle("Hello 算法");
        user2Copy.setSharedVectorResourceId(55L);
        if (paged) user2Copy.setTotalPages(142);
        user2Copy.setContentHash("hash-hello-algo");
        Long vectorKey = SharedVectorIndexSupport.vectorMaterialId(user2Copy);
        when(materialService.getOne(any())).thenReturn(user2Copy);

        MaterialSegment localSeg = new MaterialSegment();
        localSeg.setId(2001L);
        localSeg.setMaterialId(202L);
        localSeg.setSegmentNo(1);
        localSeg.setEmbeddingStatus("SUCCESS");
        localSeg.setEmbeddingModel("text-embedding-3-small");
        localSeg.setEmbeddingMode("LIVE");
        localSeg.setVectorId(SharedVectorIndexSupport.sharedVectorIdLabel(vectorKey, 1));
        when(segmentMapper.selectList(any())).thenReturn(List.of(localSeg));

        when(textEmbeddings.embedTexts(anyList(), isNull()))
                .thenReturn(new TextEmbeddingService.EmbeddingBatchResult("text-embedding-3-small", List.of(List.of(0.3, 0.4)), false));
        // 公共命名空间返回的原始 segmentId 是用户 1 的 1001L，但 segmentNo = 1
        when(vectorStore.searchMaterialSegments(eq(0L), eq(vectorKey), anyList(), anyInt()))
                .thenReturn(List.of(new RetrievedSegment(1001L, vectorKey, 1, 142, "7.5 红黑树", "红黑树是一种自平衡二叉搜索树。", null, 0.91)));

        RetrievalServiceImpl retrievalService = new RetrievalServiceImpl(
                materialService, segmentMapper, textEmbeddings, vectorStore, qdrantProps
        );
        RetrievalService.RetrievalResult result = retrievalService.retrieve(2L, 202L, "什么是红黑树", 3,
                RetrievalService.STRATEGY_VECTOR_ONLY);

        assertFalse(result.degraded());
        assertEquals(RetrievalService.MODE_VECTOR, result.mode());
        assertEquals(1, result.hits().size());
        // 映射回用户 2 自己的本地 segmentId=2001L 和 materialId=202L，对下游引用与评测完全透明
        assertEquals(2001L, result.hits().get(0).segment().segmentId());
        assertEquals(202L, result.hits().get(0).segment().materialId());
        verify(vectorStore).searchMaterialSegments(eq(0L), eq(vectorKey), anyList(), anyInt());
    }

    @Test
    void importingPublicResourceWithReadySharedIndexSkipsEmbeddingAndAutoSummaryAndDeletionProtectsSharedVectors() {
        StudyMaterialMapper materialMapper = mock(StudyMaterialMapper.class);
        MaterialSegmentMapper segmentMapper = mock(MaterialSegmentMapper.class);
        VectorStoreService vectorStore = mock(VectorStoreService.class);
        AiTaskService aiTaskService = mock(AiTaskService.class);
        AiConfigService aiConfigService = mock(AiConfigService.class);
        StudyResourceVectorIndexMapper sharedIndexMapper = mock(StudyResourceVectorIndexMapper.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        AiConfigService.ResolvedAiConfig liveCfg = new AiConfigService.ResolvedAiConfig(
                true, false, true, true, "DEEPSEEK", "https://api.deepseek.com", "/v1/chat/completions",
                "OPENAI_COMPATIBLE", "https://api.openai.com", "/v1/embeddings",
                "sk-chat", "sk-emb", "deepseek-chat", "text-embedding-3-small"
        );
        when(aiConfigService.getResolvedConfig(2L)).thenReturn(liveCfg);

        StudyMaterialServiceImpl service = new StudyMaterialServiceImpl(
                segmentMapper, new FileStorageProperties(), vectorStore, aiTaskService, aiConfigService,
                txManager, null, null, sharedIndexMapper
        ) {
            @Override
            public StudyMaterialMapper getBaseMapper() {
                return materialMapper;
            }
        };

        StudyMaterial[] savedHolder = new StudyMaterial[1];
        doAnswer(inv -> {
            StudyMaterial m = inv.getArgument(0);
            m.setId(303L);
            savedHolder[0] = m;
            return 1;
        }).when(materialMapper).insert(any(StudyMaterial.class));

        when(segmentMapper.insert(any(MaterialSegment.class))).thenAnswer(inv -> {
            MaterialSegment s = inv.getArgument(0);
            s.setId(3001L);
            return 1;
        });

        // 预先构造与即将保存的资料完全一致的共享向量元数据
        when(sharedIndexMapper.selectById(55L)).thenAnswer(inv -> {
            StudyResourceVectorIndex idx = new StudyResourceVectorIndex();
            idx.setResourceId(55L);
            idx.setContentHash(savedHolder[0].getContentHash());
            idx.setChunkStrategy(savedHolder[0].getChunkStrategy());
            idx.setChunkSize(savedHolder[0].getChunkSize());
            idx.setChunkOverlap(savedHolder[0].getChunkOverlap());
            idx.setSegmentCount(1);
            idx.setEmbeddingModel("text-embedding-3-small");
            idx.setEmbeddingMode("LIVE");
            idx.setEmbeddingStatus("SUCCESS");
            idx.setVectorUpdatedAt(LocalDateTime.now());
            return idx;
        });
        MaterialSegment persistedSeg = new MaterialSegment();
        persistedSeg.setId(3001L);
        persistedSeg.setMaterialId(303L);
        persistedSeg.setSegmentNo(1);
        when(segmentMapper.selectList(any())).thenReturn(List.of(persistedSeg));
        when(segmentMapper.update(isNull(), any())).thenReturn(1);

        MaterialCreateRequest req = new MaterialCreateRequest();
        req.setTitle("Hello 算法");
        req.setMaterialType("TEXT");
        req.setContentText("红黑树是一种自平衡二叉搜索树，插入最多旋转两次。");
        req.setSharedVectorResourceId(55L);

        Long createdId = service.createTextMaterial(2L, req);
        assertEquals(303L, createdId);
        assertNotNull(savedHolder[0].getSharedVectorResourceId());
        assertEquals(55L, savedHolder[0].getSharedVectorResourceId());
        // 命中共享索引：既不触发 Embedding 任务，也不触发冗余自动摘要任务
        verify(aiTaskService, never()).submitEmbeddingTask(any(), any(), any());
        verify(aiTaskService, never()).submitSummaryTask(any(), any(), any());
        verify(segmentMapper).update(isNull(), any());

        // 用户 2 删除自己的副本时，绝不删除 Qdrant 中的共享向量
        when(materialMapper.selectOne(any(), eq(true))).thenReturn(savedHolder[0]);
        when(materialMapper.selectOne(any())).thenReturn(savedHolder[0]);
        when(materialMapper.deleteById(303L)).thenReturn(1);
        service.deleteMaterial(2L, 303L);
        verify(vectorStore, never()).deleteMaterialSegments(any(), any());
        assertTrue(true);
    }

    private static DataSource mockDataSourceWithEmbeddingColumns() throws Exception {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getCatalog()).thenReturn("ai_learning_assistant");
        when(conn.getMetaData()).thenReturn(meta);
        when(meta.getColumns(any(), any(), any(), any())).thenReturn(rs);
        when(rs.next()).thenReturn(true);
        return ds;
    }
}
