package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.QuestionKnowledgeScope;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiQuestionService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.service.impl.QuestionExtractTemplateCache.CachedExtractHit;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestion;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestionBatch;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import com.aiassistant.learning.vo.question.QuestionItemVO;
import com.aiassistant.learning.vo.question.QuestionScopeMetadataVO;
import com.aiassistant.learning.vo.question.QuestionSetDetailVO;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * AI 题目生成服务实现类。
 *
 * <p>协调出题范围、分批调用和落库流程。模型调用与响应校验完成后再开启保存事务。</p>
 */
@Service
public class AiQuestionServiceImpl implements AiQuestionService {

    /** 单次出题数量上限。 */
    private static final int MAX_QUESTION_COUNT = 50;

    /** 学习资料服务。 */
    private final StudyMaterialService studyMaterialService;
    /** 资料分段 Mapper。 */
    private final MaterialSegmentMapper materialSegmentMapper;
    /** 题集 Mapper。 */
    private final QuestionSetMapper questionSetMapper;
    /** 题目 Mapper。 */
    private final QuestionItemMapper questionItemMapper;
    /** AI 生成记录 Mapper。 */
    private final AiGenerationRecordMapper aiGenerationRecordMapper;
    /** AI 配置服务。 */
    private final AiConfigService aiConfigService;
    /** AI 对话服务。 */
    private final AiChatService aiChatService;
    private final QuestionContextSelector contextSelector;
    private final QuestionResponseParser responseParser;
    /** 保存题集的出题配置和来源快照。 */
    private final ObjectMapper objectMapper;
    /** 编程式事务模板：模型调用完成后，只用一个短事务保存题集。 */
    private final TransactionTemplate transactionTemplate;
    /** Map-Reduce 分批并发出题执行器。 */
    private final Executor questionBatchExecutor;
    /** 公共习题集原题提取共享模板缓存协作者。 */
    private final QuestionExtractTemplateCache extractTemplateCache;
    /** 原题提取与配图兜底协作者。 */
    private final QuestionExtractHelper extractHelper;

    public AiQuestionServiceImpl(
            StudyMaterialService studyMaterialService,
            MaterialSegmentMapper materialSegmentMapper,
            QuestionSetMapper questionSetMapper,
            QuestionItemMapper questionItemMapper,
            AiGenerationRecordMapper aiGenerationRecordMapper,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            RetrievalService retrievalService,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate
    ) {
        this(studyMaterialService, materialSegmentMapper, questionSetMapper, questionItemMapper,
                aiGenerationRecordMapper, aiConfigService, aiChatService, retrievalService,
                objectMapper, transactionTemplate, Runnable::run, null, null);
    }

    @Autowired
    public AiQuestionServiceImpl(
            StudyMaterialService studyMaterialService,
            MaterialSegmentMapper materialSegmentMapper,
            QuestionSetMapper questionSetMapper,
            QuestionItemMapper questionItemMapper,
            AiGenerationRecordMapper aiGenerationRecordMapper,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            RetrievalService retrievalService,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate,
            @Autowired(required = false) @Qualifier("questionBatchExecutor") Executor questionBatchExecutor,
            @Autowired(required = false) QuestionImageService questionImageService,
            @Autowired(required = false) StudyResourceQuestionTemplateMapper questionTemplateMapper
    ) {
        this.transactionTemplate = transactionTemplate;
        this.studyMaterialService = studyMaterialService;
        this.materialSegmentMapper = materialSegmentMapper;
        this.questionSetMapper = questionSetMapper;
        this.questionItemMapper = questionItemMapper;
        this.aiGenerationRecordMapper = aiGenerationRecordMapper;
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.contextSelector = new QuestionContextSelector(retrievalService, questionSetMapper, objectMapper);
        this.responseParser = new QuestionResponseParser(objectMapper);
        this.objectMapper = objectMapper;
        this.questionBatchExecutor = questionBatchExecutor != null ? questionBatchExecutor : Runnable::run;
        this.extractTemplateCache = new QuestionExtractTemplateCache(questionTemplateMapper, objectMapper);
        this.extractHelper = new QuestionExtractHelper(
                aiConfigService, aiChatService, this.questionBatchExecutor, questionImageService, responseParser);
    }

