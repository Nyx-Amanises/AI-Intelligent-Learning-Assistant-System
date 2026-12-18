package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.ai.EmbeddingTaskRequest;
import com.aiassistant.learning.dto.rag.RagEvalDatasetCreateRequest;
import com.aiassistant.learning.dto.rag.RagEvalDatasetPageQuery;
import com.aiassistant.learning.dto.rag.RagEvalRunRequest;
import com.aiassistant.learning.dto.rag.RagEvalRunPageQuery;
import com.aiassistant.learning.dto.rag.RagEvalSampleBatchCreateRequest;
import com.aiassistant.learning.dto.rag.RagEvalSampleCreateRequest;
import com.aiassistant.learning.dto.rag.RagEvalSampleUpdateRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.RagEvalDataset;
import com.aiassistant.learning.entity.RagEvalRun;
import com.aiassistant.learning.entity.RagEvalRunItem;
import com.aiassistant.learning.entity.RagEvalSample;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.RagEvalDatasetMapper;
import com.aiassistant.learning.mapper.RagEvalRunItemMapper;
import com.aiassistant.learning.mapper.RagEvalRunMapper;
import com.aiassistant.learning.mapper.RagEvalSampleMapper;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RagEvalService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.RetrievalService.RetrievalResult;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.ai.AiTaskDetailVO;
import com.aiassistant.learning.vo.rag.CmrcImportResultVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.rag.RagEvalDatasetVO;
import com.aiassistant.learning.vo.rag.RagEvalComparisonVO;
import com.aiassistant.learning.vo.rag.RagEvalRunItemVO;
import com.aiassistant.learning.vo.rag.RagEvalRunVO;
import com.aiassistant.learning.vo.rag.RagEvalSampleVO;
import com.aiassistant.learning.vo.rag.RagGenerationEvalVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.aiassistant.learning.context.UserContext;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Comparator;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * RAG 检索评测服务实现。
 *
 * <p>这个类负责三件事：维护评测集和样本、执行检索评测并计算指标、把 CMRC2018 数据导入成可评测资料。</p>
 */
@Service
public class RagEvalServiceImpl implements RagEvalService {

    private static final Logger log = LoggerFactory.getLogger(RagEvalServiceImpl.class);

    /** 默认每个问题检索 5 条结果。 */
    private static final int DEFAULT_LIMIT = 5;
    /** 依据充分性判定阈值（与 RagRetrieveAssistantTool 保持一致）。 */
    private static final double MIN_LEXICAL_EVIDENCE = 0.15D;
    private static final double MIN_SEMANTIC_EVIDENCE = 0.45D;

    /** 评测集 Mapper。 */
    private final RagEvalDatasetMapper datasetMapper;
    /** 评测样本 Mapper。 */
    private final RagEvalSampleMapper sampleMapper;
    /** 评测运行 Mapper。 */
    private final RagEvalRunMapper runMapper;
    /** 评测运行明细 Mapper。 */
    private final RagEvalRunItemMapper runItemMapper;
    /** 资料分段 Mapper，导入 CMRC2018 和校验标注段落时会用到。 */
    private final MaterialSegmentMapper materialSegmentMapper;
    /** 学习资料服务，用于校验资料归属和创建导入资料。 */
    private final StudyMaterialService studyMaterialService;
    /** RAG 检索服务，评测时逐条调用它获取检索结果。 */
    private final RetrievalService retrievalService;
    /** AI 任务服务，导入数据后可选提交向量化任务。 */
    private final AiTaskService aiTaskService;
    /** JSON 工具，用于读写列表字段和解析 CMRC2018 文件。 */
    private final ObjectMapper objectMapper;
    /** 编程式短事务模板，仅用于参数快照建单与结束汇总，避免跨外部 HTTP 调用持锁。 */
    private final TransactionTemplate shortTxTemplate;
    /** 后台评测线程池，复用应用有界 aiTaskExecutor。 */
    private final Executor ragEvalExecutor;
    /** 生成端质量抽检器（类 RAGAs）。 */
    private final RagGenerationEvaluator generationEvaluator;

    public RagEvalServiceImpl(
            RagEvalDatasetMapper datasetMapper,
            RagEvalSampleMapper sampleMapper,
            RagEvalRunMapper runMapper,
            RagEvalRunItemMapper runItemMapper,
            MaterialSegmentMapper materialSegmentMapper,
            StudyMaterialService studyMaterialService,
            RetrievalService retrievalService,
            AiTaskService aiTaskService,
            ObjectMapper objectMapper
    ) {
        this(datasetMapper, sampleMapper, runMapper, runItemMapper, materialSegmentMapper,
                studyMaterialService, retrievalService, aiTaskService, objectMapper, null, Runnable::run,
                new RagGenerationEvaluator(null, null, objectMapper));
    }

    public RagEvalServiceImpl(
            RagEvalDatasetMapper datasetMapper,
            RagEvalSampleMapper sampleMapper,
            RagEvalRunMapper runMapper,
            RagEvalRunItemMapper runItemMapper,
            MaterialSegmentMapper materialSegmentMapper,
            StudyMaterialService studyMaterialService,
            RetrievalService retrievalService,
            AiTaskService aiTaskService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            Executor ragEvalExecutor
    ) {
        this(datasetMapper, sampleMapper, runMapper, runItemMapper, materialSegmentMapper,
                studyMaterialService, retrievalService, aiTaskService, objectMapper, transactionManager, ragEvalExecutor,
                new RagGenerationEvaluator(null, null, objectMapper));
    }

    @Autowired
    public RagEvalServiceImpl(
            RagEvalDatasetMapper datasetMapper,
            RagEvalSampleMapper sampleMapper,
            RagEvalRunMapper runMapper,
            RagEvalRunItemMapper runItemMapper,
            MaterialSegmentMapper materialSegmentMapper,
            StudyMaterialService studyMaterialService,
            RetrievalService retrievalService,
            AiTaskService aiTaskService,
            ObjectMapper objectMapper,
            @Autowired(required = false) PlatformTransactionManager transactionManager,
            @Autowired(required = false) @Qualifier("aiTaskExecutor") Executor ragEvalExecutor,
            @Autowired(required = false) RagGenerationEvaluator generationEvaluator
    ) {
        this.datasetMapper = datasetMapper;
        this.sampleMapper = sampleMapper;
        this.runMapper = runMapper;
        this.runItemMapper = runItemMapper;
        this.materialSegmentMapper = materialSegmentMapper;
        this.studyMaterialService = studyMaterialService;
        this.retrievalService = retrievalService;
        this.aiTaskService = aiTaskService;
        this.objectMapper = objectMapper;
        if (transactionManager != null) {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.shortTxTemplate = template;
        } else {
            this.shortTxTemplate = null;
        }
        this.ragEvalExecutor = ragEvalExecutor == null ? Runnable::run : ragEvalExecutor;
        this.generationEvaluator = generationEvaluator != null
                ? generationEvaluator
                : new RagGenerationEvaluator(null, null, objectMapper);
    }

    /**
     * 创建一个评测集，并确认绑定资料属于当前用户。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalDatasetVO createDataset(Long userId, RagEvalDatasetCreateRequest request) {
        StudyMaterial material = getUserOwnedMaterial(userId, request.getMaterialId());

        RagEvalDataset dataset = new RagEvalDataset();
        dataset.setUserId(userId);
        dataset.setMaterialId(material.getId());
        dataset.setName(request.getName().trim());
        dataset.setDescription(trimToNull(request.getDescription()));
        dataset.setStatus("ACTIVE");
        dataset.setSampleCount(0);
        datasetMapper.insert(dataset);
        return toDatasetVO(dataset, Map.of(material.getId(), material.getTitle()));
    }

    /**
     * 分页查询评测集，支持按资料 ID 和关键字过滤。
     */
    @Override
    public PageVO<RagEvalDatasetVO> pageDatasets(Long userId, RagEvalDatasetPageQuery query) {
        Page<RagEvalDataset> page = new Page<>(query.getCurrent(), query.getSize());
        Page<RagEvalDataset> result = datasetMapper.selectPage(page, new LambdaQueryWrapper<RagEvalDataset>()
                .eq(RagEvalDataset::getUserId, userId)
                .eq(query.getMaterialId() != null, RagEvalDataset::getMaterialId, query.getMaterialId())
                .and(StringUtils.hasText(query.getKeyword()), wrapper -> wrapper
                        .like(RagEvalDataset::getName, query.getKeyword())
                        .or()
                        .like(RagEvalDataset::getDescription, query.getKeyword()))
                .orderByDesc(RagEvalDataset::getCreatedAt));
        Map<Long, String> titleMap = buildMaterialTitleMap(result.getRecords());
        return PageVO.<RagEvalDatasetVO>builder()
                .current(result.getCurrent())
                .size(result.getSize())
                .total(result.getTotal())
                .pages(result.getPages())
                .records(result.getRecords().stream()
                        .map(dataset -> toDatasetVO(dataset, titleMap))
                        .toList())
                .build();
    }

