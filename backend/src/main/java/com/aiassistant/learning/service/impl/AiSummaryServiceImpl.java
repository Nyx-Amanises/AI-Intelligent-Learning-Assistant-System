package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.dto.ai.SummaryGenerateRequest;
import com.aiassistant.learning.dto.ai.SummaryUpdateRequest;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyNote;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyNoteMapper;
import com.aiassistant.learning.service.AiSummaryService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.ai.SummaryHistoryVO;
import com.aiassistant.learning.vo.ai.SummaryResultVO;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * AI 总结服务实现类。
 *
 * <p>主要流程：校验资料归属 -> 按篇幅制定全书覆盖策略（短文全文直出 / 中篇均匀分层采样 / 长篇教材两阶段 Map-Reduce 汇总）
 * -> 调用 AI 生成总结 -> 记录生成历史 -> 可选保存为笔记。</p>
 */
@Service
public class AiSummaryServiceImpl implements AiSummaryService {

    private static final Logger log = LoggerFactory.getLogger(AiSummaryServiceImpl.class);

    /** 生成失败时写入数据库的错误信息最大长度。 */
    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;
    /** 短文档全文直出上限（字符数）：不超过该长度直接输入全部分段。 */
    static final int DIRECT_FULL_CHAR_THRESHOLD = 18_000;
    /** 超长教材启用两阶段 Map-Reduce 全书摘要的阈值（字符数）。 */
    static final int MAP_REDUCE_CHAR_THRESHOLD = 60_000;
    /** 中长文档单轮全书均匀采样最大片段数。 */
    private static final int STRATIFIED_SINGLE_MAX_SEGMENTS = 24;
    /** 中长文档单轮全书均匀采样总字符预算。 */
    private static final int STRATIFIED_SINGLE_MAX_CHARS = 22_000;
    /** 长文档 Map-Reduce 最小/最大分区数及每区目标原文体量。 */
    private static final int MAP_REDUCE_MIN_PARTS = 4;
    private static final int MAP_REDUCE_MAX_PARTS = 6;
    private static final int MAP_REDUCE_TARGET_PART_CHARS = 45_000;
    /** Map 阶段每个区块抽取的代表片段上限及字符预算。 */
    private static final int MAP_REDUCE_SEGMENTS_PER_PART = 10;
    private static final int MAP_REDUCE_CHARS_PER_PART = 9_500;
    /** 保存到笔记与展示给用户的代表性来源片段上限。 */
    private static final int MAX_SAVED_SOURCE_SEGMENTS = 24;
    /** study_note.source_segment_ids 字段长度上限（varchar(500)）。 */
    private static final int MAX_SOURCE_SEGMENT_IDS_LENGTH = 500;
    /** 单条片段送入模型时的最大字数保护。 */
    private static final int MAX_SEGMENT_CHARS = 1_400;