    /**
     * 在提交异步任务的短事务中创建题集，使列表立即显示生成状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public QuestionSet createGeneratingQuestionSet(Long userId, Long materialId, QuestionGenerateRequest request) {
        StudyMaterial material = getOwnedMaterial(userId, materialId);
        QuestionPlan plan = resolveQuestionPlan(request);
        List<String> points = QuestionKnowledgeScope.normalize(request.getKnowledgePoints(), plan.totalCount());
        List<String> chapters = QuestionKnowledgeScope.normalizeChapters(request.getChapterTitles());
        QuestionKnowledgeScope.validatePageRange(request.getStartPage(), request.getEndPage());
        if (!points.isEmpty() || !chapters.isEmpty() || request.getStartPage() != null || request.getEndPage() != null) {
            List<MaterialSegment> scopedPool = QuestionKnowledgeScope.filterSegmentsByScope(
                    listMaterialSegments(materialId), request.getStartPage(), request.getEndPage(), chapters);
            if (!points.isEmpty()) {
                QuestionKnowledgeScope.selectSegments(scopedPool, points);
            }
        }
        request.setKnowledgePoints(points);
        request.setChapterTitles(chapters);
        QuestionSet questionSet = new QuestionSet();
        questionSet.setGenerationRequestJson(encodeGenerationRequest(request, plan, request.getModelName()));
        questionSet.setUserId(userId);
        questionSet.setMaterialId(materialId);
        questionSet.setTitle(resolveQuestionSetTitle(material, request));
        questionSet.setSourceType(Boolean.TRUE.equals(request.getExtractMode()) ? "RESOURCE_EXTRACT" : "AI");
        questionSet.setQuestionCount(plan.totalCount());
        questionSet.setTotalScore(0);
        questionSet.setDifficultyLevel(request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel());
        questionSet.setStatus("GENERATING");
        questionSet.setGenerationMode(GenerationModes.UNKNOWN);
        questionSet.setDeleted(0);
        questionSetMapper.insert(questionSet);
        return questionSet;
    }

    @Override
    public List<String> listKnowledgePoints(Long userId, Long materialId) {
        getOwnedMaterial(userId, materialId);
        return QuestionKnowledgeScope.candidates(listMaterialSegments(materialId));
    }

    @Override
    public QuestionScopeMetadataVO getQuestionScopeMetadata(Long userId, Long materialId) {
        StudyMaterial material = getOwnedMaterial(userId, materialId);
        List<MaterialSegment> segments = listMaterialSegments(materialId);
        Integer minPage = null;
        Integer maxPage = null;
        for (MaterialSegment segment : segments) {
            if (segment != null && segment.getPageNo() != null) {
                if (minPage == null || segment.getPageNo() < minPage) minPage = segment.getPageNo();
                if (maxPage == null || segment.getPageNo() > maxPage) maxPage = segment.getPageNo();
            }
        }
        Integer totalPages = material.getTotalPages() != null ? material.getTotalPages() : maxPage;
        return QuestionScopeMetadataVO.builder()
                .materialId(materialId)
                .totalPages(totalPages)
                .minPageNo(minPage)
                .maxPageNo(maxPage)
                .totalSegments(segments.size())
                .chapters(QuestionKnowledgeScope.extractChapters(segments))
                .build();
    }

    private List<MaterialSegment> listMaterialSegments(Long materialId) {
        return materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .eq(MaterialSegment::getMaterialId, materialId)
                .orderByAsc(MaterialSegment::getSegmentNo));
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

    /**
     * 保留同步 API 和未关联题集的历史任务入口。
     */
    @Override
    public QuestionSetDetailVO generateQuestionSet(Long userId, Long materialId, QuestionGenerateRequest request) {
        return generateQuestionSet(userId, materialId, request, null);
    }