    /**
     * 查询单个评测集详情。
     */
    @Override
    public RagEvalDatasetVO getDataset(Long userId, Long datasetId) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        Map<Long, String> titleMap = buildMaterialTitleMap(List.of(dataset));
        return toDatasetVO(dataset, titleMap);
    }

    /**
     * 删除评测集，并级联删除样本、运行记录和运行明细。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDataset(Long userId, Long datasetId) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        List<RagEvalRun> runs = runMapper.selectList(new LambdaQueryWrapper<RagEvalRun>()
                .eq(RagEvalRun::getDatasetId, dataset.getId())
                .eq(RagEvalRun::getUserId, userId));
        if (!runs.isEmpty()) {
            runItemMapper.delete(new LambdaQueryWrapper<RagEvalRunItem>()
                    .eq(RagEvalRunItem::getDatasetId, dataset.getId())
                    .eq(RagEvalRunItem::getUserId, userId));
            runMapper.deleteBatchIds(runs.stream().map(RagEvalRun::getId).toList());
        }
        sampleMapper.delete(new LambdaQueryWrapper<RagEvalSample>()
                .eq(RagEvalSample::getDatasetId, dataset.getId())
                .eq(RagEvalSample::getUserId, userId));
        datasetMapper.deleteById(dataset.getId());
    }

    /**
     * 批量添加评测样本，添加完成后刷新评测集样本数量。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<RagEvalSampleVO> addSamples(Long userId, Long datasetId, RagEvalSampleBatchCreateRequest request) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        List<RagEvalSampleVO> created = request.getSamples().stream()
                .map(item -> createSample(userId, dataset, item))
                .map(this::toSampleVO)
                .toList();
        refreshSampleCount(dataset);
        return created;
    }

    /**
     * 查询评测集下的全部样本。
     */
    @Override
    public List<RagEvalSampleVO> listSamples(Long userId, Long datasetId) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        return sampleMapper.selectList(new LambdaQueryWrapper<RagEvalSample>()
                        .eq(RagEvalSample::getDatasetId, dataset.getId())
                        .eq(RagEvalSample::getUserId, userId)
                        .orderByAsc(RagEvalSample::getId))
                .stream()
                .map(this::toSampleVO)
                .toList();
    }

    /**
     * 更新样本的查询文本、标注答案和元信息。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalSampleVO updateSample(Long userId, Long datasetId, Long sampleId, RagEvalSampleUpdateRequest request) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        RagEvalSample sample = getUserOwnedSample(userId, dataset.getId(), sampleId);
        Long materialId = request.getMaterialId() == null ? dataset.getMaterialId() : request.getMaterialId();
        boolean answerable = !Boolean.FALSE.equals(request.getAnswerable());
        List<Long> expectedSegments = answerable ? request.getExpectedSegmentIds() : List.of();
        List<Integer> expectedPages = answerable ? request.getExpectedPageNos() : List.of();
        validateSampleTarget(userId, materialId, expectedSegments, expectedPages, answerable);

        sample.setMaterialId(materialId);
        sample.setQueryText(request.getQueryText().trim());
        sample.setAnswerable(answerable);
        sample.setExpectedSegmentIds(writeJson(expectedSegments));
        sample.setExpectedPageNos(writeJson(expectedPages));
        sample.setExpectedKeywords(trimToNull(request.getExpectedKeywords()));
        sample.setTag(trimToNull(request.getTag()));
        sample.setDifficulty(request.getDifficulty() == null ? 3 : request.getDifficulty());
        sample.setSourceType(normalizeSourceType(request.getSourceType()));
        sample.setNote(trimToNull(request.getNote()));
        sampleMapper.updateById(sample);
        return toSampleVO(sample);
    }

    /**
     * 删除单条活跃样本并刷新数量；历史运行保留样本 ID、评测快照和指标。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSample(Long userId, Long datasetId, Long sampleId) {
        RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
        RagEvalSample sample = getUserOwnedSample(userId, dataset.getId(), sampleId);
        if (sampleMapper.deleteById(sample.getId()) == 0) {
            throw new BusinessException(404, "评测样本不存在，请刷新后重试");
        }
        refreshSampleCount(dataset);
    }

    /**
     * 同步执行一次评测运行。
     *
     * <p>刻意拆分为三段：短事务快照建单（释放 FOR SHARE 行锁） -> 非事务逐样本 HTTP 检索评测 -> 短事务汇总落库，
     * 避免在外部 Embedding / Qdrant 调用期间长期占用数据库连接和行锁。</p>
     */
    @Override
    public RagEvalRunVO runDataset(Long userId, Long datasetId, RagEvalRunRequest request) {
        PreparedRun prepared = prepareDatasetRun(userId, datasetId, request);
        return executePreparedRun(prepared);
    }

    /**
     * 异步提交一次评测运行：短事务快照建单后立即返回 RUNNING 记录，逐样本检索在后台线程池推进。
     */
    @Override
    public RagEvalRunVO submitDatasetRun(Long userId, Long datasetId, RagEvalRunRequest request) {
        PreparedRun prepared = prepareDatasetRun(userId, datasetId, request);
        try {
            ragEvalExecutor.execute(() -> executePreparedRunSafely(prepared));
        } catch (RejectedExecutionException exception) {
            markRunAborted(prepared, "评测线程池繁忙，任务未能启动，请稍后重试");
            throw new BusinessException(503, "评测队列繁忙，请稍后再试");
        }
        return toRunVO(prepared.run(), List.of());
    }

    /**
     * 回收上次进程异常退出遗留的 RUNNING 评测记录，避免页面永久显示运行中。
     */
    @Override
    public int recoverInterruptedRuns() {
        return executeInShortTx(() -> runMapper.update(null, new LambdaUpdateWrapper<RagEvalRun>()
                .eq(RagEvalRun::getStatus, "RUNNING")
                .set(RagEvalRun::getStatus, "FAILED")
                .set(RagEvalRun::getFinishedAt, LocalDateTime.now())
                .set(RagEvalRun::getErrorMessage, "服务重启导致评测运行中断，请重新发起评测")));
    }

    private PreparedRun prepareDatasetRun(Long userId, Long datasetId, RagEvalRunRequest request) {
        return executeInShortTx(() -> {
            RagEvalDataset dataset = getUserOwnedDataset(userId, datasetId);
            List<RagEvalSample> samples = selectRunSamples(userId, dataset.getId(), request.getSampleIds());
            if (samples.isEmpty()) {
                throw new BusinessException("评测集暂无样本，请先添加人工标注样本");
            }
            if (!CollectionUtils.isEmpty(request.getSampleIds())
                    && !new HashSet<>(request.getSampleIds()).equals(
                            samples.stream().map(RagEvalSample::getId).collect(java.util.stream.Collectors.toSet()))) {
                throw new BusinessException("指定样本不存在或不属于当前评测集，请刷新后重试");
            }

            int retrievalLimit = resolveLimit(request.getLimit());
            String strategy = StringUtils.hasText(request.getStrategy()) ? request.getStrategy().trim() : "VECTOR_RERANK";
            if (!Set.of("TEXT", "VECTOR_ONLY", "VECTOR_RERANK", "HYBRID_RRF").contains(strategy)) {
                throw new BusinessException("不支持的检索方案");
            }
            if (request.getName() != null && request.getName().length() > 80) {
                throw new BusinessException("方案名称最多80字");
            }
            Map<String, Object> snapshot = buildParameterSnapshot(userId, samples, strategy, retrievalLimit);
            RagEvalRun run = createRunningRun(userId, dataset, samples.size(), retrievalLimit,
                    request.getName(), strategy, snapshot);
            return new PreparedRun(userId, dataset, run, List.copyOf(samples), retrievalLimit);
        });
    }

    private void executePreparedRunSafely(PreparedRun prepared) {
        try {
            executePreparedRun(prepared);
        } catch (Throwable throwable) {
            log.error("后台 RAG 评测运行失败 runId={} datasetId={}",
                    prepared.run().getId(), prepared.dataset().getId(), throwable);
        } finally {
            UserContext.clear();
        }
    }

    private RagEvalRunVO executePreparedRun(PreparedRun prepared) {
        RagEvalRun run = prepared.run();
        List<EvaluatedSample> evaluatedSamples = new ArrayList<>(prepared.samples().size());
        int evaluatedCount = 0;
        int failedCount = 0;
        try {
            for (RagEvalSample sample : prepared.samples()) {
                EvaluatedSample evaluated = evaluateSample(prepared.userId(), run, sample, prepared.retrievalLimit());
                evaluatedSamples.add(evaluated);
                if (StringUtils.hasText(evaluated.item().getErrorMessage())) {
                    failedCount++;
                } else {
                    evaluatedCount++;
                }
                updateRunProgress(run.getId(), evaluatedCount, failedCount);
            }
            completeRun(prepared, evaluatedSamples);
            List<RagEvalRunItem> runItems = evaluatedSamples.stream().map(EvaluatedSample::item).toList();
            return toRunVO(run, runItems);
        } catch (Throwable throwable) {
            markRunAborted(prepared, "评测执行异常中断：" + truncate(throwable.getMessage(), 500));
            throw throwable;
        }
    }

    private void updateRunProgress(Long runId, int evaluatedSamples, int failedSamples) {
        if (runId == null) {
            return;
        }
        runMapper.update(null, new LambdaUpdateWrapper<RagEvalRun>()
                .eq(RagEvalRun::getId, runId)
                .eq(RagEvalRun::getStatus, "RUNNING")
                .set(RagEvalRun::getEvaluatedSamples, evaluatedSamples)
                .set(RagEvalRun::getFailedSamples, failedSamples));
    }

    private void completeRun(PreparedRun prepared, List<EvaluatedSample> evaluatedSamples) {
        executeInShortTx(() -> {
            RagEvalRun run = prepared.run();
            RagEvalDataset dataset = prepared.dataset();
            finishRun(run, evaluatedSamples);
            dataset.setLastRunId(run.getId());
            dataset.setLastRunAt(run.getFinishedAt());
            datasetMapper.updateById(dataset);
            return null;
        });
    }

    private void markRunAborted(PreparedRun prepared, String errorMessage) {
        try {
            executeInShortTx(() -> {
                RagEvalRun run = prepared.run();
                run.setStatus("FAILED");
                run.setFinishedAt(LocalDateTime.now());
                run.setErrorMessage(truncate(errorMessage, 1500));
                runMapper.updateById(run);
                return null;
            });
        } catch (Exception exception) {
            log.error("标记中断 RAG 评测失败 runId={}", prepared.run().getId(), exception);
        }
    }

    private <T> T executeInShortTx(Supplier<T> action) {
        if (shortTxTemplate == null) {
            return action.get();
        }
        return shortTxTemplate.execute(status -> action.get());
    }

    private record PreparedRun(
            Long userId,
            RagEvalDataset dataset,
            RagEvalRun run,
            List<RagEvalSample> samples,
            int retrievalLimit
    ) {
    }

    /**
     * 查询一次评测运行，以及它包含的所有样本明细。
     */
    @Override
    public RagEvalRunVO getRun(Long userId, Long runId) {
        RagEvalRun run = runMapper.selectOne(new LambdaQueryWrapper<RagEvalRun>()
                .eq(RagEvalRun::getId, runId)
                .eq(RagEvalRun::getUserId, userId)
                .last("limit 1"));
        if (run == null) {
            throw new BusinessException(404, "评测运行记录不存在");
        }
        List<RagEvalRunItem> items = runItemMapper.selectList(new LambdaQueryWrapper<RagEvalRunItem>()
                .eq(RagEvalRunItem::getRunId, run.getId())
                .eq(RagEvalRunItem::getUserId, userId)
                .orderByAsc(RagEvalRunItem::getId));
        return toRunVO(run, items);
    }

    /**
     * 对已完成的评测运行执行生成端质量抽检（类 RAGAs），并持久化结果快照。
     */
    @Override
    public RagGenerationEvalVO evaluateRunGeneration(Long userId, Long runId, Integer sampleLimit) {
        RagEvalRun run = runMapper.selectOne(new LambdaQueryWrapper<RagEvalRun>()
                .eq(RagEvalRun::getId, runId)
                .eq(RagEvalRun::getUserId, userId)
                .last("limit 1"));
        if (run == null) {
            throw new BusinessException(404, "评测运行记录不存在");
        }
        if ("RUNNING".equalsIgnoreCase(run.getStatus())) {
            throw new BusinessException(409, "评测仍在运行中，请等待检索完成后再执行生成端抽检");
        }
        List<RagEvalRunItem> items = runItemMapper.selectList(new LambdaQueryWrapper<RagEvalRunItem>()
                .eq(RagEvalRunItem::getRunId, run.getId())
                .eq(RagEvalRunItem::getUserId, userId)
                .orderByAsc(RagEvalRunItem::getId));
        if (items.isEmpty()) {
            throw new BusinessException("该次评测运行没有可抽检的样本明细");
        }
        int limit = sampleLimit == null ? 10 : Math.max(1, Math.min(20, sampleLimit));
        RagGenerationEvalVO evalResult = generationEvaluator.evaluate(userId, items, limit);
        String evalJson = writeJson(evalResult);
        executeInShortTx(() -> {
            runMapper.update(null, new LambdaUpdateWrapper<RagEvalRun>()
                    .eq(RagEvalRun::getId, run.getId())
                    .eq(RagEvalRun::getUserId, userId)
                    .set(RagEvalRun::getGenerationEvalJson, evalJson));
            return null;
        });
        return evalResult;
    }

    @Override
    public PageVO<RagEvalRunVO> pageRuns(Long userId, Long datasetId, RagEvalRunPageQuery query) {
        getUserOwnedDataset(userId, datasetId);
        long current = query.getCurrent() == null ? 1 : Math.max(1, query.getCurrent());
        long size = query.getSize() == null ? 10 : Math.max(1, Math.min(50, query.getSize()));
        Page<RagEvalRun> page = runMapper.selectPage(new Page<>(current, size), new LambdaQueryWrapper<RagEvalRun>()
                .eq(RagEvalRun::getUserId, userId).eq(RagEvalRun::getDatasetId, datasetId)
                .orderByDesc(RagEvalRun::getId));
        return PageVO.<RagEvalRunVO>builder().current(page.getCurrent()).size(page.getSize())
                .total(page.getTotal()).pages(page.getPages())
                .records(page.getRecords().stream().map(run -> toRunVO(run, List.of())).toList()).build();
    }

    @Override
    public RagEvalComparisonVO compareRuns(Long userId, Long datasetId, List<Long> runIds) {
        getUserOwnedDataset(userId, datasetId);
        if (runIds == null || runIds.size() < 2 || runIds.size() > 3 || runIds.stream().anyMatch(Objects::isNull)
                || new HashSet<>(runIds).size() != runIds.size()) {
            throw new BusinessException("请选择同一评测集的2到3条不同运行记录");
        }
        List<RagEvalRunVO> runs = runIds.stream().map(id -> getRun(userId, id)).toList();
        if (runs.stream().anyMatch(run -> !datasetId.equals(run.getDatasetId()))) {
            throw new BusinessException(404, "评测运行记录不属于当前评测集");
        }
        List<String> reasons = new ArrayList<>();
        if (runs.stream().anyMatch(run -> run.getParameterSnapshot() == null
                || run.getParameterSnapshot().get("sampleFingerprint") == null
                || run.getParameterSnapshot().get("corpusFingerprint") == null)) {
            reasons.add("部分历史运行未记录参数和样本快照，只能并排查看，不能确认实验条件一致");
        } else {
            if (runs.stream().map(run -> run.getParameterSnapshot().get("version")).distinct().count() > 1) {
                reasons.add("检索实现版本不同，参数解释和评分逻辑可能已变化");
            }
            if (runs.stream().map(run -> run.getParameterSnapshot().get("sampleFingerprint")).distinct().count() > 1) {
                reasons.add("样本范围、问题或标准标注不同，请用相同样本重新运行");
            }
            if (runs.stream().map(run -> run.getParameterSnapshot().get("corpusFingerprint")).distinct().count() > 1) {
                reasons.add("资料原文不同或历史原文无法确认一致，分数变化不能单独归因于检索方案");
            }
        }
        if (runs.stream().anyMatch(run -> !"SUCCESS".equals(run.getStatus()))) {
            reasons.add("包含未完成或有失败样本的运行，请先解决失败原因");
        }
        if (runs.stream().anyMatch(run -> !Boolean.FALSE.equals(run.getMockEmbedding()))) {
            reasons.add("包含模拟向量或未记录向量来源的运行，不能作为真实检索质量依据");
        }
        if (runs.stream().anyMatch(run -> run.getDegradedSamples() == null || run.getDegradedSamples() > 0)) {
            reasons.add("包含检索降级或未记录降级情况的运行，实际方案可能与所选方案不同");
        }
        if (runs.stream().map(RagEvalRunVO::getRetrievalLimit).distinct().count() > 1) {
            reasons.add("Top K 不同，只能比较各自充分召回范围内的指标");
        }
        return RagEvalComparisonVO.builder().runs(runs).comparable(reasons.isEmpty()).reasons(reasons).build();
    }

    /** 在实际运行前保存所有样本涉及的资料版本，不能用评测集的主资料冒充整个运行。 */
    private Map<String, Object> buildParameterSnapshot(Long userId, List<RagEvalSample> samples,
            String strategy, int limit) {
        List<Map<String, Object>> materials = new ArrayList<>();
        List<Map<String, Object>> corpus = new ArrayList<>();
        for (Long materialId : samples.stream().map(RagEvalSample::getMaterialId).distinct().sorted().toList()) {
            // 同一事务内防止重新解析替换原文/分块；按 ID 顺序取共享锁，避免多资料运行交叉等待。
            StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, userId)
                    .last("limit 1 for share"));
            if (material == null) throw new BusinessException(404, "资料不存在");
            List<MaterialSegment> segments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                    .select(MaterialSegment::getId, MaterialSegment::getSegmentNo, MaterialSegment::getPageNo,
                            MaterialSegment::getContentText, MaterialSegment::getSectionTitle,
                            MaterialSegment::getEmbeddingModel, MaterialSegment::getEmbeddingStatus)
                    .eq(MaterialSegment::getMaterialId, materialId).orderByAsc(MaterialSegment::getSegmentNo)
                    .last("for share"));
            Set<Long> segmentIds = segments.stream().map(MaterialSegment::getId).collect(java.util.stream.Collectors.toSet());
            Set<Integer> pages = segments.stream().map(MaterialSegment::getPageNo).filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            for (RagEvalSample sample : samples) {
                if (!materialId.equals(sample.getMaterialId())) continue;
                if (Boolean.FALSE.equals(sample.getAnswerable())) {
                    continue;
                }
                List<Long> expectedIds = parseLongList(sample.getExpectedSegmentIds());
                List<Integer> expectedPages = parseIntList(sample.getExpectedPageNos());
                if ((expectedIds.isEmpty() && expectedPages.isEmpty()) || !segmentIds.containsAll(expectedIds)
                        || !pages.containsAll(expectedPages)) {
                    throw new BusinessException(409, "样本 #" + sample.getId()
                            + " 的标准片段或页码已失效，请在重新分块后更新标注再运行");
                }
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("materialId", materialId);
            entry.put("title", material.getTitle());
            entry.put("chunkStrategy", StringUtils.hasText(material.getChunkStrategy()) ? material.getChunkStrategy() : "UNKNOWN");
            entry.put("chunkSize", material.getChunkSize());
            entry.put("chunkOverlap", material.getChunkOverlap());
            entry.put("segmentCount", segments.size());
            entry.put("contentHash", material.getContentHash());
            String segmentHash = fingerprint(segments.stream().map(segment -> java.util.Arrays.asList(
                    segment.getId(), segment.getPageNo(), segment.getSectionTitle(), segment.getContentText())).toList());
            entry.put("segmentHash", segmentHash);
            entry.put("indexModels", segments.stream().map(MaterialSegment::getEmbeddingModel)
                    .filter(StringUtils::hasText).distinct().sorted().toList());
            entry.put("indexedSegments", segments.stream().filter(s -> "SUCCESS".equals(s.getEmbeddingStatus())).count());
            materials.add(entry);
            corpus.add(Map.of("materialId", materialId, "content", StringUtils.hasText(material.getContentHash())
                    ? material.getContentHash() : "segments:" + segmentHash));
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("version", "retrieval-v2");
        snapshot.put("strategy", strategy);
        snapshot.put("limit", limit);
        if ("TEXT".equals(strategy) || "VECTOR_RERANK".equals(strategy)) {
            snapshot.put("lexicalWeight", 0.90);
            snapshot.put("titleBoost", 0.12);
            snapshot.put("exactBoost", 0.18);
        }
        if ("VECTOR_RERANK".equals(strategy)) {
            snapshot.put("oversampleFactor", 3);
            snapshot.put("minCandidates", 12);
            snapshot.put("semanticWeight", 0.72);
        }
        if ("HYBRID_RRF".equals(strategy)) {
            snapshot.put("oversampleFactor", 3);
            snapshot.put("minCandidates", 12);
            snapshot.put("bm25K1", 1.5);
            snapshot.put("bm25B", 0.75);
            snapshot.put("rrfK", 60);
        }
        snapshot.put("materials", materials);
        snapshot.put("sampleFingerprint", fingerprint(samples.stream().sorted(Comparator.comparing(RagEvalSample::getId))
                .map(sample -> java.util.Arrays.asList(sample.getId(), sample.getMaterialId(), sample.getQueryText(),
                        !Boolean.FALSE.equals(sample.getAnswerable()),
                        parseLongList(sample.getExpectedSegmentIds()).stream().sorted().toList(),
                        parseIntList(sample.getExpectedPageNos()).stream().sorted().toList())).toList()));
        snapshot.put("corpusFingerprint", fingerprint(corpus));
        return snapshot;
    }

    private String fingerprint(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                            .writeValueAsBytes(value)));
        } catch (NoSuchAlgorithmException | JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * 导入 CMRC2018 数据集。
     *
     * <p>导入时会创建一份学习资料，把 context 写入资料分段，再把 question 写入评测样本。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CmrcImportResultVO importCmrc2018(
            Long userId,
            MultipartFile file,
            String materialTitle,
            String datasetName,
            String splitName,
            Integer maxSamples,
            Boolean submitEmbeddingTask
    ) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("CMRC2018 数据文件不能为空");
        }

        String normalizedSplitName = StringUtils.hasText(splitName) ? splitName.trim() : "dev";
        int resolvedMaxSamples = resolveImportSampleLimit(maxSamples);
        String content = readUploadText(file);
        List<CmrcParagraph> paragraphs = parseCmrcParagraphs(content);
        if (paragraphs.isEmpty()) {
            throw new BusinessException("没有从文件中解析到 CMRC2018 段落");
        }

        LinkedHashMap<String, CmrcContextDraft> contextMap = new LinkedHashMap<>();
        List<CmrcSampleDraft> sampleDrafts = buildCmrcSampleDrafts(paragraphs, contextMap, resolvedMaxSamples);
        if (sampleDrafts.isEmpty()) {
            throw new BusinessException("没有从文件中解析到可导入的问题样本");
        }

        String resolvedMaterialTitle = StringUtils.hasText(materialTitle)
                ? materialTitle.trim()
                : "CMRC2018 " + normalizedSplitName + " 阅读理解语料";
        String resolvedDatasetName = StringUtils.hasText(datasetName)
                ? datasetName.trim()
                : "CMRC2018 " + normalizedSplitName + " RAG评测集";

        StudyMaterial material = new StudyMaterial();
        material.setUserId(userId);
        material.setTitle(resolvedMaterialTitle);
        material.setMaterialType("TEXT");
        material.setSourceType("IMPORT");
        material.setParseStatus("SUCCESS");
        material.setSummaryStatus("PENDING");
        material.setDifficultyLevel(3);
        material.setTags("CMRC2018,RAG评测,中文阅读理解");
        material.setTotalCharacters(contextMap.values().stream()
                .map(CmrcContextDraft::context)
                .mapToInt(String::length)
                .sum());
        material.setDeleted(0);
        material.setChunkStrategy("ORIGINAL_CONTEXT");
        material.setContentHash(fingerprint(contextMap.values().stream().map(CmrcContextDraft::context).toList()));
        studyMaterialService.save(material);

        int segmentNo = 1;
        for (CmrcContextDraft contextDraft : contextMap.values()) {
            MaterialSegment segment = new MaterialSegment();
            segment.setMaterialId(material.getId());
            segment.setSegmentNo(segmentNo);
            segment.setSectionTitle(buildCmrcSectionTitle(normalizedSplitName, contextDraft, segmentNo));
            segment.setContentText(contextDraft.context());
            segment.setTokenEstimate(Math.max(1, contextDraft.context().length() / 4));
            segment.setKeywords("CMRC2018");
            segment.setEmbeddingStatus("PENDING");
            materialSegmentMapper.insert(segment);
            contextDraft.setSegmentId(segment.getId());
            segmentNo++;
        }

        RagEvalDataset dataset = new RagEvalDataset();
        dataset.setUserId(userId);
        dataset.setMaterialId(material.getId());
        dataset.setName(resolvedDatasetName);
        dataset.setDescription("从 CMRC2018 " + normalizedSplitName + " 数据导入，样本自动标注到对应 context 分段。");
        dataset.setStatus("ACTIVE");
        dataset.setSampleCount(0);
        datasetMapper.insert(dataset);

        for (CmrcSampleDraft sampleDraft : sampleDrafts) {
            RagEvalSample sample = new RagEvalSample();
            sample.setDatasetId(dataset.getId());
            sample.setUserId(userId);
            sample.setMaterialId(material.getId());
            sample.setQueryText(sampleDraft.question());
            sample.setExpectedSegmentIds(writeJson(List.of(sampleDraft.context().segmentId())));
            sample.setAnswerable(true);
            sample.setExpectedKeywords(joinAnswers(sampleDraft.answerTexts()));
            sample.setTag("CMRC2018");
            sample.setDifficulty(3);
            sample.setSourceType("IMPORTED");
            sample.setNote(buildCmrcSampleNote(normalizedSplitName, sampleDraft));
            sampleMapper.insert(sample);
        }
        refreshSampleCount(dataset);

        AiTaskDetailVO embeddingTask = null;
        if (Boolean.TRUE.equals(submitEmbeddingTask)) {
            EmbeddingTaskRequest embeddingTaskRequest = new EmbeddingTaskRequest();
            embeddingTaskRequest.setForceRegenerate(false);
            embeddingTask = aiTaskService.submitEmbeddingTask(userId, material.getId(), embeddingTaskRequest);
        }

        return CmrcImportResultVO.builder()
                .materialId(material.getId())
                .materialTitle(material.getTitle())
                .datasetId(dataset.getId())
                .datasetName(dataset.getName())
                .segmentCount(contextMap.size())
                .sampleCount(sampleDrafts.size())
                .embeddingTaskId(embeddingTask == null ? null : embeddingTask.getId())
                .build();
    }

    /**
     * 根据请求创建单条评测样本。
     */
    private RagEvalSample createSample(Long userId, RagEvalDataset dataset, RagEvalSampleCreateRequest request) {
        Long materialId = request.getMaterialId() == null ? dataset.getMaterialId() : request.getMaterialId();
        boolean answerable = !Boolean.FALSE.equals(request.getAnswerable());
        List<Long> expectedSegments = answerable ? request.getExpectedSegmentIds() : List.of();
        List<Integer> expectedPages = answerable ? request.getExpectedPageNos() : List.of();
        validateSampleTarget(userId, materialId, expectedSegments, expectedPages, answerable);

        RagEvalSample sample = new RagEvalSample();
        sample.setDatasetId(dataset.getId());
        sample.setUserId(userId);
        sample.setMaterialId(materialId);
        sample.setQueryText(request.getQueryText().trim());
        sample.setAnswerable(answerable);
        sample.setExpectedSegmentIds(writeJson(expectedSegments));
        sample.setExpectedPageNos(writeJson(expectedPages));
        sample.setExpectedKeywords(trimToNull(request.getExpectedKeywords()));
        sample.setTag(trimToNull(request.getTag()));
        sample.setDifficulty(request.getDifficulty() == null ? 3 : request.getDifficulty());
        sample.setSourceType(normalizeSourceType(request.getSourceType()));
        sample.setNote(trimToNull(request.getNote()));
        sampleMapper.insert(sample);
        return sample;
    }

    /**
     * 校验样本标注是否有效。
     *
     * <p>有答案样本至少需要标注相关段落或相关页码；无答案负样本允许不标注段落与页码，专门用于依据不足拒答测试。</p>
     */
    private void validateSampleTarget(
            Long userId,
            Long materialId,
            List<Long> expectedSegmentIds,
            List<Integer> expectedPageNos,
            boolean answerable
    ) {
        getUserOwnedMaterial(userId, materialId);
        if (!answerable) {
            return;
        }
        boolean hasSegments = !CollectionUtils.isEmpty(expectedSegmentIds);
        boolean hasPages = !CollectionUtils.isEmpty(expectedPageNos);
        if (!hasSegments && !hasPages) {
            throw new BusinessException("有答案评测样本至少需要标注相关段落ID或相关页码");
        }
        if (hasPages && expectedPageNos.stream().anyMatch(pageNo -> pageNo == null || pageNo <= 0)) {
            throw new BusinessException("相关页码必须大于0");
        }
        if (hasSegments) {
            long matchedCount = materialSegmentMapper.selectCount(new LambdaQueryWrapper<MaterialSegment>()
                    .eq(MaterialSegment::getMaterialId, materialId)
                    .in(MaterialSegment::getId, expectedSegmentIds));
            if (matchedCount != new HashSet<>(expectedSegmentIds).size()) {
                throw new BusinessException("存在不属于当前资料的相关段落ID");
            }
        }
    }

    /**
     * 创建一条处于 RUNNING 状态的评测运行记录。
     */
    private RagEvalRun createRunningRun(Long userId, RagEvalDataset dataset, int sampleCount, int retrievalLimit,
            String name, String strategy, Map<String, Object> snapshot) {
        LocalDateTime now = LocalDateTime.now();
        RagEvalRun run = new RagEvalRun();
        run.setDatasetId(dataset.getId());
        run.setUserId(userId);
        run.setMaterialId(dataset.getMaterialId());
        run.setStatus("RUNNING");
        run.setRetrievalLimit(retrievalLimit);
        run.setName(trimToNull(name));
        run.setStrategy(strategy);
        run.setParameterSnapshotJson(writeJson(snapshot));
        run.setTotalSamples(sampleCount);
        run.setEvaluatedSamples(0);
        run.setFailedSamples(0);
        run.setStartedAt(now);
        runMapper.insert(run);
        return run;
    }

    /**
     * 评测单条样本。
     *
     * <p>这里会执行真实检索，保存返回的段落和页码，并计算 hitRank、MRR 所需的 reciprocalRank 和 Recall@K。
     * 同时记下本条样本是否降级为文本检索、是否使用了 Mock 向量，供运行摘要提示。</p>
     */
    private EvaluatedSample evaluateSample(Long userId, RagEvalRun run, RagEvalSample sample, int retrievalLimit) {
        long startTime = System.currentTimeMillis();
        boolean answerable = !Boolean.FALSE.equals(sample.getAnswerable());
        RagEvalRunItem item = new RagEvalRunItem();
        item.setRunId(run.getId());
        item.setDatasetId(run.getDatasetId());
        item.setSampleId(sample.getId());
        item.setUserId(userId);
        item.setMaterialId(sample.getMaterialId());
        item.setQueryText(sample.getQueryText());
        item.setAnswerable(answerable);
        item.setExpectedSegmentIds(sample.getExpectedSegmentIds());
        item.setExpectedPageNos(sample.getExpectedPageNos());
        String degradeReason = null;
        boolean mockEmbedding = false;

        try {
            // 调用 RAG 检索服务，得到按相关性排序后的候选分段。
            RetrievalResult retrieval = retrievalService.retrieve(
                    userId,
                    sample.getMaterialId(),
                    sample.getQueryText(),
                    retrievalLimit,
                    run.getStrategy()
            );
            degradeReason = retrieval.degraded() ? retrieval.degradeReason() : null;
            mockEmbedding = retrieval.mockEmbedding();
            item.setActualStrategy(retrieval.strategy());
            item.setMockEmbedding(mockEmbedding);
            item.setQueryEmbeddingModel(retrieval.embeddingModel());
            item.setDegradeReason(degradeReason);
            item.setRetrievedSnapshotJson(writeJson(retrieval.hits()));
            List<RetrievedSegment> retrieved = retrieval.segments();
            List<Long> retrievedSegmentIds = retrieved.stream().map(RetrievedSegment::segmentId).toList();
            List<Integer> retrievedPageNos = retrieved.stream().map(RetrievedSegment::pageNo).filter(Objects::nonNull).toList();

            item.setRetrievedSegmentIds(writeJson(retrievedSegmentIds));
            item.setRetrievedPageNos(writeJson(retrievedPageNos));
            item.setSufficientEvidence(hasSufficientEvidence(retrieval));
            item.setTopScore(retrieval.hits().isEmpty() ? 0D : retrieval.hits().get(0).relevanceScore());

            if (answerable) {
                List<Long> expectedSegmentIds = parseLongList(sample.getExpectedSegmentIds());
                List<Integer> expectedPageNos = parseIntList(sample.getExpectedPageNos());
                item.setHitRank(findHitRank(retrieved, expectedSegmentIds, expectedPageNos));
                item.setReciprocalRank(item.getHitRank() == null ? 0D : 1D / item.getHitRank());
                item.setRecallAt1(computeRecallAtK(retrieved, expectedSegmentIds, expectedPageNos, 1));
                item.setRecallAt3(computeRecallAtK(retrieved, expectedSegmentIds, expectedPageNos, 3));
                item.setRecallAt5(computeRecallAtK(retrieved, expectedSegmentIds, expectedPageNos, 5));
            } else {
                // 无答案样本不参与有答案指标（Hit/Recall/MRR），单独考察依据不足提示触发率。
                item.setHitRank(null);
                item.setReciprocalRank(null);
                item.setRecallAt1(null);
                item.setRecallAt3(null);
                item.setRecallAt5(null);
            }
        } catch (Exception exception) {
            item.setErrorMessage(truncate(exception.getMessage(), 1500));
            if (answerable) {
                item.setReciprocalRank(0D);
                item.setRecallAt1(0D);
                item.setRecallAt3(0D);
                item.setRecallAt5(0D);
            }
        } finally {
            item.setLatencyMs(System.currentTimeMillis() - startTime);
            runItemMapper.insert(item);
        }
        return new EvaluatedSample(item, degradeReason, mockEmbedding);
    }

    private boolean hasSufficientEvidence(RetrievalResult retrieval) {
        if (retrieval == null || retrieval.hits() == null || retrieval.hits().isEmpty()) {
            return false;
        }
        return retrieval.hits().stream().anyMatch(hit ->
                hit.lexicalScore() >= MIN_LEXICAL_EVIDENCE
                        || (!retrieval.mockEmbedding()
                                && hit.semanticScore() != null
                                && hit.semanticScore() >= MIN_SEMANTIC_EVIDENCE));
    }

    /**
     * 单条样本的评测结果，附带本次检索的降级与 Mock 情况。
     */
    private record EvaluatedSample(RagEvalRunItem item, String degradeReason, boolean mockEmbedding) {
    }

    /**
     * 汇总本次运行的整体指标，并把运行状态从 RUNNING 改成最终状态。
     *
     * <p>如果有样本降级成了数据库文本检索，或者用的是 Mock 向量，运行摘要里会写明：
     * 这类结果不能当作向量检索的效果来引用。</p>
     */
    private void finishRun(RagEvalRun run, List<EvaluatedSample> evaluatedSamples) {
        List<RagEvalRunItem> runItems = evaluatedSamples.stream().map(EvaluatedSample::item).toList();
        int total = runItems.size();
        int failed = (int) runItems.stream().filter(item -> StringUtils.hasText(item.getErrorMessage())).count();
        int evaluated = total - failed;
        run.setEvaluatedSamples(evaluated);
        run.setFailedSamples(failed);
        Map<String, Object> snapshot = parseObject(run.getParameterSnapshotJson());
        if (snapshot != null) {
            snapshot.put("queryModels", runItems.stream().map(RagEvalRunItem::getQueryEmbeddingModel)
                    .filter(StringUtils::hasText).distinct().sorted().toList());
            run.setParameterSnapshotJson(writeJson(snapshot));
        }
        run.setActualStrategiesJson(writeJson(runItems.stream().map(RagEvalRunItem::getActualStrategy)
                .filter(Objects::nonNull).distinct().sorted().toList()));
        run.setMockEmbedding(evaluatedSamples.stream().anyMatch(EvaluatedSample::mockEmbedding));
        run.setDegradedSamples((int) evaluatedSamples.stream().filter(item -> StringUtils.hasText(item.degradeReason())).count());

        // 有答案样本用于计算 Hit@K / Recall@K / MRR；无答案负样本单独统计“依据不足提示触发率”。
        List<RagEvalRunItem> answerableItems = runItems.stream()
                .filter(item -> !Boolean.FALSE.equals(item.getAnswerable()))
                .toList();
        List<RagEvalRunItem> unanswerableEvaluated = runItems.stream()
                .filter(item -> Boolean.FALSE.equals(item.getAnswerable()) && !StringUtils.hasText(item.getErrorMessage()))
                .toList();
        int unanswerableTotal = (int) runItems.stream()
                .filter(item -> Boolean.FALSE.equals(item.getAnswerable()))
                .count();
        run.setUnanswerableSamples(unanswerableTotal);
        if (unanswerableEvaluated.isEmpty()) {
            run.setInsufficientEvidenceRate(null);
        } else {
            long triggered = unanswerableEvaluated.stream()
                    .filter(item -> Boolean.FALSE.equals(item.getSufficientEvidence()))
                    .count();
            run.setInsufficientEvidenceRate((double) triggered / unanswerableEvaluated.size());
        }

        run.setHitAt1(computeHitAtK(answerableItems, 1));
        run.setHitAt3(computeHitAtK(answerableItems, 3));
        run.setHitAt5(computeHitAtK(answerableItems, 5));
        run.setRecallAt1(average(answerableItems.stream().map(RagEvalRunItem::getRecallAt1).toList()));
        run.setRecallAt3(average(answerableItems.stream().map(RagEvalRunItem::getRecallAt3).toList()));
        run.setRecallAt5(average(answerableItems.stream().map(RagEvalRunItem::getRecallAt5).toList()));
        run.setMrr(average(answerableItems.stream().map(RagEvalRunItem::getReciprocalRank).toList()));
        run.setAvgLatencyMs(average(runItems.stream()
                .map(RagEvalRunItem::getLatencyMs)
                .filter(Objects::nonNull)
                .map(Long::doubleValue)
                .toList()));
        run.setStatus(failed == 0 ? "SUCCESS" : evaluated > 0 ? "PARTIAL_FAILED" : "FAILED");
        run.setFinishedAt(LocalDateTime.now());
        run.setErrorMessage(buildRunNotice(failed, evaluatedSamples));
        runMapper.updateById(run);
    }

    /**
     * 组装运行摘要：失败样本数、降级为文本检索的样本数及原因、是否使用了 Mock 向量。
     *
     * @return 没有需要提示的情况时返回 null
     */
    private String buildRunNotice(int failed, List<EvaluatedSample> evaluatedSamples) {
        List<String> notices = new ArrayList<>();
        if (failed > 0) {
            notices.add("有 " + failed + " 条样本评测失败，请查看运行明细");
        }
        List<String> degradeReasons = evaluatedSamples.stream()
                .map(EvaluatedSample::degradeReason)
                .filter(StringUtils::hasText)
                .toList();
        if (!degradeReasons.isEmpty()) {
            notices.add("有 " + degradeReasons.size() + " 条样本的检索降级为数据库文本检索（"
                    + String.join("；", new LinkedHashSet<>(degradeReasons))
                    + "），本次指标不代表向量检索效果");
        }
        if (evaluatedSamples.stream().anyMatch(EvaluatedSample::mockEmbedding)) {
            notices.add("本次使用 Mock 演示向量，指标只能验证流程，不能作为检索质量的实验依据");
        }
        return notices.isEmpty() ? null : String.join("。", notices);
    }

    /**
     * 选择本次要评测的样本。
     *
     * <p>如果请求指定了 sampleIds，就只评测这些样本；否则评测整个评测集。</p>
     */
    private List<RagEvalSample> selectRunSamples(Long userId, Long datasetId, List<Long> sampleIds) {
        return sampleMapper.selectList(new LambdaQueryWrapper<RagEvalSample>()
                .eq(RagEvalSample::getDatasetId, datasetId)
                .eq(RagEvalSample::getUserId, userId)
                .in(!CollectionUtils.isEmpty(sampleIds), RagEvalSample::getId, sampleIds)
                .orderByAsc(RagEvalSample::getId));
    }

    /**
     * 找出第一次命中的排名。
     *
     * <p>命中规则有两种：检索结果分段 ID 在期望分段内，或者检索结果页码在期望页码内。</p>
     */
    private Integer findHitRank(
            List<RetrievedSegment> retrieved,
            List<Long> expectedSegmentIds,
            List<Integer> expectedPageNos
    ) {
        Set<Long> expectedSegmentSet = new HashSet<>(expectedSegmentIds);
        Set<Integer> expectedPageSet = new HashSet<>(expectedPageNos);
        for (int index = 0; index < retrieved.size(); index++) {
            RetrievedSegment segment = retrieved.get(index);
            boolean segmentHit = !expectedSegmentSet.isEmpty() && expectedSegmentSet.contains(segment.segmentId());
            boolean pageHit = !expectedPageSet.isEmpty() && expectedPageSet.contains(segment.pageNo());
            if (segmentHit || pageHit) {
                return index + 1;
            }
        }
        return null;
    }

    /**
     * 计算 Recall@K。
     *
     * <p>如果样本标注了分段 ID，就按分段 ID 召回比例计算；否则退化为页码是否命中。</p>
     */
    private Double computeRecallAtK(
            List<RetrievedSegment> retrieved,
            List<Long> expectedSegmentIds,
            List<Integer> expectedPageNos,
            int k
    ) {
        List<RetrievedSegment> topK = retrieved.stream().limit(k).toList();
        Set<Long> expectedSegmentSet = new HashSet<>(expectedSegmentIds);
        if (!expectedSegmentSet.isEmpty()) {
            long hitCount = topK.stream()
                    .map(RetrievedSegment::segmentId)
                    .filter(expectedSegmentSet::contains)
                    .distinct()
                    .count();
            return expectedSegmentSet.isEmpty() ? 0D : (double) hitCount / expectedSegmentSet.size();
        }

        Set<Integer> expectedPageSet = new HashSet<>(expectedPageNos);
        if (expectedPageSet.isEmpty()) {
            return 0D;
        }
        boolean pageHit = topK.stream()
                .map(RetrievedSegment::pageNo)
                .filter(Objects::nonNull)
                .anyMatch(expectedPageSet::contains);
        return pageHit ? 1D : 0D;
    }

    /**
     * 计算 Hit@K，即命中排名不超过 K 的样本占比。
     */
    private Double computeHitAtK(List<RagEvalRunItem> items, int k) {
        if (items.isEmpty()) {
            return 0D;
        }
        long hitCount = items.stream()
                .filter(item -> item.getHitRank() != null && item.getHitRank() <= k)
                .count();
        return (double) hitCount / items.size();
    }

    /**
     * 计算平均值，空列表返回 0。
     */
    private Double average(List<Double> values) {
        List<Double> filtered = values.stream().filter(Objects::nonNull).toList();
        if (filtered.isEmpty()) {
            return 0D;
        }
        return filtered.stream().mapToDouble(Double::doubleValue).average().orElse(0D);
    }

    /**
     * 解析检索数量，最大限制为 20，避免一次评测取回太多候选。
     */
    private int resolveLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, 20);
    }

    /**
     * 重新统计评测集样本数量，并写回评测集表。
     */
    private void refreshSampleCount(RagEvalDataset dataset) {
        long count = sampleMapper.selectCount(new LambdaQueryWrapper<RagEvalSample>()
                .eq(RagEvalSample::getDatasetId, dataset.getId())
                .eq(RagEvalSample::getUserId, dataset.getUserId()));
        dataset.setSampleCount((int) count);
        datasetMapper.updateById(dataset);
    }

    /**
     * 查询当前用户拥有的评测集，不存在时抛出业务异常。
     */
    private RagEvalDataset getUserOwnedDataset(Long userId, Long datasetId) {
        RagEvalDataset dataset = datasetMapper.selectOne(new LambdaQueryWrapper<RagEvalDataset>()
                .eq(RagEvalDataset::getId, datasetId)
                .eq(RagEvalDataset::getUserId, userId)
                .last("limit 1"));
        if (dataset == null) {
            throw new BusinessException(404, "评测集不存在");
        }
        return dataset;
    }

    /**
     * 查询当前用户拥有的评测样本，不存在时抛出业务异常。
     */
    private RagEvalSample getUserOwnedSample(Long userId, Long datasetId, Long sampleId) {
        RagEvalSample sample = sampleMapper.selectOne(new LambdaQueryWrapper<RagEvalSample>()
                .eq(RagEvalSample::getId, sampleId)
                .eq(RagEvalSample::getDatasetId, datasetId)
                .eq(RagEvalSample::getUserId, userId)
                .last("limit 1"));
        if (sample == null) {
            throw new BusinessException(404, "评测样本不存在");
        }
        return sample;
    }

    /**
     * 查询当前用户拥有的学习资料，不存在时抛出业务异常。
     */
    private StudyMaterial getUserOwnedMaterial(Long userId, Long materialId) {
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }
        return material;
    }

    /**
     * 批量构建资料 ID 到资料标题的映射，减少 VO 转换时的重复查询。
     */
    private Map<Long, String> buildMaterialTitleMap(List<RagEvalDataset> datasets) {
        if (datasets == null || datasets.isEmpty()) {
            return Map.of();
        }
        Set<Long> materialIds = new LinkedHashSet<>();
        for (RagEvalDataset dataset : datasets) {
            if (dataset.getMaterialId() != null) {
                materialIds.add(dataset.getMaterialId());
            }
        }
        if (materialIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> titleMap = new HashMap<>();
        studyMaterialService.listByIds(materialIds)
                .forEach(material -> titleMap.put(material.getId(), material.getTitle()));
        return titleMap;
    }

    /**
     * 将评测集实体转换为前端展示对象。
     */
    private RagEvalDatasetVO toDatasetVO(RagEvalDataset dataset, Map<Long, String> titleMap) {
        return RagEvalDatasetVO.builder()
                .id(dataset.getId())
                .materialId(dataset.getMaterialId())
                .materialTitle(titleMap.get(dataset.getMaterialId()))
                .name(dataset.getName())
                .description(dataset.getDescription())
                .status(dataset.getStatus())
                .sampleCount(dataset.getSampleCount())
                .lastRunId(dataset.getLastRunId())
                .lastRunAt(dataset.getLastRunAt())
                .createdAt(dataset.getCreatedAt())
                .build();
    }

    /**
     * 将评测样本实体转换为前端展示对象。
     */
    private RagEvalSampleVO toSampleVO(RagEvalSample sample) {
        StudyMaterial material = studyMaterialService.getById(sample.getMaterialId());
        return RagEvalSampleVO.builder()
                .id(sample.getId())
                .datasetId(sample.getDatasetId())
                .materialId(sample.getMaterialId())
                .materialTitle(material == null ? null : material.getTitle())
                .queryText(sample.getQueryText())
                .expectedSegmentIds(parseLongList(sample.getExpectedSegmentIds()))
                .expectedPageNos(parseIntList(sample.getExpectedPageNos()))
                .expectedKeywords(sample.getExpectedKeywords())
                .tag(sample.getTag())
                .difficulty(sample.getDifficulty())
                .sourceType(sample.getSourceType())
                .note(sample.getNote())
                .answerable(!Boolean.FALSE.equals(sample.getAnswerable()))
                .createdAt(sample.getCreatedAt())
                .build();
    }

    /**
     * 将评测运行实体和明细转换为前端展示对象。
     */
    private RagEvalRunVO toRunVO(RagEvalRun run, List<RagEvalRunItem> items) {
        return RagEvalRunVO.builder()
                .id(run.getId())
                .datasetId(run.getDatasetId())
                .materialId(run.getMaterialId())
                .status(run.getStatus())
                .retrievalLimit(run.getRetrievalLimit())
                .name(run.getName())
                .strategy(run.getStrategy())
                .parameterSnapshot(parseObject(run.getParameterSnapshotJson()))
                .actualStrategies(parseStrings(run.getActualStrategiesJson()))
                .mockEmbedding(run.getMockEmbedding())
                .degradedSamples(run.getDegradedSamples())
                .totalSamples(run.getTotalSamples())
                .evaluatedSamples(run.getEvaluatedSamples())
                .failedSamples(run.getFailedSamples())
                .hitAt1(run.getHitAt1())
                .hitAt3(run.getHitAt3())
                .hitAt5(run.getHitAt5())
                .recallAt1(run.getRecallAt1())
                .recallAt3(run.getRecallAt3())
                .recallAt5(run.getRecallAt5())
                .mrr(run.getMrr())
                .avgLatencyMs(run.getAvgLatencyMs())
                .unanswerableSamples(run.getUnanswerableSamples())
                .insufficientEvidenceRate(run.getInsufficientEvidenceRate())
                .generationEval(parseGenerationEval(run.getGenerationEvalJson()))
                .errorMessage(run.getErrorMessage())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .items(items.stream().map(this::toRunItemVO).toList())
                .build();
    }

    /**
     * 将单条运行明细转换为前端展示对象。
     */
    private RagEvalRunItemVO toRunItemVO(RagEvalRunItem item) {
        return RagEvalRunItemVO.builder()
                .id(item.getId())
                .sampleId(item.getSampleId())
                .materialId(item.getMaterialId())
                .queryText(item.getQueryText())
                .actualStrategy(item.getActualStrategy())
                .mockEmbedding(item.getMockEmbedding())
                .queryEmbeddingModel(item.getQueryEmbeddingModel())
                .degradeReason(item.getDegradeReason())
                .retrievedSnapshot(parseTree(item.getRetrievedSnapshotJson()))
                .expectedSegmentIds(parseLongList(item.getExpectedSegmentIds()))
                .expectedPageNos(parseIntList(item.getExpectedPageNos()))
                .retrievedSegmentIds(parseLongList(item.getRetrievedSegmentIds()))
                .retrievedPageNos(parseIntList(item.getRetrievedPageNos()))
                .hitRank(item.getHitRank())
                .reciprocalRank(item.getReciprocalRank())
                .recallAt1(item.getRecallAt1())
                .recallAt3(item.getRecallAt3())
                .recallAt5(item.getRecallAt5())
                .latencyMs(item.getLatencyMs())
                .errorMessage(item.getErrorMessage())
                .answerable(!Boolean.FALSE.equals(item.getAnswerable()))
                .sufficientEvidence(item.getSufficientEvidence())
                .topScore(item.getTopScore())
                .build();
    }

    private RagGenerationEvalVO parseGenerationEval(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, RagGenerationEvalVO.class);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    /**
     * 读取上传文件内容，并按 UTF-8 解析成字符串。
     */
    private Map<String, Object> parseObject(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    private List<String> parseStrings(String json) {
        if (!StringUtils.hasText(json)) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() { });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private JsonNode parseTree(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    private String readUploadText(MultipartFile file) {
        try {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new BusinessException(500, "读取 CMRC2018 文件失败");
        }
    }

    /**
     * 将上传的 CMRC2018 JSON 文本解析成统一的段落结构。
     */
    private List<CmrcParagraph> parseCmrcParagraphs(String content) {
        if (!StringUtils.hasText(content)) {
            return List.of();
        }
        String normalizedContent = content.trim();
        try {
            if (looksLikeJsonLines(normalizedContent)) {
                return parseCmrcJsonLines(normalizedContent);
            }
            JsonNode root = objectMapper.readTree(normalizedContent);
            return parseCmrcJsonNode(root);
        } catch (Exception exception) {
            throw new BusinessException("解析 CMRC2018 JSON 失败: " + exception.getMessage());
        }
    }

    /**
     * 判断内容是否更像 JSON Lines。
     *
     * <p>JSON Lines 是“一行一个 JSON 对象”的格式，和普通 JSON 数组解析方式不同。</p>
     */
    private boolean looksLikeJsonLines(String content) {
        if (content.startsWith("{") || content.startsWith("[")) {
            return false;
        }
        return content.lines()
                .map(String::trim)
                .filter(StringUtils::hasText)
                .findFirst()
                .map(line -> line.startsWith("{"))
                .orElse(false);
    }

    /**
     * 解析 JSON Lines 形式的 CMRC 数据。
     */
    private List<CmrcParagraph> parseCmrcJsonLines(String content) throws JsonProcessingException {
        List<CmrcParagraph> paragraphs = new ArrayList<>();
        int index = 1;
        for (String line : content.lines().map(String::trim).filter(StringUtils::hasText).toList()) {
            JsonNode node = objectMapper.readTree(line);
            CmrcParagraph paragraph = parseFlatCmrcItem(node, "JSONL-" + index);
            if (paragraph != null) {
                paragraphs.add(paragraph);
            }
            index++;
        }
        return paragraphs;
    }

    /**
     * 解析普通 JSON 形式的 CMRC 数据。
     *
     * <p>兼容原始 CMRC 格式、数组格式和单对象格式。</p>
     */
    private List<CmrcParagraph> parseCmrcJsonNode(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return List.of();
        }
        if (root.has("data") && root.path("data").isArray()) {
            return parseOriginalCmrcData(root.path("data"));
        }
        if (root.isArray()) {
            List<CmrcParagraph> paragraphs = new ArrayList<>();
            int index = 1;
            for (JsonNode item : root) {
                CmrcParagraph paragraph = parseFlatCmrcItem(item, "ITEM-" + index);
                if (paragraph != null) {
                    paragraphs.add(paragraph);
                }
                index++;
            }
            return paragraphs;
        }
        CmrcParagraph paragraph = parseFlatCmrcItem(root, "ITEM-1");
        return paragraph == null ? List.of() : List.of(paragraph);
    }

    /**
     * 解析 CMRC 原始格式中的 data -> paragraphs -> qas 层级。
     */
    private List<CmrcParagraph> parseOriginalCmrcData(JsonNode dataNode) {
        List<CmrcParagraph> paragraphs = new ArrayList<>();
        for (JsonNode articleNode : dataNode) {
            String title = readText(articleNode, "title", "article_title");
            JsonNode paragraphsNode = articleNode.path("paragraphs");
            if (!paragraphsNode.isArray()) {
                continue;
            }
            int paragraphIndex = 1;
            for (JsonNode paragraphNode : paragraphsNode) {
                String context = readText(paragraphNode, "context");
                if (!StringUtils.hasText(context)) {
                    continue;
                }
                List<CmrcQuestion> questions = new ArrayList<>();
                JsonNode qasNode = paragraphNode.path("qas");
                if (qasNode.isArray()) {
                    for (JsonNode questionNode : qasNode) {
                        String question = readText(questionNode, "question", "query", "query_text");
                        if (!StringUtils.hasText(question)) {
                            continue;
                        }
                        String questionId = readText(questionNode, "id", "qid", "query_id");
                        questions.add(new CmrcQuestion(
                                questionId,
                                question.trim(),
                                readAnswerTexts(questionNode.path("answers"))
                        ));
                    }
                }
                paragraphs.add(new CmrcParagraph(
                        title,
                        "P" + paragraphIndex,
                        context.trim(),
                        questions
                ));
                paragraphIndex++;
            }
        }
        return paragraphs;
    }

    /**
     * 解析扁平结构的 CMRC 条目。
     *
     * <p>有些数据集会把 context、question、answers 放在同一层，这个方法用来兼容这类格式。</p>
     */
    private CmrcParagraph parseFlatCmrcItem(JsonNode item, String fallbackId) {
        String context = readText(item, "context", "context_text", "paragraph", "passage", "text");
        if (!StringUtils.hasText(context)) {
            return null;
        }
        String title = readText(item, "title", "article_title");
        String paragraphId = readText(item, "context_id", "paragraph_id", "id");
        JsonNode qasNode = item.path("qas");
        if (qasNode.isArray()) {
            List<CmrcQuestion> questions = new ArrayList<>();
            for (JsonNode questionNode : qasNode) {
                String nestedQuestion = readText(questionNode, "question", "query", "query_text");
                if (!StringUtils.hasText(nestedQuestion)) {
                    continue;
                }
                String nestedQuestionId = readText(questionNode, "id", "qid", "query_id");
                questions.add(new CmrcQuestion(
                        StringUtils.hasText(nestedQuestionId) ? nestedQuestionId : fallbackId + "_Q" + (questions.size() + 1),
                        nestedQuestion.trim(),
                        readAnswerTexts(questionNode.path("answers"))
                ));
            }
            if (!questions.isEmpty()) {
                return new CmrcParagraph(title, StringUtils.hasText(paragraphId) ? paragraphId : fallbackId, context.trim(), questions);
            }
        }

        String question = readText(item, "question", "query", "query_text");
        if (!StringUtils.hasText(question)) {
            return null;
        }
        String questionId = readText(item, "id", "qid", "query_id");
        CmrcQuestion cmrcQuestion = new CmrcQuestion(
                StringUtils.hasText(questionId) ? questionId : fallbackId,
                question.trim(),
                readAnswerTexts(item.path("answers"))
        );
        return new CmrcParagraph(title, StringUtils.hasText(paragraphId) ? paragraphId : fallbackId, context.trim(), List.of(cmrcQuestion));
    }

    /**
     * 从 answers 节点中读取答案文本。
     */
    private List<String> readAnswerTexts(JsonNode answersNode) {
        if (answersNode == null || answersNode.isMissingNode() || answersNode.isNull()) {
            return List.of();
        }
        LinkedHashSet<String> answers = new LinkedHashSet<>();
        if (answersNode.isArray()) {
            for (JsonNode answerNode : answersNode) {
                if (answerNode.isTextual()) {
                    answers.add(answerNode.asText().trim());
                    continue;
                }
                String text = readText(answerNode, "text", "answer");
                if (StringUtils.hasText(text)) {
                    answers.add(text.trim());
                }
            }
        } else if (answersNode.isObject()) {
            JsonNode textNode = answersNode.path("text");
            if (textNode.isArray()) {
                for (JsonNode item : textNode) {
                    if (item.isTextual() && StringUtils.hasText(item.asText())) {
                        answers.add(item.asText().trim());
                    }
                }
            } else if (textNode.isTextual() && StringUtils.hasText(textNode.asText())) {
                answers.add(textNode.asText().trim());
            }
        }
        return answers.stream().filter(StringUtils::hasText).toList();
    }

    /**
     * 按多个可能字段名读取文本字段。
     */
    private String readText(JsonNode node, String... fieldNames) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        for (String fieldName : fieldNames) {
            JsonNode value = node.path(fieldName);
            if (value.isTextual() && StringUtils.hasText(value.asText())) {
                return value.asText();
            }
        }
        return null;
    }

    /**
     * 根据解析出的 CMRC 段落生成待导入的样本草稿。
     *
     * <p>contextMap 会对相同正文去重，确保相同 context 只生成一个资料分段。</p>
     */
    private List<CmrcSampleDraft> buildCmrcSampleDrafts(
            List<CmrcParagraph> paragraphs,
            LinkedHashMap<String, CmrcContextDraft> contextMap,
            int maxSamples
    ) {
        List<CmrcSampleDraft> sampleDrafts = new ArrayList<>();
        for (CmrcParagraph paragraph : paragraphs) {
            if (!StringUtils.hasText(paragraph.context()) || paragraph.questions().isEmpty()) {
                continue;
            }
            CmrcContextDraft contextDraft = contextMap.computeIfAbsent(
                    paragraph.context(),
                    key -> new CmrcContextDraft(paragraph.title(), paragraph.paragraphId(), paragraph.context())
            );
            for (CmrcQuestion question : paragraph.questions()) {
                if (sampleDrafts.size() >= maxSamples) {
                    return sampleDrafts;
                }
                sampleDrafts.add(new CmrcSampleDraft(
                        contextDraft,
                        question.id(),
                        question.question(),
                        question.answerTexts()
                ));
            }
        }
        return sampleDrafts;
    }

    /**
     * 解析导入样本数量上限，默认 500，最大 5000。
     */
    private int resolveImportSampleLimit(Integer maxSamples) {
        if (maxSamples == null || maxSamples <= 0) {
            return 500;
        }
        return Math.min(maxSamples, 5000);
    }

    /**
     * 为 CMRC context 分段生成章节标题。
     */
    private String buildCmrcSectionTitle(String splitName, CmrcContextDraft contextDraft, int segmentNo) {
        String title = StringUtils.hasText(contextDraft.title()) ? contextDraft.title().trim() : "阅读材料";
        return "CMRC2018 " + splitName + " · #" + segmentNo + " · " + truncate(title, 80);
    }

    /**
     * 将多个参考答案拼成一个关键词字符串。
     */
    private String joinAnswers(List<String> answerTexts) {
        if (answerTexts == null || answerTexts.isEmpty()) {
            return null;
        }
        return truncate(String.join(",", answerTexts), 500);
    }

    /**
     * 生成导入样本备注，保留原始问题 ID，便于回溯数据来源。
     */
    private String buildCmrcSampleNote(String splitName, CmrcSampleDraft sampleDraft) {
        String idText = StringUtils.hasText(sampleDraft.questionId()) ? sampleDraft.questionId() : "无原始ID";
        return truncate("CMRC2018 " + splitName + " · 原始问题ID: " + idText, 500);
    }

    /**
     * 将对象序列化成 JSON 字符串。
     */
    private String writeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("JSON序列化失败");
        }
    }

    /**
     * 把 JSON 字符串解析成 Long 列表，解析失败时返回空列表。
     */
    private List<Long> parseLongList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            return List.of();
        }
    }

    /**
     * 把 JSON 字符串解析成 Integer 列表，解析失败时返回空列表。
     */
    private List<Integer> parseIntList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            return List.of();
        }
    }

    /**
     * 规范化样本来源类型，默认使用 HUMAN。
     */
    private String normalizeSourceType(String sourceType) {
        return StringUtils.hasText(sourceType) ? sourceType.trim().toUpperCase() : "HUMAN";
    }

    /**
     * 去掉字符串首尾空格，空白字符串统一转成 null。
     */
    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 截断过长字符串，避免写入数据库字段时超长。
     */
    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    /**
     * CMRC 段落的临时结构。
     */
    private record CmrcParagraph(
            String title,
            String paragraphId,
            String context,
            List<CmrcQuestion> questions
    ) {
    }

    /**
     * CMRC 问题的临时结构。
     */
    private record CmrcQuestion(
            String id,
            String question,
            List<String> answerTexts
    ) {
    }

    /**
     * 准备写入数据库的 CMRC 样本草稿。
     */
    private record CmrcSampleDraft(
            CmrcContextDraft context,
            String questionId,
            String question,
            List<String> answerTexts
    ) {
    }

    /**
     * 准备写入资料分段表的 CMRC context 草稿。
     *
     * <p>segmentId 会在分段插入数据库后回填，后续样本就能标注到正确分段。</p>
     */
    private static class CmrcContextDraft {
        /** 原始文章标题。 */
        private final String title;
        /** 原始段落 ID。 */
        private final String paragraphId;
        /** 原始 context 正文。 */
        private final String context;
        /** 写入 material_segment 表后的分段 ID。 */
        private Long segmentId;

        private CmrcContextDraft(String title, String paragraphId, String context) {
            this.title = title;
            this.paragraphId = paragraphId;
            this.context = context;
        }

        /**
         * 获取原始标题。
         */
        private String title() {
            return title;
        }

        /**
         * 获取原始段落 ID。
         */
        private String paragraphId() {
            return paragraphId;
        }

        /**
         * 获取原始正文。
         */
        private String context() {
            return context;
        }

        /**
         * 获取已写入数据库的资料分段 ID。
         */
        private Long segmentId() {
            return segmentId;
        }

        /**
         * 回填资料分段 ID。
         */
        private void setSegmentId(Long segmentId) {
            this.segmentId = segmentId;
        }
    }
}