    /** Map 阶段受控并发线程池（最多 3 路并行，避免瞬时打满上游模型限流）。 */
    private static final ExecutorService MAP_SUMMARY_EXECUTOR = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "ai-summary-map-worker");
        thread.setDaemon(true);
        return thread;
    });

    /** 学习资料服务，用于校验资料是否属于当前用户。 */
    private final StudyMaterialService studyMaterialService;
    /** 资料分段 Mapper，用于读取资料内容。 */
    private final MaterialSegmentMapper materialSegmentMapper;
    /** AI 生成记录 Mapper。 */
    private final AiGenerationRecordMapper aiGenerationRecordMapper;
    /** 学习笔记 Mapper，总结可保存为笔记。 */
    private final StudyNoteMapper studyNoteMapper;
    /** AI 配置服务。 */
    private final AiConfigService aiConfigService;
    /** AI 对话服务，真正负责调用大模型。 */
    private final AiChatService aiChatService;
    /** 语义检索服务，用于找出最适合总结的资料片段。 */
    private final RetrievalService retrievalService;
    /** 编程式事务模板：模型调用完成后，只用一个短事务保存结果。 */
    private final TransactionTemplate transactionTemplate;
    private final ActiveGenerationTasks activeGenerationTasks;

    public AiSummaryServiceImpl(
            StudyMaterialService studyMaterialService,
            MaterialSegmentMapper materialSegmentMapper,
            AiGenerationRecordMapper aiGenerationRecordMapper,
            StudyNoteMapper studyNoteMapper,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            RetrievalService retrievalService,
            TransactionTemplate transactionTemplate,
            ActiveGenerationTasks activeGenerationTasks
    ) {
        this.transactionTemplate = transactionTemplate;
        this.activeGenerationTasks = activeGenerationTasks;
        this.studyMaterialService = studyMaterialService;
        this.materialSegmentMapper = materialSegmentMapper;
        this.aiGenerationRecordMapper = aiGenerationRecordMapper;
        this.studyNoteMapper = studyNoteMapper;
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.retrievalService = retrievalService;
    }

    /**
     * 在提交任务的短事务中创建总结记录，列表可立即展示生成状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiGenerationRecord createGeneratingSummaryRecord(Long userId, Long materialId, SummaryGenerateRequest request) {
        getOwnedMaterial(userId, materialId);
        AiGenerationRecord record = new AiGenerationRecord();
        record.setUserId(userId);
        record.setMaterialId(materialId);
        record.setTaskType("SUMMARY");
        record.setSummaryType(resolveSummaryType(request));
        record.setModelName(resolveModelName(userId, request));
        record.setStatus("GENERATING");
        record.setGenerationMode(GenerationModes.UNKNOWN);
        record.setTokenUsed(0);
        record.setResponseTimeMs(0);
        aiGenerationRecordMapper.insert(record);
        return record;
    }

    private StudyMaterial getOwnedMaterial(Long userId, Long materialId) {
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }
        return material;
    }

    private String resolveSummaryType(SummaryGenerateRequest request) {
        return StringUtils.hasText(request.getSummaryType())
                ? request.getSummaryType().trim().toUpperCase(Locale.ROOT) : "STANDARD";
    }

    private String resolveModelName(Long userId, SummaryGenerateRequest request) {
        return StringUtils.hasText(request.getModelName())
                ? request.getModelName().trim() : aiConfigService.getResolvedConfig(userId).defaultModel();
    }

    /**
     * 保留同步 API 和未关联记录的历史任务入口。
     */
    @Override
    public SummaryResultVO generateMaterialSummary(Long userId, Long materialId, SummaryGenerateRequest request) {
        return generateMaterialSummary(userId, materialId, request, null);
    }

    /**
     * 生成总结。
     *
     * <p>流程分为三段：先在无事务状态下读取资料和片段，再调用模型（可能耗时数分钟，期间不占用数据库连接和事务），
     * 最后通过 {@link TransactionTemplate} 用一个短事务保存结果和可选笔记。
     * 这个方法本身不能加 {@code @Transactional}，否则模型调用会被包进事务里。</p>
     */
    @Override
    public SummaryResultVO generateMaterialSummary(
            Long userId, Long materialId, SummaryGenerateRequest request, Long recordId
    ) {
        StudyMaterial material = getOwnedMaterial(userId, materialId);
        AiGenerationRecord existingRecord = null;
        if (recordId != null) {
            existingRecord = aiGenerationRecordMapper.selectOne(new LambdaQueryWrapper<AiGenerationRecord>()
                    .eq(AiGenerationRecord::getId, recordId)
                    .eq(AiGenerationRecord::getUserId, userId)
                    .eq(AiGenerationRecord::getMaterialId, materialId)
                    .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                    .last("limit 1"));
            if (existingRecord == null) {
                throw new BusinessException(404, "总结记录不存在");
            }
            if ("SUCCESS".equals(existingRecord.getStatus()) && StringUtils.hasText(existingRecord.getOutputText())) {
                // 总结已提交、任务结果写入失败时，只恢复结果，避免重复保存笔记。
                return toSummaryResult(userId, material, existingRecord);
            }
            if (!"GENERATING".equals(existingRecord.getStatus())) {
                throw new BusinessException("当前总结不处于生成状态");
            }
        }

        List<MaterialSegment> segments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .eq(MaterialSegment::getMaterialId, materialId)
                .orderByAsc(MaterialSegment::getSegmentNo));
        if (segments.isEmpty()) {
            throw new BusinessException("请先解析资料，再生成 AI 总结");
        }

        // 按资料篇幅自动选择全文直出 / 全书均匀采样 / 超长文档两阶段 Map-Reduce 全书摘要策略。
        String summaryType = resolveSummaryType(request);
        String modelName = resolveModelName(userId, request);
        SummaryPlan summaryPlan = buildSummaryPlan(material, segments);
        List<MaterialSegment> contextSegments = summaryPlan.contextSegments();
        String promptText = buildPrompt(summaryType, summaryPlan.strategy());
        String inputText = buildSinglePassInputText(material, summaryPlan, segments);

        // 阶段二：调用模型。此时没有任何事务打开。
        LocalDateTime start = LocalDateTime.now();
        GeneratedSummary generated;
        try {
            if (SummaryStrategy.MAP_REDUCE == summaryPlan.strategy()) {
                MapReduceOutcome outcome = executeMapReduceOrMock(
                        material, summaryPlan, summaryType, promptText, inputText, modelName, request.getTemperature());
                generated = outcome.generated();
                inputText = outcome.recordedInputText();
            } else {
                generated = callAiOrMock(promptText, inputText, modelName, request.getTemperature());
            }
        } catch (Exception exception) {
            throw new BusinessException(500, "AI 总结生成失败: " + truncateErrorMessage(exception.getMessage()));
        }
        String summaryText = generated.text();
        if (!StringUtils.hasText(summaryText)) {
            throw new BusinessException(500, "AI 总结生成失败: 模型未返回总结内容");
        }
        int responseTimeMs = (int) Duration.between(start, LocalDateTime.now()).toMillis();

        // 阶段三：短事务落库。
        AiGenerationRecord recordToSave = existingRecord;
        String finalInputText = inputText;
        return transactionTemplate.execute(status -> persistSummaryResult(
                userId, material, request, recordId, recordToSave,
                summaryType, modelName, promptText, finalInputText, summaryText, generated.mode(), contextSegments, responseTimeMs));
    }

    /**
     * 在短事务中保存总结记录、可选笔记和资料的总结状态。
     */
    private SummaryResultVO persistSummaryResult(
            Long userId,
            StudyMaterial material,
            SummaryGenerateRequest request,
            Long recordId,
            AiGenerationRecord existingRecord,
            String summaryType,
            String modelName,
            String promptText,
            String inputText,
            String summaryText,
            String generationMode,
            List<MaterialSegment> contextSegments,
            int responseTimeMs
    ) {
        Long materialId = material.getId();
        // 同一资料的并发总结按资料行串行发布，且先锁资料、再锁生成记录，避免交叉等待。
        // 不把模型调用放进事务；这个锁只覆盖下方短事务。
        StudyMaterial lockedMaterial = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1 for update"));
        if (lockedMaterial == null) {
            throw new BusinessException(404, "资料已删除，生成结果未保存");
        }
        AiGenerationRecord record = existingRecord;
        if (record == null) {
            record = new AiGenerationRecord();
            record.setUserId(userId);
            record.setMaterialId(materialId);
            record.setTaskType("SUMMARY");
        }
        record.setSummaryType(summaryType);
        record.setModelName(modelName);
        record.setPromptText(promptText);
        record.setInputText(inputText);
        record.setOutputText(summaryText);
        record.setGenerationMode(generationMode);
        record.setStatus("SUCCESS");
        record.setErrorMessage(null);
        record.setTokenUsed(estimateTokens(inputText, summaryText));
        record.setResponseTimeMs(responseTimeMs);
        if (recordId == null) {
            aiGenerationRecordMapper.insert(record);
        } else {
            int updated = aiGenerationRecordMapper.update(null, new LambdaUpdateWrapper<AiGenerationRecord>()
                    .eq(AiGenerationRecord::getId, recordId)
                    .eq(AiGenerationRecord::getUserId, userId)
                    .eq(AiGenerationRecord::getMaterialId, materialId)
                    .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                    .eq(AiGenerationRecord::getStatus, "GENERATING")
                    .set(AiGenerationRecord::getSummaryType, summaryType)
                    .set(AiGenerationRecord::getModelName, modelName)
                    .set(AiGenerationRecord::getPromptText, promptText)
                    .set(AiGenerationRecord::getInputText, inputText)
                    .set(AiGenerationRecord::getOutputText, summaryText)
                    .set(AiGenerationRecord::getGenerationMode, generationMode)
                    .set(AiGenerationRecord::getStatus, "SUCCESS")
                    .set(AiGenerationRecord::getErrorMessage, null)
                    .set(AiGenerationRecord::getTokenUsed, record.getTokenUsed())
                    .set(AiGenerationRecord::getResponseTimeMs, record.getResponseTimeMs()));
            if (updated == 0) {
                throw new BusinessException("总结状态已变化，生成结果未保存");
            }
        }

        Long noteId = null;
        if (Boolean.TRUE.equals(request.getSaveAsNote())) {
            // 用户勾选保存时，把总结内容同步保存成学习笔记。
            StudyNote note = new StudyNote();
            note.setUserId(userId);
            note.setMaterialId(materialId);
            note.setTitle(material.getTitle() + " - AI总结");
            note.setNoteType("AI_SUMMARY");
            note.setContentText(summaryText);
            note.setGenerationMode(generationMode);
            note.setSourceSegmentIds(joinSegmentIds(contextSegments));
            note.setIsFavorite(0);
            note.setDeleted(0);
            studyNoteMapper.insert(note);
            noteId = note.getId();
            record.setNoteId(noteId);
            aiGenerationRecordMapper.update(null, new LambdaUpdateWrapper<AiGenerationRecord>()
                    .eq(AiGenerationRecord::getId, record.getId())
                    .eq(AiGenerationRecord::getUserId, userId)
                    .set(AiGenerationRecord::getNoteId, noteId));
        }

        refreshSummaryStatus(userId, materialId, generationMode);

        return SummaryResultVO.builder()
                .materialId(materialId)
                .recordId(record.getId())
                .noteId(noteId)
                .modelName(modelName)
                .summaryType(summaryType)
                .summaryText(summaryText)
                .generationMode(generationMode)
                .sourceSegments(toRetrievedSegmentVOList(contextSegments))
                .createdAt(record.getCreatedAt())
                .build();
    }

    /** 与发布共用资料行锁与排序，删除最新总结时回退到上一份成功记录。 */
    private void refreshSummaryStatus(Long userId, Long materialId, String publishedMode) {
        AiGenerationRecord latest = aiGenerationRecordMapper.selectOne(new LambdaQueryWrapper<AiGenerationRecord>()
                .select(AiGenerationRecord::getGenerationMode)
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getMaterialId, materialId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .eq(AiGenerationRecord::getStatus, "SUCCESS")
                .orderByDesc(AiGenerationRecord::getCreatedAt, AiGenerationRecord::getId)
                .last("limit 1 for update"));
        String latestMode = GenerationModes.normalize(latest == null ? publishedMode : latest.getGenerationMode());
        studyMaterialService.update(new LambdaUpdateWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .set(StudyMaterial::getSummaryStatus, latest == null && publishedMode == null ? "PENDING" : "SUCCESS")
                .set(StudyMaterial::getSummaryGenerationMode, latestMode));
    }

    private AiGenerationRecord ownedSummary(Long userId, Long recordId, boolean lock) {
        AiGenerationRecord record = aiGenerationRecordMapper.selectOne(new LambdaQueryWrapper<AiGenerationRecord>()
                .select(AiGenerationRecord::getId, AiGenerationRecord::getMaterialId, AiGenerationRecord::getStatus,
                        AiGenerationRecord::getOutputText)
                .eq(AiGenerationRecord::getId, recordId)
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .last(lock ? "limit 1 for update" : "limit 1"));
        if (record == null) throw new BusinessException(404, "总结不存在或已删除");
        return record;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSummary(Long userId, Long recordId, SummaryUpdateRequest request) {
        AiGenerationRecord record = ownedSummary(userId, recordId, true);
        if (!"SUCCESS".equals(record.getStatus())) throw new BusinessException(409, "只能编辑已完成的总结");
        if (!StringUtils.hasText(request.summaryText())) throw new BusinessException("总结正文不能为空");
        if (Objects.equals(record.getOutputText(), request.summaryText())) return;
        if (!Objects.equals(record.getOutputText(), request.originalText())) {
            throw new BusinessException(409, "这份总结已在其他页面修改，请复制当前编辑内容后刷新");
        }
        // 只改总结正文，保留任务快照及已经独立编辑过的笔记。
        int changed = aiGenerationRecordMapper.update(null, new LambdaUpdateWrapper<AiGenerationRecord>()
                .eq(AiGenerationRecord::getId, recordId)
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .eq(AiGenerationRecord::getStatus, "SUCCESS")
                .set(AiGenerationRecord::getOutputText, request.summaryText()));
        if (changed != 1) throw new BusinessException(409, "总结状态已变化，请刷新后重试");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSummary(Long userId, Long recordId) {
        AiGenerationRecord record = ownedSummary(userId, recordId, false);
        Long materialId = record.getMaterialId();
        if (!Set.of("SUCCESS", "FAILED", "CANCELLED").contains(record.getStatus())) {
            throw new BusinessException(409, "总结仍在生成，请先取消任务");
        }
        // 与重试保持相同的加锁顺序，先任务后记录。若其间状态变化，条件删除失败并回滚。
        if ("FAILED".equals(record.getStatus()) && materialId != null) {
            activeGenerationTasks.detachFailedSummary(userId, materialId, recordId);
        }
        boolean hasMaterial = "SUCCESS".equals(record.getStatus()) && materialId != null
                && studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                        .select(StudyMaterial::getId)
                        .eq(StudyMaterial::getId, materialId)
                        .eq(StudyMaterial::getUserId, userId)
                        .last("limit 1 for update")) != null;
        int removed = aiGenerationRecordMapper.delete(new LambdaQueryWrapper<AiGenerationRecord>()
                .eq(AiGenerationRecord::getId, recordId)
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .eq(AiGenerationRecord::getStatus, record.getStatus()));
        if (removed != 1) throw new BusinessException(409, "总结状态已变化，请刷新后重试");
        if (hasMaterial) refreshSummaryStatus(userId, materialId, null);
    }

    /** 查询某份资料最近一次成功生成的总结。 */
    @Override
    public SummaryResultVO getLatestMaterialSummary(Long userId, Long materialId) {
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }

        AiGenerationRecord record = aiGenerationRecordMapper.selectOne(new LambdaQueryWrapper<AiGenerationRecord>()
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getMaterialId, materialId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .eq(AiGenerationRecord::getStatus, "SUCCESS")
                .orderByDesc(AiGenerationRecord::getCreatedAt, AiGenerationRecord::getId)
                .last("limit 1"));
        if (record == null || !StringUtils.hasText(record.getOutputText())) {
            throw new BusinessException(404, "当前资料还没有 AI 总结记录");
        }

        return toSummaryResult(userId, material, record);
    }

    private SummaryResultVO toSummaryResult(Long userId, StudyMaterial material, AiGenerationRecord record) {
        return SummaryResultVO.builder()
                .materialId(record.getMaterialId())
                .recordId(record.getId())
                .noteId(record.getNoteId())
                .modelName(record.getModelName())
                .summaryType(record.getSummaryType())
                .summaryText(record.getOutputText())
                .generationMode(GenerationModes.normalize(record.getGenerationMode()))
                .sourceSegments(resolveSummarySourceSegments(userId, material, record, loadSummaryNote(userId, record.getNoteId())))
                .createdAt(record.getCreatedAt())
                .build();
    }

    /**
     * 查询某份资料的所有总结历史。
     */
    @Override
    public List<SummaryHistoryVO> listMaterialSummaries(Long userId, Long materialId) {
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "资料不存在");
        }

        List<AiGenerationRecord> records = aiGenerationRecordMapper.selectList(new LambdaQueryWrapper<AiGenerationRecord>()
                        .eq(AiGenerationRecord::getUserId, userId)
                        .eq(AiGenerationRecord::getMaterialId, materialId)
                        .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                        .eq(AiGenerationRecord::getStatus, "SUCCESS")
                .orderByDesc(AiGenerationRecord::getCreatedAt));
        Map<Long, StudyNote> noteMap = loadSummaryNoteMap(userId, records);

        return records.stream()
                .map(record -> SummaryHistoryVO.builder()
                        .recordId(record.getId())
                        .materialId(record.getMaterialId())
                        .materialTitle(material.getTitle())
                        .noteId(record.getNoteId())
                        .modelName(record.getModelName())
                        .summaryType(record.getSummaryType())
                        .status(record.getStatus())
                        .errorMessage(record.getErrorMessage())
                        .summaryText(record.getOutputText())
                        .generationMode(GenerationModes.normalize(record.getGenerationMode()))
                        .sourceSegments(resolveSummarySourceSegments(
                                userId,
                                material,
                                record,
                                record.getNoteId() == null ? null : noteMap.get(record.getNoteId())
                        ))
                        .createdAt(record.getCreatedAt())
                        .build())
                .toList();
    }

    /**
     * 查询当前用户全部资料的总结历史。
     */
    @Override
    public List<SummaryHistoryVO> listAllSummaries(Long userId) {
        List<AiGenerationRecord> records = aiGenerationRecordMapper.selectList(new LambdaQueryWrapper<AiGenerationRecord>()
                .eq(AiGenerationRecord::getUserId, userId)
                .eq(AiGenerationRecord::getTaskType, "SUMMARY")
                .orderByDesc(AiGenerationRecord::getCreatedAt, AiGenerationRecord::getId));

        if (records.isEmpty()) {
            return List.of();
        }

        Map<Long, StudyMaterial> materialMap = studyMaterialService.list(new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getUserId, userId)
                        .in(StudyMaterial::getId, records.stream().map(AiGenerationRecord::getMaterialId).distinct().toList()))
                .stream()
                .collect(Collectors.toMap(StudyMaterial::getId, Function.identity(), (left, right) -> left));
        Map<Long, StudyNote> noteMap = loadSummaryNoteMap(userId, records);
        Map<Long, Long> pending = records.stream()
                .filter(r -> "GENERATING".equals(r.getStatus()) && r.getMaterialId() != null)
                .collect(Collectors.toMap(AiGenerationRecord::getId, AiGenerationRecord::getMaterialId));
        Map<Long, Long> taskIds = activeGenerationTasks.find(userId, "SUMMARY", "recordId", pending);

        return records.stream()
                .map(record -> {
                    StudyMaterial material = materialMap.get(record.getMaterialId());
                    return SummaryHistoryVO.builder()
                            .recordId(record.getId())
                            .taskId(taskIds.get(record.getId()))
                            .materialId(record.getMaterialId())
                            .materialTitle(material == null ? "未知资料" : material.getTitle())
                            .noteId(record.getNoteId())
                            .modelName(record.getModelName())
                            .summaryType(record.getSummaryType())
                            .status(record.getStatus())
                            .errorMessage(record.getErrorMessage())
                            .summaryText(record.getOutputText())
                            .generationMode(GenerationModes.normalize(record.getGenerationMode()))
                            .sourceSegments(loadSummaryHistorySourceSegments(
                                    record,
                                    record.getNoteId() == null ? null : noteMap.get(record.getNoteId())
                            ))
                            .createdAt(record.getCreatedAt())
                            .build();
                })
                .toList();
    }

    private List<RetrievedSegmentVO> loadSummaryHistorySourceSegments(AiGenerationRecord record, StudyNote note) {
        if (!"SUCCESS".equals(record.getStatus())) {
            return List.of();
        }
        // 历史列表会轮询；仅加载已保存的来源，避免每次刷新重新调用外部检索。
        return loadSegmentsByIds(note == null ? null : note.getSourceSegmentIds());
    }

    /**
     * 根据 AI 配置决定调用真实模型还是返回模拟总结。
     */
    private GeneratedSummary callAiOrMock(String promptText, String inputText, String modelName, Double temperature) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return new GeneratedSummary(buildMockSummary(inputText), GenerationModes.MOCK);
        }
        return new GeneratedSummary(aiChatService.chat(promptText, inputText, modelName, temperature), GenerationModes.LIVE);
    }

    private record GeneratedSummary(String text, String mode) {
    }

    private record MapReduceOutcome(GeneratedSummary generated, String recordedInputText) {
    }

    private enum SummaryStrategy {
        /** 短文档：完整输入全部片段。 */
        FULL,
        /** 中长文档：全书目录骨架 + 按阅读顺序均匀分层采样。 */
        STRATIFIED,
        /** 超长教材/整本书：按章节进度分区 Map 提炼 + Reduce 全书综合汇总。 */
        MAP_REDUCE
    }

    private record SummaryPart(
            int partIndex,
            int totalParts,
            String rangeLabel,
            List<String> sectionTitles,
            List<MaterialSegment> sampledSegments
    ) {
    }

    private record SummaryPlan(
            SummaryStrategy strategy,
            int totalSegments,
            int totalChars,
            List<String> outline,
            List<MaterialSegment> contextSegments,
            List<SummaryPart> parts
    ) {
    }

    /**
     * 执行超长文档的两阶段 Map-Reduce 全书摘要（Mock 模式下直接走快速本地摘要）。
     */
    private MapReduceOutcome executeMapReduceOrMock(
            StudyMaterial material,
            SummaryPlan plan,
            String summaryType,
            String reducePrompt,
            String fallbackInput,
            String modelName,
            Double temperature
    ) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return new MapReduceOutcome(new GeneratedSummary(buildMockSummary(fallbackInput), GenerationModes.MOCK), fallbackInput);
        }

        List<SummaryPart> parts = plan.parts();
        if (parts.isEmpty()) {
            return new MapReduceOutcome(
                    new GeneratedSummary(aiChatService.chat(reducePrompt, fallbackInput, modelName, temperature), GenerationModes.LIVE),
                    fallbackInput
            );
        }

        String mapPrompt = buildMapPartPrompt(summaryType);
        Double mapTemp = temperature == null ? 0.35D : Math.min(temperature, 0.4D);
        List<CompletableFuture<String>> futures = new ArrayList<>(parts.size());
        for (SummaryPart part : parts) {
            String partInput = buildMapPartInput(material, part);
            futures.add(CompletableFuture.supplyAsync(() -> {
                try {
                    String partial = aiChatService.chat(mapPrompt, partInput, modelName, mapTemp);
                    return StringUtils.hasText(partial) ? partial.trim() : null;
                } catch (Exception exception) {
                    log.warn("长文档分部摘要失败 materialId={} part={}/{}: {}",
                            material.getId(), part.partIndex(), part.totalParts(), exception.getMessage());
                    return null;
                }
            }, MAP_SUMMARY_EXECUTOR));
        }

        List<String> partialSummaries = new ArrayList<>(parts.size());
        int succeededParts = 0;
        for (int index = 0; index < futures.size(); index++) {
            String text = futures.get(index).join();
            if (StringUtils.hasText(text)) {
                succeededParts++;
                SummaryPart part = parts.get(index);
                partialSummaries.add("### 第 " + part.partIndex() + "/" + part.totalParts()
                        + " 部分（" + part.rangeLabel() + "）\n" + text);
            }
        }

        if (succeededParts == 0) {
            throw new BusinessException(500, "长文档分部摘要全部失败，请稍后重试");
        }

        String reduceInput = buildReduceInputText(material, plan, partialSummaries, succeededParts);
        String finalSummary = aiChatService.chat(reducePrompt, reduceInput, modelName, temperature);
        return new MapReduceOutcome(new GeneratedSummary(finalSummary, GenerationModes.LIVE), reduceInput);
    }

    /**
     * 不同总结类型与覆盖策略对应不同提示词。
     */
    private String buildPrompt(String summaryType, SummaryStrategy strategy) {
        String coverageInstruction = switch (strategy) {
            case MAP_REDUCE -> "用户提供的是整本书/长篇教材的全书目录骨架与各部分分部摘要，请统筹全书从开篇到结尾的所有主要章节，形成覆盖全书的完整学习总结，切勿只聚焦某一个局部章节。";
            case STRATIFIED -> "用户提供的是资料的完整章节目录与按全书阅读顺序均匀采样的代表性摘录，请结合目录脉络覆盖全书各主要模块，不要只总结其中一两个局部片段。";
            case FULL -> "请严格依据用户提供的完整资料内容完成全面总结，覆盖核心主线与关键细节。";
        };
        String formattingInstruction = "使用中文与规范 Markdown 分级标题输出；涉及数学公式、变量或算法复杂度时请使用规范 LaTeX 语法（行内 `$...$`、独立公式 `$$...$$`，如 `$O(n \\log n)$`）。不要编造资料中未出现的内容。";
        return switch (summaryType.toUpperCase(Locale.ROOT)) {
            case "EXAM" -> """
                    你是一名专业的学习辅导助手。
                    %s
                    请整理考试高频知识点、核心概念与原理、易错辨析点以及按优先级排序的复习建议。
                    %s
                    """.formatted(coverageInstruction, formattingInstruction);
            case "OUTLINE" -> """
                    你是一名专业的学习辅导助手。
                    %s
                    请整理结构清晰的层次化知识大纲（按章节/模块递进），突出主题脉络、核心概念和章节间的逻辑关系。
                    %s
                    """.formatted(coverageInstruction, formattingInstruction);
            default -> """
                    你是一名专业的学习辅导助手。
                    %s
                    请输出：1）全书/资料整体定位与核心主线；2）分章节/分模块核心知识点精要；3）重点概念与关键方法；4）建议学习与复习路径。
                    %s
                    """.formatted(coverageInstruction, formattingInstruction);
        };
    }

    private String buildMapPartPrompt(String summaryType) {
        String focus = switch (String.valueOf(summaryType).toUpperCase(Locale.ROOT)) {
            case "EXAM" -> "重点提炼本部分的高频考点、关键公式/定理、易错辨析和核心结论";
            case "OUTLINE" -> "重点提炼本部分的章节层级、核心主题和概念逻辑关系";
            default -> "重点提炼本部分的核心主题、关键概念、核心方法/算法与重要结论";
        };
        return """
                你是一名专业的长篇教材精读与提炼助手。
                现在你将阅读一部长篇资料中的某一部分摘录，请%s。
                要求：
                1. 输出紧凑、信息密度高（约 400~700 字），忠实于所给原文，不编造原文未出现的内容；
                2. 用条目或小标题列出本部分涉及的主要章节/主题与核心知识点；
                3. 数学公式与复杂度请使用规范 LaTeX（如 `$O(n \\log n)$`）；
                4. 直接输出本部分提炼结果，无需寒暄。
                """.formatted(focus);
    }

    /**
     * 为任意长度资料制定全书覆盖总结方案。
     */
    SummaryPlan buildSummaryPlan(StudyMaterial material, List<MaterialSegment> allSegments) {
        List<MaterialSegment> ordered = allSegments.stream()
                .sorted(Comparator.comparing(seg -> seg.getSegmentNo() == null ? Integer.MAX_VALUE : seg.getSegmentNo()))
                .toList();
        int totalChars = ordered.stream()
                .mapToInt(seg -> seg.getContentText() == null ? 0 : seg.getContentText().length())
                .sum();
        List<String> outline = extractBookOutline(ordered, 80);

        if (totalChars <= DIRECT_FULL_CHAR_THRESHOLD) {
            List<MaterialSegment> savedSources = ordered.size() <= MAX_SAVED_SOURCE_SEGMENTS
                    ? ordered
                    : selectStratifiedSegments(ordered, MAX_SAVED_SOURCE_SEGMENTS, Integer.MAX_VALUE);
            return new SummaryPlan(SummaryStrategy.FULL, ordered.size(), totalChars, outline, savedSources, List.of());
        }

        if (totalChars <= MAP_REDUCE_CHAR_THRESHOLD || ordered.size() < MAP_REDUCE_MIN_PARTS * 2) {
            List<MaterialSegment> sampled = selectStratifiedSegments(
                    ordered, STRATIFIED_SINGLE_MAX_SEGMENTS, STRATIFIED_SINGLE_MAX_CHARS);
            return new SummaryPlan(SummaryStrategy.STRATIFIED, ordered.size(), totalChars, outline, sampled, List.of());
        }

        int partCount = Math.min(MAP_REDUCE_MAX_PARTS,
                Math.max(MAP_REDUCE_MIN_PARTS, (int) Math.ceil((double) totalChars / MAP_REDUCE_TARGET_PART_CHARS)));
        List<List<MaterialSegment>> buckets = partitionSegmentsByCharVolume(ordered, partCount);
        List<SummaryPart> parts = new ArrayList<>(buckets.size());
        List<MaterialSegment> allSampled = new ArrayList<>();
        for (int i = 0; i < buckets.size(); i++) {
            List<MaterialSegment> bucket = buckets.get(i);
            List<MaterialSegment> sampledInPart = selectStratifiedSegments(
                    bucket, MAP_REDUCE_SEGMENTS_PER_PART, MAP_REDUCE_CHARS_PER_PART);
            List<String> partSections = extractBookOutline(bucket, 20);
            parts.add(new SummaryPart(
                    i + 1,
                    buckets.size(),
                    buildRangeLabel(bucket),
                    partSections,
                    sampledInPart
            ));
            allSampled.addAll(sampledInPart);
        }
        List<MaterialSegment> savedSources = selectStratifiedSegments(
                allSampled, MAX_SAVED_SOURCE_SEGMENTS, Integer.MAX_VALUE);
        return new SummaryPlan(SummaryStrategy.MAP_REDUCE, ordered.size(), totalChars, outline, savedSources, parts);
    }

    /**
     * 按字符体量将全书顺序均匀切分为多个连续区块，保证每块阅读进度均衡。
     */
    private List<List<MaterialSegment>> partitionSegmentsByCharVolume(List<MaterialSegment> ordered, int partCount) {
        if (ordered.isEmpty() || partCount <= 1) {
            return List.of(ordered);
        }
        int effectiveParts = Math.min(partCount, ordered.size());
        long totalChars = ordered.stream()
                .mapToLong(seg -> Math.max(1, seg.getContentText() == null ? 1 : seg.getContentText().length()))
                .sum();
        double targetPerPart = (double) totalChars / effectiveParts;

        List<List<MaterialSegment>> result = new ArrayList<>(effectiveParts);
        List<MaterialSegment> current = new ArrayList<>();
        long currentChars = 0;
        for (int index = 0; index < ordered.size(); index++) {
            MaterialSegment segment = ordered.get(index);
            current.add(segment);
            currentChars += Math.max(1, segment.getContentText() == null ? 1 : segment.getContentText().length());
            int remainingSegments = ordered.size() - index - 1;
            int remainingParts = effectiveParts - result.size() - 1;
            if (remainingParts > 0 && currentChars >= targetPerPart && remainingSegments >= remainingParts) {
                result.add(current);
                current = new ArrayList<>();
                currentChars = 0;
            }
        }
        if (!current.isEmpty()) {
            result.add(current);
        }
        return result;
    }

    /**
     * 在给定有序分段范围内，按阅读进度均匀分层抽样代表性片段（确保覆盖首尾及中间各章节）。
     */
    private List<MaterialSegment> selectStratifiedSegments(
            List<MaterialSegment> segments,
            int maxSegments,
            int maxTotalChars
    ) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        int targetCount = Math.min(maxSegments, segments.size());
        List<MaterialSegment> picked = new ArrayList<>(targetCount);
        Set<Integer> pickedIndexes = new LinkedHashSet<>();

        if (targetCount >= segments.size()) {
            for (int i = 0; i < segments.size(); i++) {
                pickedIndexes.add(i);
            }
        } else {
            double bucketSize = (double) segments.size() / targetCount;
            for (int bucket = 0; bucket < targetCount; bucket++) {
                int start = (int) Math.floor(bucket * bucketSize);
                int end = bucket == targetCount - 1
                        ? segments.size()
                        : Math.max(start + 1, (int) Math.floor((bucket + 1) * bucketSize));
                int bestIndex = chooseRepresentativeIndex(segments, start, end, bucket == 0, bucket == targetCount - 1);
                pickedIndexes.add(bestIndex);
            }
        }

        int usedChars = 0;
        for (Integer idx : pickedIndexes.stream().sorted().toList()) {
            MaterialSegment seg = segments.get(idx);
            int segLen = Math.min(MAX_SEGMENT_CHARS, seg.getContentText() == null ? 0 : seg.getContentText().length());
            if (!picked.isEmpty() && usedChars + segLen > maxTotalChars) {
                continue;
            }
            picked.add(seg);
            usedChars += segLen;
        }
        return picked;
    }

    private int chooseRepresentativeIndex(
            List<MaterialSegment> segments,
            int start,
            int end,
            boolean isFirstBucket,
            boolean isLastBucket
    ) {
        if (isFirstBucket) {
            return start;
        }
        if (isLastBucket && end - start == 1) {
            return start;
        }
        int bestIndex = start;
        int bestScore = Integer.MIN_VALUE;
        for (int i = start; i < end; i++) {
            MaterialSegment seg = segments.get(i);
            int score = 0;
            String title = seg.getSectionTitle();
            if (isMeaningfulSectionTitle(title)) {
                score += 30;
            }
            String text = seg.getContentText();
            int len = text == null ? 0 : text.trim().length();
            if (len >= 200) {
                score += 20;
            } else if (len >= 80) {
                score += 10;
            }
            if (isLastBucket && i == end - 1) {
                score += 5;
            }
            if (score > bestScore) {
                bestScore = score;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    private List<String> extractBookOutline(List<MaterialSegment> segments, int maxItems) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        Set<String> titles = new LinkedHashSet<>();
        for (MaterialSegment segment : segments) {
            if (segment == null || !isMeaningfulSectionTitle(segment.getSectionTitle())) {
                continue;
            }
            titles.add(segment.getSectionTitle().trim());
            if (titles.size() >= maxItems) {
                break;
            }
        }
        return new ArrayList<>(titles);
    }

    private boolean isMeaningfulSectionTitle(String sectionTitle) {
        if (!StringUtils.hasText(sectionTitle)) {
            return false;
        }
        String trimmed = sectionTitle.trim();
        return !trimmed.matches("^第\\s*\\d+\\s*[页段](?:\\s*·\\s*第\\s*\\d+\\s*[页段])?$");
    }

    private String buildRangeLabel(List<MaterialSegment> bucket) {
        if (bucket == null || bucket.isEmpty()) {
            return "片段区间";
        }
        MaterialSegment first = bucket.get(0);
        MaterialSegment last = bucket.get(bucket.size() - 1);
        List<String> parts = new ArrayList<>();
        if (first.getPageNo() != null && last.getPageNo() != null) {
            parts.add("第 " + first.getPageNo() + "～" + last.getPageNo() + " 页");
        }
        if (first.getSegmentNo() != null && last.getSegmentNo() != null) {
            parts.add("片段 #" + first.getSegmentNo() + "～#" + last.getSegmentNo());
        }
        return parts.isEmpty() ? "共 " + bucket.size() + " 段" : String.join(" / ", parts);
    }

    private String buildSinglePassInputText(
            StudyMaterial material,
            SummaryPlan plan,
            List<MaterialSegment> allSegments
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("资料标题：").append(material.getTitle()).append(System.lineSeparator());
        builder.append("资料类型：").append(material.getMaterialType()).append(System.lineSeparator());
        builder.append("全篇规模：共 ").append(plan.totalSegments()).append(" 个分段，约 ")
                .append(plan.totalChars()).append(" 字符").append(System.lineSeparator());
        if (!plan.outline().isEmpty()) {
            builder.append("全篇章节/目录脉络：").append(String.join("；", plan.outline())).append(System.lineSeparator());
        }
        if (plan.strategy() == SummaryStrategy.FULL) {
            builder.append("以下为完整原文内容：").append(System.lineSeparator());
            List<MaterialSegment> orderedAll = allSegments.stream()
                    .sorted(Comparator.comparing(seg -> seg.getSegmentNo() == null ? Integer.MAX_VALUE : seg.getSegmentNo()))
                    .toList();
            appendSegmentsText(builder, orderedAll);
        } else {
            builder.append("以下为按全篇阅读顺序均匀采样的 ")
                    .append(plan.contextSegments().size())
                    .append(" / ")
                    .append(plan.totalSegments())
                    .append(" 处代表性原文摘录：")
                    .append(System.lineSeparator());
            appendSegmentsText(builder, plan.contextSegments());
        }
        return builder.toString();
    }

    private String buildMapPartInput(StudyMaterial material, SummaryPart part) {
        StringBuilder builder = new StringBuilder();
        builder.append("资料标题：").append(material.getTitle()).append(System.lineSeparator());
        builder.append("当前阅读进度：第 ").append(part.partIndex()).append(" / ").append(part.totalParts())
                .append(" 部分（").append(part.rangeLabel()).append("）").append(System.lineSeparator());
        if (!part.sectionTitles().isEmpty()) {
            builder.append("本部分涉及章节：").append(String.join("；", part.sectionTitles())).append(System.lineSeparator());
        }
        builder.append("本部分代表性原文摘录：").append(System.lineSeparator());
        appendSegmentsText(builder, part.sampledSegments());
        return builder.toString();
    }

    private String buildReduceInputText(
            StudyMaterial material,
            SummaryPlan plan,
            List<String> partialSummaries,
            int succeededParts
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("资料标题：").append(material.getTitle()).append(System.lineSeparator());
        builder.append("资料类型：").append(material.getMaterialType()).append(System.lineSeparator());
        builder.append("全书规模：共 ").append(plan.totalSegments()).append(" 个分段，约 ")
                .append(plan.totalChars()).append(" 字符（已完成全书 ")
                .append(succeededParts).append("/").append(plan.parts().size())
                .append(" 个区块的分部提炼）").append(System.lineSeparator());
        if (!plan.outline().isEmpty()) {
            builder.append("全书章节目录脉络：").append(String.join("；", plan.outline())).append(System.lineSeparator());
        }
        builder.append(System.lineSeparator())
                .append("以下为全书各部分的分部精要，请将它们融合成一份结构完整、贯通全书的学习总结：")
                .append(System.lineSeparator())
                .append(System.lineSeparator());
        for (String partial : partialSummaries) {
            builder.append(partial).append(System.lineSeparator()).append(System.lineSeparator());
        }
        return builder.toString();
    }

    private void appendSegmentsText(StringBuilder builder, List<MaterialSegment> segments) {
        for (MaterialSegment segment : segments) {
            builder.append("[片段#").append(segment.getSegmentNo() == null ? "--" : segment.getSegmentNo()).append("]");
            if (segment.getPageNo() != null) {
                builder.append("[第 ").append(segment.getPageNo()).append(" 页]");
            }
            if (StringUtils.hasText(segment.getSectionTitle())) {
                builder.append("[").append(segment.getSectionTitle().trim()).append("]");
            }
            builder.append(" ");
            String content = segment.getContentText() == null ? "" : segment.getContentText().trim();
            if (content.length() > MAX_SEGMENT_CHARS) {
                content = content.substring(0, MAX_SEGMENT_CHARS) + "…";
            }
            builder.append(content).append(System.lineSeparator());
        }
    }

    /**
     * Mock 模式下生成一个简单总结，方便没有配置真实模型时开发调试。
     */
    private String buildMockSummary(String inputText) {
        List<String> paragraphs = inputText.lines()
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
        List<String> corePoints = new ArrayList<>();
        for (String paragraph : paragraphs) {
            if (paragraph.startsWith("[")) {
                corePoints.add(paragraph.length() > 60 ? paragraph.substring(0, 60) + "..." : paragraph);
            }
            if (corePoints.size() >= 3) {
                break;
            }
        }
        if (corePoints.isEmpty()) {
            corePoints = paragraphs.stream().limit(3).toList();
        }

        StringBuilder builder = new StringBuilder();
        builder.append("一、核心知识点").append(System.lineSeparator());
        for (int i = 0; i < corePoints.size(); i++) {
            builder.append(i + 1).append(". ").append(corePoints.get(i)).append(System.lineSeparator());
        }
        builder.append(System.lineSeparator());
        builder.append("二、学习建议").append(System.lineSeparator());
        builder.append("1. 先梳理资料中的核心概念和定义。").append(System.lineSeparator());
        builder.append("2. 结合题目训练巩固重点内容和易错点。").append(System.lineSeparator());
        builder.append("3. 按章节回顾，形成自己的知识框架。").append(System.lineSeparator());
        builder.append(System.lineSeparator());
        builder.append("三、复习方向").append(System.lineSeparator());
        builder.append("建议优先复习资料中重复出现的概念、公式、流程和结论。");
        return builder.toString();
    }

    /**
     * 读取总结关联的笔记。
     */
    private StudyNote loadSummaryNote(Long userId, Long noteId) {
        if (noteId == null) {
            return null;
        }
        StudyNote note = studyNoteMapper.selectById(noteId);
        if (note == null || !userId.equals(note.getUserId())) {
            return null;
        }
        return note;
    }

    /**
     * 批量读取总结关联的笔记，避免列表页一条条查询。
     */
    private Map<Long, StudyNote> loadSummaryNoteMap(Long userId, List<AiGenerationRecord> records) {
        List<Long> noteIds = records.stream()
                .map(AiGenerationRecord::getNoteId)
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        if (noteIds.isEmpty()) {
            return Map.of();
        }

        return studyNoteMapper.selectBatchIds(noteIds).stream()
                .filter(note -> note != null && userId.equals(note.getUserId()))
                .collect(Collectors.toMap(StudyNote::getId, Function.identity(), (left, right) -> left));
    }

    /**
     * 还原总结来源片段；优先使用笔记中记录的 sourceSegmentIds。
     */
    private List<RetrievedSegmentVO> resolveSummarySourceSegments(
            Long userId,
            StudyMaterial material,
            AiGenerationRecord record,
            StudyNote note
    ) {
        if (!"SUCCESS".equals(record.getStatus())) {
            return List.of();
        }
        List<RetrievedSegmentVO> noteSegments = loadSegmentsByIds(note == null ? null : note.getSourceSegmentIds());
        if (!noteSegments.isEmpty()) {
            return noteSegments;
        }
        if (material == null) {
            return List.of();
        }

        List<MaterialSegment> allSegments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .eq(MaterialSegment::getMaterialId, material.getId())
                .orderByAsc(MaterialSegment::getSegmentNo));
        if (allSegments.isEmpty()) {
            return List.of();
        }
        return toRetrievedSegmentVOList(buildSummaryPlan(material, allSegments).contextSegments());
    }

    /**
     * 根据逗号分隔的片段 ID 字符串读取片段。
     */
    private List<RetrievedSegmentVO> loadSegmentsByIds(String sourceSegmentIds) {
        List<Long> segmentIds = parseSegmentIds(sourceSegmentIds);
        if (segmentIds.isEmpty()) {
            return List.of();
        }

        Map<Long, MaterialSegment> segmentMap = materialSegmentMapper.selectBatchIds(segmentIds).stream()
                .collect(Collectors.toMap(MaterialSegment::getId, Function.identity(), (left, right) -> left));

        return segmentIds.stream()
                .map(segmentMap::get)
                .filter(segment -> segment != null)
                .map(segment -> RetrievedSegmentVO.builder()
                        .segmentId(segment.getId())
                        .segmentNo(segment.getSegmentNo())
                        .pageNo(segment.getPageNo())
                        .sectionTitle(segment.getSectionTitle())
                        .contentText(segment.getContentText())
                        .keywords(segment.getKeywords())
                        .build())
                .toList();
    }

    /**
     * 将 "1,2,3" 这样的字符串解析成 ID 列表。
     */
    private List<Long> parseSegmentIds(String sourceSegmentIds) {
        if (!StringUtils.hasText(sourceSegmentIds)) {
            return List.of();
        }
        return Arrays.stream(sourceSegmentIds.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(value -> {
                    try {
                        return Long.parseLong(value);
                    } catch (NumberFormatException exception) {
                        return null;
                    }
                })
                .filter(id -> id != null && id > 0)
                .toList();
    }

    /**
     * 将资料片段转换成前端展示对象。
     */
    private List<RetrievedSegmentVO> toRetrievedSegmentVOList(List<MaterialSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        return segments.stream()
                .map(segment -> RetrievedSegmentVO.builder()
                        .segmentId(segment.getId())
                        .segmentNo(segment.getSegmentNo())
                        .pageNo(segment.getPageNo())
                        .sectionTitle(segment.getSectionTitle())
                        .contentText(segment.getContentText())
                        .keywords(segment.getKeywords())
                        .build())
                .toList();
    }

    /**
     * 粗略估算 token 数，用于生成记录统计。
     */
    private Integer estimateTokens(String inputText, String outputText) {
        int input = inputText == null ? 0 : inputText.length() / 4;
        int output = outputText == null ? 0 : outputText.length() / 4;
        return Math.max(1, input + output);
    }

    /**
     * 将来源片段 ID 拼成逗号分隔字符串，保存到笔记里（严格保护 varchar(500) 长度上限）。
     */
    private String joinSegmentIds(List<MaterialSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (MaterialSegment segment : segments) {
            if (segment == null || segment.getId() == null) {
                continue;
            }
            String token = String.valueOf(segment.getId());
            int nextLen = builder.isEmpty() ? token.length() : builder.length() + 1 + token.length();
            if (nextLen > MAX_SOURCE_SEGMENT_IDS_LENGTH) {
                break;
            }
            if (!builder.isEmpty()) {
                builder.append(',');
            }
            builder.append(token);
        }
        return builder.isEmpty() ? null : builder.toString();
    }

    /**
     * 截断错误信息，避免数据库字段过长。
     */
    private String truncateErrorMessage(String errorMessage) {
        if (!StringUtils.hasText(errorMessage)) {
            return "AI 总结生成失败";
        }
        String normalized = errorMessage.trim();
        return normalized.length() > MAX_ERROR_MESSAGE_LENGTH
                ? normalized.substring(0, MAX_ERROR_MESSAGE_LENGTH)
                : normalized;
    }
}