    /**
     * 根据资料内容生成题目，并原子保存到题集。
     *
     * <p>先在无事务状态下读取资料并调用模型（期间不占用数据库连接），
     * 再通过 {@link TransactionTemplate} 用一个短事务原子保存题集、题目和生成记录。
     * 这个方法本身不能加 {@code @Transactional}。</p>
     */
    @Override
    public QuestionSetDetailVO generateQuestionSet(
            Long userId, Long materialId, QuestionGenerateRequest request, Long questionSetId
    ) {
        StudyMaterial material = getOwnedMaterial(userId, materialId);
        QuestionSet existingQuestionSet = null;
        if (questionSetId != null) {
            existingQuestionSet = questionSetMapper.selectOne(new LambdaQueryWrapper<QuestionSet>()
                    .eq(QuestionSet::getId, questionSetId)
                    .eq(QuestionSet::getUserId, userId)
                    .eq(QuestionSet::getMaterialId, materialId)
                    .last("limit 1"));
            if (existingQuestionSet == null) {
                throw new BusinessException(404, "题集不存在");
            }
            if (!"GENERATING".equals(existingQuestionSet.getStatus())) {
                throw new BusinessException("当前题集不处于生成状态");
            }
        }

        List<MaterialSegment> segments = listMaterialSegments(materialId);
        if (segments.isEmpty()) {
            throw new BusinessException("请先准备资料内容，再生成题目");
        }

        QuestionPlan questionPlan = resolveQuestionPlan(request);
        boolean extractMode = Boolean.TRUE.equals(request.getExtractMode());
        List<String> knowledgePoints = extractMode
                ? List.of()
                : QuestionKnowledgeScope.normalize(request.getKnowledgePoints(), questionPlan.totalCount());
        List<String> chapterTitles = QuestionKnowledgeScope.normalizeChapters(request.getChapterTitles());
        List<MaterialSegment> scopedPool = QuestionKnowledgeScope.filterSegmentsByScope(
                segments, request.getStartPage(), request.getEndPage(), chapterTitles);
        int difficultyLevel = request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel();
        AiConfigService.ResolvedAiConfig resolvedConfig = aiConfigService.getResolvedConfig();
        boolean mockMode = Boolean.TRUE.equals(resolvedConfig.mockMode());
        String defaultModel = resolvedConfig.defaultModel();
        String modelName = StringUtils.hasText(request.getModelName()) ? request.getModelName() : defaultModel;
        String promptText = extractMode ? extractHelper.buildExtractSystemPrompt() : buildQuestionSystemPrompt();

        // 公共习题集共享模板缓存复用：命中后 0 Token 秒级克隆为当前用户题集。
        Long linkedResourceId = extractMode ? extractTemplateCache.resolveLinkedResourceId(userId, material) : null;
        String templateScopeKey = extractMode
                ? extractTemplateCache.buildScopeKey(request, chapterTitles, questionPlan.totalCount(), material.getContentHash())
                : null;
        if (extractMode && linkedResourceId != null
                && !Boolean.TRUE.equals(request.getForceReextract())
                && request.getAnswerMaterialId() == null) {
            CachedExtractHit cached = extractTemplateCache.tryLoad(linkedResourceId, templateScopeKey);
            if (cached != null) {
                QuestionSet questionSetToSave = existingQuestionSet;
                return transactionTemplate.execute(status -> persistQuestionSet(
                        userId, material, request, questionSetId, questionSetToSave, cached.questions(),
                        difficultyLevel, modelName, promptText, "[SHARED_TEMPLATE_CACHE] resourceId=" + linkedResourceId,
                        cached.generationMode(), cached.sourceSegments(), 1, true));
            }
        }

        List<MaterialSegment> answerKeySegments = extractMode
                ? extractHelper.resolveAnswerKeySegments(
                        userId, segments, scopedPool, request.getAnswerMaterialId(),
                        (uid, ansMatId) -> {
                            getOwnedMaterial(uid, ansMatId);
                            return listMaterialSegments(ansMatId);
                        })
                : List.of();
        List<MaterialSegment> contextSegments = extractMode
                ? extractHelper.resolveExtractContextSegments(scopedPool, questionPlan.totalCount())
                : contextSelector.select(userId, material, scopedPool, questionPlan.totalCount(),
                        chapterTitles, knowledgePoints, mockMode);
        String inputText = extractMode
                ? extractHelper.buildExtractUserPrompt(material, contextSegments, answerKeySegments, questionPlan.totalCount(),
                        request.getStartPage(), request.getEndPage(), chapterTitles, Map.of())
                : buildQuestionUserPrompt(
                        material, contextSegments, questionPlan, difficultyLevel, knowledgePoints,
                        request.getStartPage(), request.getEndPage(), chapterTitles);

        // 阶段二：调用模型。此时没有任何事务打开。
        LocalDateTime start = LocalDateTime.now();
        GeneratedQuestionBatch generated = extractMode
                ? extractHelper.callExtractAiOrMock(
                        userId, material, contextSegments, answerKeySegments, questionPlan, difficultyLevel, modelName,
                        request.getStartPage(), request.getEndPage(), chapterTitles)
                : callAiOrMock(
                        userId,
                        material,
                        contextSegments,
                        questionPlan,
                        difficultyLevel,
                        modelName,
                        knowledgePoints,
                        request.getStartPage(),
                        request.getEndPage(),
                        chapterTitles
                );
        List<GeneratedQuestion> generatedQuestions = generated.questions();
        if (!extractMode) {
            responseParser.validateKnowledgeCoverage(generatedQuestions, knowledgePoints);
        }
        int responseTimeMs = (int) Duration.between(start, LocalDateTime.now()).toMillis();

        // 阶段三：短事务落库；公共习题集首次真实提取后自动回写共享模板供后续用户秒级复用。
        QuestionSet questionSetToSave = existingQuestionSet;
        QuestionSetDetailVO detail = transactionTemplate.execute(status -> persistQuestionSet(
                userId, material, request, questionSetId, questionSetToSave, generatedQuestions,
                difficultyLevel, modelName, promptText, inputText, generated.mode(), contextSegments, responseTimeMs, false));

        if (extractMode && linkedResourceId != null
                && GenerationModes.LIVE.equals(generated.mode())
                && request.getAnswerMaterialId() == null) {
            extractTemplateCache.saveQuietly(
                    linkedResourceId, templateScopeKey, request, chapterTitles,
                    resolveQuestionSetTitle(material, request),
                    generatedQuestions, toRetrievedSegmentVOListFromMaterialSegments(contextSegments),
                    difficultyLevel, userId);
        }
        return detail;
    }

    /**
     * 在短事务中保存题集、题目和生成记录。
     */
    private QuestionSetDetailVO persistQuestionSet(
            Long userId,
            StudyMaterial material,
            QuestionGenerateRequest request,
            Long questionSetId,
            QuestionSet existingQuestionSet,
            List<GeneratedQuestion> generatedQuestions,
            int difficultyLevel,
            String modelName,
            String promptText,
            String inputText,
            String generationMode,
            List<MaterialSegment> contextSegments,
            int responseTimeMs,
            boolean reusedTemplate
    ) {
        Long materialId = material.getId();
        QuestionSet questionSet = existingQuestionSet;
        if (questionSet == null) {
            questionSet = new QuestionSet();
            questionSet.setUserId(userId);
            questionSet.setMaterialId(materialId);
            questionSet.setTitle(resolveQuestionSetTitle(material, request));
            questionSet.setSourceType(Boolean.TRUE.equals(request.getExtractMode()) ? "RESOURCE_EXTRACT" : "AI");
            questionSet.setDeleted(0);
        }
        questionSet.setQuestionCount(generatedQuestions.size());
        questionSet.setTotalScore(generatedQuestions.stream().mapToInt(GeneratedQuestion::score).sum());
        questionSet.setDifficultyLevel(difficultyLevel);
        List<RetrievedSegmentVO> sources = toRetrievedSegmentVOListFromMaterialSegments(contextSegments);
        questionSet.setSourceSegmentsJson(QuestionSetSources.encode(objectMapper, sources));
        questionSet.setGenerationRequestJson(encodeGenerationRequest(request, resolveQuestionPlan(request), modelName));
        questionSet.setStatus("PUBLISHED");
        questionSet.setGenerationMode(generationMode);
        if (questionSetId == null) {
            questionSetMapper.insert(questionSet);
        } else {
            int updated = questionSetMapper.update(null, new LambdaUpdateWrapper<QuestionSet>()
                    .eq(QuestionSet::getId, questionSetId)
                    .eq(QuestionSet::getUserId, userId)
                    .eq(QuestionSet::getStatus, "GENERATING")
                    .set(QuestionSet::getQuestionCount, questionSet.getQuestionCount())
                    .set(QuestionSet::getTotalScore, questionSet.getTotalScore())
                    .set(QuestionSet::getDifficultyLevel, difficultyLevel)
                    .set(QuestionSet::getSourceSegmentsJson, questionSet.getSourceSegmentsJson())
                    .set(QuestionSet::getGenerationRequestJson, questionSet.getGenerationRequestJson())
                    .set(QuestionSet::getStatus, "PUBLISHED")
                    .set(QuestionSet::getGenerationMode, generationMode)
                    .set(QuestionSet::getUpdatedAt, LocalDateTime.now()));
            if (updated == 0) {
                throw new BusinessException("题集状态已变化，生成结果未保存");
            }
        }

        List<QuestionItemVO> questionItems = new ArrayList<>();
        int sortNo = 1;
        for (GeneratedQuestion generatedQuestion : generatedQuestions) {
            // 每一道题单独保存，sortNo 用于保持题目顺序。
            QuestionItem item = new QuestionItem();
            item.setQuestionSetId(questionSet.getId());
            item.setQuestionType(generatedQuestion.questionType());
            item.setStemText(generatedQuestion.stemText());
            item.setOptionA(generatedQuestion.optionA());
            item.setOptionB(generatedQuestion.optionB());
            item.setOptionC(generatedQuestion.optionC());
            item.setOptionD(generatedQuestion.optionD());
            item.setCorrectAnswer(generatedQuestion.correctAnswer());
            item.setAnswerAnalysis(generatedQuestion.answerAnalysis());
            item.setKnowledgePoint(generatedQuestion.knowledgePoint());
            item.setDifficultyLevel(difficultyLevel);
            item.setScore(generatedQuestion.score());
            item.setSortNo(sortNo++);
            questionItemMapper.insert(item);
            questionItems.add(QuestionItemVO.builder()
                    .id(item.getId())
                    .questionType(item.getQuestionType())
                    .stemText(item.getStemText())
                    .optionA(item.getOptionA())
                    .optionB(item.getOptionB())
                    .optionC(item.getOptionC())
                    .optionD(item.getOptionD())
                    .correctAnswer(item.getCorrectAnswer())
                    .answerAnalysis(item.getAnswerAnalysis())
                    .knowledgePoint(item.getKnowledgePoint())
                    .difficultyLevel(item.getDifficultyLevel())
                    .score(item.getScore())
                    .sortNo(item.getSortNo())
                    .build());
        }

        AiGenerationRecord record = new AiGenerationRecord();
        record.setUserId(userId);
        record.setMaterialId(materialId);
        record.setTaskType("QUESTION_GENERATE");
        record.setModelName(modelName);
        record.setPromptText(promptText);
        record.setInputText(inputText);
        record.setOutputText("generated_question_set_id=" + questionSet.getId());
        record.setStatus("SUCCESS");
        record.setGenerationMode(generationMode);
        record.setTokenUsed(Math.max(1, inputText.length() / 4));
        record.setResponseTimeMs(responseTimeMs);
        aiGenerationRecordMapper.insert(record);

        return QuestionSetDetailVO.builder()
                .id(questionSet.getId())
                .modelName(!reusedTemplate && GenerationModes.LIVE.equals(generationMode) ? modelName : null)
                .reusedTemplate(reusedTemplate)
                .materialId(questionSet.getMaterialId())
                .title(questionSet.getTitle())
                .sourceType(questionSet.getSourceType())
                .questionCount(questionSet.getQuestionCount())
                .totalScore(questionSet.getTotalScore())
                .difficultyLevel(questionSet.getDifficultyLevel())
                .status(questionSet.getStatus())
                .generationMode(generationMode)
                .createdAt(questionSet.getCreatedAt())
                .sourceSegments(sources)
                .sourceMode(QuestionSetSources.mode(sources))
                .questions(questionItems)
                .build();
    }

    /** 将最终题型计划和实际模型一并保存，后续重开题集不依赖任务中心历史记录。 */
    private String encodeGenerationRequest(QuestionGenerateRequest request, QuestionPlan plan, String modelName) {
        QuestionGenerateRequest snapshot = new QuestionGenerateRequest();
        snapshot.setTitle(request.getTitle());
        snapshot.setModelName(modelName);
        snapshot.setSingleCount(plan.singleCount());
        snapshot.setMultipleCount(plan.multipleCount());
        snapshot.setJudgeCount(plan.judgeCount());
        snapshot.setShortAnswerCount(plan.shortAnswerCount());
        snapshot.setQuestionCount(plan.totalCount());
        snapshot.setDifficultyLevel(request.getDifficultyLevel() == null ? 3 : request.getDifficultyLevel());
        snapshot.setKnowledgePoints(QuestionKnowledgeScope.normalize(request.getKnowledgePoints(), plan.totalCount()));
        snapshot.setStartPage(request.getStartPage());
        snapshot.setEndPage(request.getEndPage());
        snapshot.setChapterTitles(QuestionKnowledgeScope.normalizeChapters(request.getChapterTitles()));
        snapshot.setExtractMode(Boolean.TRUE.equals(request.getExtractMode()) ? Boolean.TRUE : null);
        snapshot.setAnswerMaterialId(request.getAnswerMaterialId());
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (Exception exception) {
            throw new BusinessException("保存出题配置失败，题集未发布");
        }
    }

    /** 根据 AI 配置决定使用真实模型还是 Mock 题目；大题量长上下文自动走 Map-Reduce 分批并发生成。 */
    private GeneratedQuestionBatch callAiOrMock(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan questionPlan,
            int difficultyLevel,
            String modelName,
            List<String> knowledgePoints,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles
    ) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            List<GeneratedQuestion> questions = knowledgePoints.isEmpty()
                    ? QuestionMockGenerator.buildMockQuestions(material, segments, questionPlan, difficultyLevel)
                    : QuestionMockGenerator.buildScopedMockQuestions(segments, questionPlan, difficultyLevel, knowledgePoints);
            return new GeneratedQuestionBatch(questions, GenerationModes.MOCK);
        }

        if (QuestionBatches.shouldUseMapReduce(questionPlan, segments, knowledgePoints)) {
            List<GeneratedQuestion> merged = generateQuestionsMapReduce(
                    userId, material, segments, questionPlan, difficultyLevel, modelName,
                    knowledgePoints, startPage, endPage, chapterTitles);
            return new GeneratedQuestionBatch(merged, GenerationModes.LIVE);
        }

        List<QuestionPlan> batches = QuestionBatches.splitBySize(questionPlan);
        List<GeneratedQuestion> merged = new ArrayList<>(questionPlan.totalCount());
        List<String> existingStems = new ArrayList<>();
        for (QuestionPlan batchPlan : batches) {
            String userPrompt = buildQuestionUserPrompt(
                    material, segments, batchPlan, difficultyLevel, knowledgePoints,
                    startPage, endPage, chapterTitles, existingStems);
            String content = aiChatService.chat(buildQuestionSystemPrompt(), userPrompt, modelName, 0.4);
            List<GeneratedQuestion> batchQuestions = responseParser.parseGenerated(content, batchPlan);
            merged.addAll(batchQuestions);
            for (GeneratedQuestion item : batchQuestions) {
                if (StringUtils.hasText(item.stemText())) {
                    existingStems.add(item.stemText().trim());
                }
            }
        }
        return new GeneratedQuestionBatch(merged, GenerationModes.LIVE);
    }

    /**
     * Map-Reduce 分批并发出题：将大题量拆分到 2-4 个独立上下文批次并发生成，再汇总校验去重。
     */
    private List<GeneratedQuestion> generateQuestionsMapReduce(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan totalPlan,
            int difficultyLevel,
            String modelName,
            List<String> knowledgePoints,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles
    ) {
        int desiredBatches = Math.min(4, Math.max(2, (int) Math.ceil(totalPlan.totalCount() / 5.0D)));
        int maxBatchesBySegments = Math.max(2, segments.size() / 2);
        int batchCount = Math.min(desiredBatches, maxBatchesBySegments);
        if (!knowledgePoints.isEmpty()) {
            batchCount = Math.min(batchCount, knowledgePoints.size());
        }

        List<QuestionPlan> batchPlans = QuestionBatches.splitByBatchCount(totalPlan, batchCount);
        List<List<String>> batchKnowledgePoints = knowledgePoints.isEmpty()
                ? null : QuestionBatches.partition(knowledgePoints, batchPlans.size());
        List<List<MaterialSegment>> batchSegments = knowledgePoints.isEmpty()
                ? QuestionBatches.partition(segments, batchPlans.size())
                : QuestionBatches.buildScopedBatchSegments(segments, batchKnowledgePoints);

        String systemPrompt = buildQuestionSystemPrompt();
        String inheritedScene = AiUsageContext.currentSceneOrDefault(AiUsageContext.SCENE_QUIZ_GENERATE);
        Long inheritedUserId = UserContext.getCurrentUserId() != null ? UserContext.getCurrentUserId() : userId;

        List<CompletableFuture<List<GeneratedQuestion>>> futures = new ArrayList<>(batchPlans.size());
        for (int index = 0; index < batchPlans.size(); index++) {
            QuestionPlan subPlan = batchPlans.get(index);
            List<MaterialSegment> subSegments = batchSegments.get(index);
            List<String> subPoints = batchKnowledgePoints == null ? List.of() : batchKnowledgePoints.get(index);
            if (subPlan.totalCount() <= 0 || subSegments.isEmpty()) {
                continue;
            }
            futures.add(CompletableFuture.supplyAsync(() -> {
                Long previousUser = UserContext.getCurrentUserId();
                UserContext.setCurrentUserId(inheritedUserId);
                try {
                    return AiUsageContext.callWithScene(inheritedScene, () -> {
                        String userPrompt = buildQuestionUserPrompt(
                                material, subSegments, subPlan, difficultyLevel, subPoints, startPage, endPage, chapterTitles);
                        String content = aiChatService.chat(systemPrompt, userPrompt, modelName, 0.4);
                        return responseParser.parseGenerated(content, subPlan);
                    });
                } finally {
                    if (previousUser == null) {
                        UserContext.clear();
                    } else {
                        UserContext.setCurrentUserId(previousUser);
                    }
                }
            }, questionBatchExecutor));
        }

        List<GeneratedQuestion> merged = new ArrayList<>();
        try {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
            for (CompletableFuture<List<GeneratedQuestion>> future : futures) {
                merged.addAll(future.join());
            }
        } catch (CompletionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof BusinessException businessException) {
                throw businessException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new BusinessException(500, "并发生成题目失败，请重试");
        }
        return responseParser.normalizeQuestionsByPlan(merged, totalPlan);
    }

    /**
     * 构造系统提示词，要求模型严格输出 JSON。
     */
    private String buildQuestionSystemPrompt() {
        return """
                你是一个中文学习出题助手。
                你会收到一组经过检索筛选的资料摘录，请严格只依据这些摘录出题，不要引入资料外知识点。
                请基于用户提供的学习资料生成练习题，并严格只返回 JSON，不要输出 Markdown，不要输出解释。
                出题优先级：优先围绕核心概念、关键流程、重要定义、区别联系、最佳实践、易错点和高价值知识点出题。
                不要把题量浪费在目录、附录、参考链接、版权说明、参考文档等低价值内容上。
                题干直接进入问题，不要出现“根据资料”“资料中”“根据本文”“依据材料”等提示性措辞。
                返回格式必须是：
                {
                  "title": "题集标题",
                  "questions": [
                    {
                      "questionType": "SINGLE",
                      "stemText": "题干",
                      "optionA": "选项A",
                      "optionB": "选项B",
                      "optionC": "选项C",
                      "optionD": "选项D",
                      "correctAnswer": "A",
                      "answerAnalysis": "答案解析",
                      "knowledgePoint": "知识点",
                      "score": 5
                    }
                  ]
                }
                questionType 只允许 SINGLE、MULTIPLE、JUDGE、SHORT_ANSWER。
                SINGLE 必须提供 optionA 到 optionD，correctAnswer 用 A/B/C/D。
                MULTIPLE 必须提供 optionA 到 optionD，至少两个正确选项；correctAnswer 用按字母排序、逗号分隔的字符串，例如 A,C 或 A,B,D，不能使用数组。
                多选题按全部选对计分，少选、多选、错选均为零分，解析须说明每个选项是否正确。
                JUDGE 必须提供 optionA=正确、optionB=错误，correctAnswer 用 正确 或 错误。
                SHORT_ANSWER 不要提供 optionC/optionD，可不提供 optionA/optionB。
                score 必须是正整数。
                题型数量必须严格符合用户要求，不要擅自增减。
                """;
    }

    /**
     * 构造用户提示词，包含题型数量、难度、范围说明和资料摘录。
     */
    private String buildQuestionUserPrompt(
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan questionPlan,
            int difficultyLevel,
            List<String> knowledgePoints,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles
    ) {
        return buildQuestionUserPrompt(
                material, segments, questionPlan, difficultyLevel, knowledgePoints,
                startPage, endPage, chapterTitles, List.of());
    }

    private String buildQuestionUserPrompt(
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan questionPlan,
            int difficultyLevel,
            List<String> knowledgePoints,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles,
            List<String> existingStems
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("请基于以下检索出的资料摘录生成 ").append(questionPlan.totalCount()).append(" 道题。").append(System.lineSeparator());
        builder.append("题型要求: 单选题 ").append(questionPlan.singleCount()).append(" 道，多选题 ")
                .append(questionPlan.multipleCount()).append(" 道，判断题 ")
                .append(questionPlan.judgeCount()).append(" 道，简答题 ")
                .append(questionPlan.shortAnswerCount()).append(" 道。").append(System.lineSeparator());
        builder.append("请严格按照上述题型数量输出，不要缺少，也不要额外增加其他题型。").append(System.lineSeparator());
        builder.append("难度等级: ").append(difficultyLevel).append(" / 5").append(System.lineSeparator());
        if (startPage != null || endPage != null) {
            builder.append("出题页码范围: 第 ").append(startPage == null ? 1 : startPage).append(" 页至第 ")
                    .append(endPage == null ? "末" : endPage).append(" 页").append(System.lineSeparator());
        }
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            builder.append("出题章节范围: ").append(String.join("、", chapterTitles)).append(System.lineSeparator());
        }
        if (!knowledgePoints.isEmpty()) {
            builder.append("出题范围仅限以下知识点（每个至少出一道题）: ")
                    .append(String.join("、", knowledgePoints)).append(System.lineSeparator());
            builder.append("每道题的 knowledgePoint 必须原样使用上述列表中的一个名称；不得使用其他标签、合并标签或扩大范围。")
                    .append(System.lineSeparator());
            builder.append("只考查选定知识点，在资料摘录中缺乏依据时不要编造；严格保留指定题型组合。")
                    .append(System.lineSeparator());
        } else {
            builder.append("题目尽量覆盖不同知识点，严格保留用户指定的题型组合。").append(System.lineSeparator());
        }
        if (existingStems != null && !existingStems.isEmpty()) {
            builder.append("以下题干已在前面批次生成，请尽量考查不同考点或不同角度，避免重复：").append(System.lineSeparator());
            int limit = Math.min(existingStems.size(), 40);
            for (int i = 0; i < limit; i++) {
                String stem = existingStems.get(i);
                builder.append("- ")
                        .append(stem.length() > 40 ? stem.substring(0, 40) + "…" : stem)
                        .append(System.lineSeparator());
            }
        }
        builder.append("优先围绕核心概念、关键流程、重要定义、区别联系、最佳实践、易错点出题，不要围绕目录、附录、参考链接出题。")
                .append(System.lineSeparator());
        builder.append("题干请直接发问，不要写“根据资料”“资料中”等提示性前缀。").append(System.lineSeparator());
        builder.append("题集标题请与资料标题相关。").append(System.lineSeparator());
        builder.append("资料标题: ").append(material.getTitle()).append(System.lineSeparator());
        builder.append("资料摘录: ").append(System.lineSeparator());
        for (MaterialSegment segment : segments) {
            if (!knowledgePoints.isEmpty()) {
                builder.append("[对应知识点: ").append(segment.getKeywords()).append("]");
            }
            builder.append("[片段#").append(segment.getSegmentNo() == null ? "--" : segment.getSegmentNo()).append("]");
            if (segment.getPageNo() != null) {
                builder.append("[第 ").append(segment.getPageNo()).append(" 页]");
            }
            if (StringUtils.hasText(segment.getSectionTitle())) {
                builder.append("[")
                        .append(segment.getSectionTitle().trim())
                        .append("]");
            }
            builder.append(" ")
                    .append(segment.getContentText()).append(System.lineSeparator());
        }
        return builder.toString();
    }

    /**
     * 解析题型数量设置。
     */
    private QuestionPlan resolveQuestionPlan(QuestionGenerateRequest request) {
        Integer singleCount = request.getSingleCount();
        Integer multipleCount = request.getMultipleCount();
        Integer judgeCount = request.getJudgeCount();
        Integer shortAnswerCount = request.getShortAnswerCount();
        boolean explicitTypeCount = singleCount != null || multipleCount != null || judgeCount != null || shortAnswerCount != null;

        if (!explicitTypeCount) {
            int total = request.getQuestionCount() == null ? 5 : request.getQuestionCount();
            return buildDefaultQuestionPlan(total);
        }

        int resolvedSingle = validateTypeCount(singleCount);
        int resolvedMultiple = validateTypeCount(multipleCount);
        int resolvedJudge = validateTypeCount(judgeCount);
        int resolvedShort = validateTypeCount(shortAnswerCount);
        int total = resolvedSingle + resolvedMultiple + resolvedJudge + resolvedShort;
        if (total <= 0) {
            throw new BusinessException("请至少选择一种题型并设置数量");
        }
        if (total > MAX_QUESTION_COUNT) {
            throw new BusinessException("题目总数最多为" + MAX_QUESTION_COUNT + "道");
        }
        return new QuestionPlan(resolvedSingle, resolvedMultiple, resolvedJudge, resolvedShort, total);
    }

    private int validateTypeCount(Integer count) {
        if (count != null && (count < 0 || count > MAX_QUESTION_COUNT)) {
            throw new BusinessException("各题型数量必须在0至" + MAX_QUESTION_COUNT + "之间");
        }
        return count == null ? 0 : count;
    }

    /**
     * 当前端只传总题数时，按默认比例分配单选、判断和简答题。
     */
    private QuestionPlan buildDefaultQuestionPlan(int total) {
        if (total <= 0) {
            throw new BusinessException("题目总数最少为1道");
        }
        if (total > MAX_QUESTION_COUNT) {
            throw new BusinessException("题目总数最多为" + MAX_QUESTION_COUNT + "道");
        }

        int shortAnswerCount = total > 20
                ? Math.min(5, Math.max(1, total / 10))
                : (total >= 5 ? 1 : 0);
        int judgeCount;
        if (total <= 1) {
            judgeCount = 0;
        } else if (total <= 3) {
            judgeCount = 1;
        } else if (total <= 20) {
            judgeCount = Math.max(1, Math.min(3, total / 3));
        } else {
            judgeCount = Math.max(3, Math.min(8, total / 5));
        }
        if (judgeCount + shortAnswerCount >= total) {
            judgeCount = Math.max(0, total - shortAnswerCount - 1);
        }
        int singleCount = total - judgeCount - shortAnswerCount;
        if (singleCount <= 0) {
            singleCount = 1;
            if (judgeCount > 0) {
                judgeCount--;
            } else if (shortAnswerCount > 0) {
                shortAnswerCount--;
            }
        }
        return new QuestionPlan(singleCount, 0, judgeCount, shortAnswerCount, total);
    }

    /**
     * 将资料片段转换成前端片段展示对象。
     */
    private List<RetrievedSegmentVO> toRetrievedSegmentVOListFromMaterialSegments(List<MaterialSegment> segments) {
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
     * 解析题集标题，前端未传时使用资料标题生成默认标题。
     */
    private String resolveQuestionSetTitle(StudyMaterial material, QuestionGenerateRequest request) {
        String requestedTitle = request == null || !StringUtils.hasText(request.getTitle())
                ? null : request.getTitle().trim();
        if (!StringUtils.hasText(requestedTitle)) {
            requestedTitle = (material == null ? "学习资料" : material.getTitle()) + " - AI练习题";
        }
        return requestedTitle.length() <= 200 ? requestedTitle : requestedTitle.substring(0, 200);
    }
}
