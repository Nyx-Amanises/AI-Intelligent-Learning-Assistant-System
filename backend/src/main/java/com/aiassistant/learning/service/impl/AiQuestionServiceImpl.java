package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.MultipleChoiceAnswers;
import com.aiassistant.learning.common.util.QuestionKnowledgeScope;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceQuestionTemplate;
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
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.question.QuestionItemVO;
import com.aiassistant.learning.vo.question.QuestionScopeMetadataVO;
import com.aiassistant.learning.vo.question.QuestionSetDetailVO;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * <p>它会从资料中挑选适合出题的片段，调用 AI 生成 JSON，再把题集和题目保存到数据库。</p>
 */
@Service
public class AiQuestionServiceImpl implements AiQuestionService {

    /** 单次出题数量上限。 */
    private static final int MAX_QUESTION_COUNT = 50;
    /** 单次大模型调用最大出题数，超过后自动分批生成避免输出截断。 */
    private static final int MAX_QUESTIONS_PER_BATCH = 20;
    /** 语义检索最多召回的片段数。 */
    private static final int QUESTION_RETRIEVAL_LIMIT = 14;
    /** 语义检索失败时，兜底最多选取的片段数。 */
    private static final int QUESTION_FALLBACK_SEGMENT_LIMIT = 14;
    /** 大题量（>20 道）出题时最多召回/选取的片段数。 */
    private static final int QUESTION_LARGE_SEGMENT_LIMIT = 24;
    /** 大题量 Map-Reduce 模式下最多保留的上下文片段数。 */
    private static final int QUESTION_MAP_REDUCE_SEGMENT_LIMIT = 20;
    /** 发送给单次大模型的上下文最大字符数，避免提示词过长。 */
    private static final int QUESTION_MAX_CONTEXT_CHARS = 12000;
    /** 大题量（>20 道）或 Map-Reduce 模式下的总上下文最大字符数。 */
    private static final int QUESTION_MAP_REDUCE_MAX_CONTEXT_CHARS = 22000;
    /** 触发 Map-Reduce 分批并发出题的最小题量。 */
    private static final int MAP_REDUCE_MIN_QUESTIONS = 8;
    /** 触发 Map-Reduce 分批并发出题的最小上下文片段数。 */
    private static final int MAP_REDUCE_MIN_SEGMENTS = 6;
    /** 触发知识点混合检索增强的资料最小分段数。 */
    private static final int HYBRID_SCOPE_MIN_SEGMENTS = 20;
    /** 历史出题片段去重回溯的最近题集数。 */
    private static final int RECENT_HISTORY_SET_LIMIT = 10;
    /** 能代表“高价值出题内容”的关键词。 */
    private static final List<String> QUESTION_PRIORITY_TERMS = List.of(
            "核心", "重点", "考点", "关键", "总结", "概念", "原理", "定义", "流程", "步骤", "区别", "对比",
            "结构", "架构", "特性", "特点", "作用", "用途", "应用场景", "最佳实践", "易错", "注意事项",
            "命令", "配置", "参数", "生命周期", "依赖关系", "安全", "性能", "优化"
    );
    /** 低价值片段关键词，这类内容通常不适合拿来出题。 */
    private static final List<String> QUESTION_LOW_SIGNAL_TERMS = List.of(
            "参考文档", "参考链接", "参考资料", "附录", "模板", "目录", "索引", "版权", "鸣谢",
            "官方网址", "官网", "github", "http", "https", "www", "mdpress"
    );
    /** 结构化表达关键词，通常说明片段适合作为题目考点。 */
    private static final List<String> QUESTION_STRUCTURE_TERMS = List.of(
            "包括", "分为", "特点", "优点", "缺点", "作用", "用途", "步骤", "流程",
            "分类", "原则", "区别", "对比", "注意", "实践", "命令", "配置", "参数"
    );
    /** 题干中不希望出现的套话前缀。 */
    private static final List<String> STEM_FILLER_PREFIXES = List.of(
            "根据资料，", "根据资料", "根据学习资料，", "根据学习资料", "根据资料内容，", "根据资料内容",
            "根据材料，", "根据材料", "根据认证指南，", "根据认证指南", "根据学习阶段划分，", "根据学习阶段划分",
            "根据容器与虚拟机的对比，", "根据容器与虚拟机的对比", "根据知识点依赖关系，", "根据知识点依赖关系",
            "资料中提到，", "资料中提到", "资料中指出，", "资料中指出", "资料中写明，", "资料中写明",
            "材料中提到，", "材料中提到", "材料中指出，", "材料中指出", "依据材料，", "依据材料",
            "依据资料，", "依据资料", "结合资料，", "结合资料"
    );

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
    /** 语义检索服务。 */
    private final RetrievalService retrievalService;
    /** 解析 AI 返回 JSON 的工具。 */
    private final ObjectMapper objectMapper;
    /** 编程式事务模板：模型调用完成后，只用一个短事务保存题集。 */
    private final TransactionTemplate transactionTemplate;
    /** Map-Reduce 分批并发出题执行器。 */
    private final Executor questionBatchExecutor;
    /** 题目配图提取与裁剪服务。 */
    private final QuestionImageService questionImageService;
    /** 公共习题集原题提取共享缓存模板 Mapper。 */
    private final StudyResourceQuestionTemplateMapper questionTemplateMapper;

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
        this.retrievalService = retrievalService;
        this.objectMapper = objectMapper;
        this.questionBatchExecutor = questionBatchExecutor != null ? questionBatchExecutor : Runnable::run;
        this.questionImageService = questionImageService;
        this.questionTemplateMapper = questionTemplateMapper;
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
        String promptText = extractMode ? buildExtractSystemPrompt() : buildQuestionSystemPrompt();

        // 公共习题集共享模板缓存复用：命中后 0 Token 秒级克隆为当前用户题集。
        Long linkedResourceId = extractMode ? resolveLinkedResourceId(userId, material) : null;
        String templateScopeKey = extractMode
                ? buildExtractTemplateScopeKey(request, chapterTitles, questionPlan.totalCount())
                : null;
        if (extractMode && linkedResourceId != null
                && !Boolean.TRUE.equals(request.getForceReextract())
                && request.getAnswerMaterialId() == null) {
            CachedExtractHit cached = tryLoadCachedExtractTemplate(linkedResourceId, templateScopeKey);
            if (cached != null) {
                QuestionSet questionSetToSave = existingQuestionSet;
                return transactionTemplate.execute(status -> persistQuestionSet(
                        userId, material, request, questionSetId, questionSetToSave, cached.questions(),
                        difficultyLevel, modelName, promptText, "[SHARED_TEMPLATE_CACHE] resourceId=" + linkedResourceId,
                        cached.generationMode(), cached.sourceSegments(), 1));
            }
        }

        List<MaterialSegment> answerKeySegments = extractMode
                ? resolveAnswerKeySegments(userId, segments, scopedPool, request.getAnswerMaterialId())
                : List.of();
        List<MaterialSegment> contextSegments = extractMode
                ? resolveExtractContextSegments(scopedPool, questionPlan.totalCount())
                : (knowledgePoints.isEmpty()
                        ? resolveQuestionContextSegments(
                                userId,
                                material,
                                scopedPool,
                                questionPlan,
                                chapterTitles
                        )
                        : resolveScopedKnowledgeSegments(
                                userId,
                                material,
                                scopedPool,
                                knowledgePoints,
                                questionPlan.totalCount(),
                                mockMode
                        ));
        String inputText = extractMode
                ? buildExtractUserPrompt(material, contextSegments, answerKeySegments, questionPlan.totalCount(),
                        request.getStartPage(), request.getEndPage(), chapterTitles, Map.of())
                : buildQuestionUserPrompt(
                        material, contextSegments, questionPlan, difficultyLevel, knowledgePoints,
                        request.getStartPage(), request.getEndPage(), chapterTitles);

        // 阶段二：调用模型。此时没有任何事务打开。
        LocalDateTime start = LocalDateTime.now();
        GeneratedQuestionBatch generated = extractMode
                ? callExtractAiOrMock(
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
            validateKnowledgeCoverage(generatedQuestions, knowledgePoints);
        }
        int responseTimeMs = (int) Duration.between(start, LocalDateTime.now()).toMillis();

        // 阶段三：短事务落库；公共习题集首次真实提取后自动回写共享模板供后续用户秒级复用。
        QuestionSet questionSetToSave = existingQuestionSet;
        QuestionSetDetailVO detail = transactionTemplate.execute(status -> persistQuestionSet(
                userId, material, request, questionSetId, questionSetToSave, generatedQuestions,
                difficultyLevel, modelName, promptText, inputText, generated.mode(), contextSegments, responseTimeMs));

        if (extractMode && linkedResourceId != null
                && GenerationModes.LIVE.equals(generated.mode())
                && request.getAnswerMaterialId() == null) {
            saveSharedExtractTemplateQuietly(
                    linkedResourceId, templateScopeKey, request, chapterTitles, material,
                    generatedQuestions, contextSegments, difficultyLevel, userId);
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
            int responseTimeMs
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

    /**
     * 解析当前资料关联的公共学习资源 ID（优先读共享向量绑定字段，再查 study_resource_user）。
     */
    private Long resolveLinkedResourceId(Long userId, StudyMaterial material) {
        if (material == null) return null;
        if (material.getSharedVectorResourceId() != null && material.getSharedVectorResourceId() > 0) {
            return material.getSharedVectorResourceId();
        }
        if (questionTemplateMapper != null && userId != null && material.getId() != null) {
            try {
                return questionTemplateMapper.findLinkedResourceId(userId, material.getId());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private String buildExtractTemplateScopeKey(
            QuestionGenerateRequest request,
            List<String> chapterTitles,
            int targetCount
    ) {
        String raw = "extract|p=" + (request.getStartPage() == null ? "*" : request.getStartPage())
                + "-" + (request.getEndPage() == null ? "*" : request.getEndPage())
                + "|c=" + (chapterTitles == null ? "" : String.join(",", chapterTitles))
                + "|n=" + targetCount;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 32);
        } catch (Exception ex) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    private CachedExtractHit tryLoadCachedExtractTemplate(Long resourceId, String scopeKey) {
        if (questionTemplateMapper == null || resourceId == null || !StringUtils.hasText(scopeKey)) {
            return null;
        }
        try {
            StudyResourceQuestionTemplate template = questionTemplateMapper.findByResourceAndScope(resourceId, scopeKey);
            if (template == null || !StringUtils.hasText(template.getQuestionsJson())) {
                return null;
            }
            List<GeneratedQuestion> questions = objectMapper.readValue(
                    template.getQuestionsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, GeneratedQuestion.class));
            if (questions == null || questions.isEmpty()) {
                return null;
            }
            List<RetrievedSegmentVO> decodedSources = QuestionSetSources.decode(objectMapper, template.getSourceSegmentsJson());
            List<MaterialSegment> segments = decodedSources.stream().map(src -> {
                MaterialSegment seg = new MaterialSegment();
                seg.setId(src.getSegmentId());
                seg.setSegmentNo(src.getSegmentNo());
                seg.setPageNo(src.getPageNo());
                seg.setSectionTitle(src.getSectionTitle());
                seg.setContentText(src.getContentText());
                seg.setKeywords(src.getKeywords());
                return seg;
            }).toList();
            String mode = GenerationModes.normalize(template.getGenerationMode());
            return new CachedExtractHit(questions, segments, GenerationModes.UNKNOWN.equals(mode) ? GenerationModes.LIVE : mode);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void saveSharedExtractTemplateQuietly(
            Long resourceId,
            String scopeKey,
            QuestionGenerateRequest request,
            List<String> chapterTitles,
            StudyMaterial material,
            List<GeneratedQuestion> questions,
            List<MaterialSegment> contextSegments,
            int difficultyLevel,
            Long userId
    ) {
        if (questionTemplateMapper == null || resourceId == null || !StringUtils.hasText(scopeKey)
                || questions == null || questions.isEmpty()) {
            return;
        }
        try {
            String questionsJson = objectMapper.writeValueAsString(questions);
            String sourcesJson = QuestionSetSources.encode(
                    objectMapper, toRetrievedSegmentVOListFromMaterialSegments(contextSegments));
            String scopeLabel = buildScopeLabel(request, chapterTitles);
            int totalScore = questions.stream().mapToInt(GeneratedQuestion::score).sum();

            StudyResourceQuestionTemplate existing = questionTemplateMapper.findByResourceAndScope(resourceId, scopeKey);
            if (existing != null) {
                existing.setTitle(resolveQuestionSetTitle(material, request));
                existing.setScopeLabel(scopeLabel);
                existing.setQuestionCount(questions.size());
                existing.setTotalScore(totalScore);
                existing.setDifficultyLevel(difficultyLevel);
                existing.setGenerationMode(GenerationModes.LIVE);
                existing.setQuestionsJson(questionsJson);
                existing.setSourceSegmentsJson(sourcesJson);
                existing.setUpdatedAt(LocalDateTime.now());
                questionTemplateMapper.updateById(existing);
            } else {
                StudyResourceQuestionTemplate created = new StudyResourceQuestionTemplate();
                created.setResourceId(resourceId);
                created.setScopeKey(scopeKey);
                created.setScopeLabel(scopeLabel);
                created.setTitle(resolveQuestionSetTitle(material, request));
                created.setQuestionCount(questions.size());
                created.setTotalScore(totalScore);
                created.setDifficultyLevel(difficultyLevel);
                created.setGenerationMode(GenerationModes.LIVE);
                created.setQuestionsJson(questionsJson);
                created.setSourceSegmentsJson(sourcesJson);
                created.setCreatedBy(userId);
                questionTemplateMapper.insert(created);
            }
        } catch (Exception ignored) {
            // 共享缓存写入失败不影响用户本次题集发布。
        }
    }

    private String buildScopeLabel(QuestionGenerateRequest request, List<String> chapterTitles) {
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            return "章节：" + String.join("、", chapterTitles);
        }
        if (request.getStartPage() != null || request.getEndPage() != null) {
            return "第 " + (request.getStartPage() == null ? 1 : request.getStartPage())
                    + "-" + (request.getEndPage() == null ? "末" : request.getEndPage()) + " 页";
        }
        return "整份资料";
    }

    private record CachedExtractHit(
            List<GeneratedQuestion> questions,
            List<MaterialSegment> sourceSegments,
            String generationMode
    ) {
    }

    /**
     * 汇总参考答案对照区：支持「单独答案资料」以及「主资料文末集中答案区」自动识别配对。
     */
    private List<MaterialSegment> resolveAnswerKeySegments(
            Long userId,
            List<MaterialSegment> allMaterialSegments,
            List<MaterialSegment> scopedPool,
            Long answerMaterialId
    ) {
        List<MaterialSegment> collected = new ArrayList<>();
        int charBudget = 6000;
        int usedChars = 0;

        // 1. 若用户指定了单独的参考答案资料，校验归属并优先加载其分段
        if (answerMaterialId != null) {
            getOwnedMaterial(userId, answerMaterialId);
            List<MaterialSegment> externalSegments = listMaterialSegments(answerMaterialId);
            if (externalSegments.isEmpty()) {
                throw new BusinessException("所选参考答案资料尚未解析或无文本内容");
            }
            for (MaterialSegment seg : sortQuestionContextSegments(externalSegments)) {
                if (seg == null || !StringUtils.hasText(seg.getContentText())) continue;
                int len = seg.getContentText().length();
                if (!collected.isEmpty() && usedChars + len > charBudget) break;
                collected.add(seg);
                usedChars += len;
            }
            return List.copyOf(collected);
        }

        // 2. 自动检测主资料末尾（含跨页码范围的整本书末尾）是否存在集中答案区
        List<MaterialSegment> orderedAll = sortQuestionContextSegments(allMaterialSegments);
        Set<Long> scopedIds = new HashSet<>();
        for (MaterialSegment s : scopedPool) {
            if (s != null && s.getId() != null) scopedIds.add(s.getId());
        }
        List<MaterialSegment> tailCandidates = new ArrayList<>();
        int scanFloor = Math.max(0, orderedAll.size() - 25);
        for (int i = orderedAll.size() - 1; i >= scanFloor && tailCandidates.size() < 4; i--) {
            MaterialSegment seg = orderedAll.get(i);
            if (seg == null || !StringUtils.hasText(seg.getContentText())) continue;
            if (looksLikeAnswerKeySegment(seg)) {
                tailCandidates.add(seg);
            }
        }
        if (!tailCandidates.isEmpty()) {
            for (MaterialSegment seg : sortQuestionContextSegments(tailCandidates)) {
                if (seg.getId() != null && scopedIds.contains(seg.getId()) && scopedPool.size() <= 8) {
                    continue;
                }
                int len = seg.getContentText().length();
                if (!collected.isEmpty() && usedChars + len > 4500) break;
                collected.add(seg);
                usedChars += len;
            }
        }
        return List.copyOf(collected);
    }

    private boolean looksLikeAnswerKeySegment(MaterialSegment seg) {
        String title = seg.getSectionTitle() == null ? "" : seg.getSectionTitle().toLowerCase(Locale.ROOT);
        String text = seg.getContentText() == null ? "" : seg.getContentText();
        if (title.contains("参考答案") || title.contains("答案与解析") || title.contains("习题解答")
                || title.contains("answer key") || title.contains("solutions")
                || title.endsWith("答案") || title.contains("答案解析")) {
            return true;
        }
        if (text.contains("参考答案") || text.contains("【答案】") || text.contains("答案与解析")
                || text.contains("Answer Key")) {
            return true;
        }
        // 密集题号答案特征：如 "1. A  2. C  3. B  4. D"
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:^|\\s)\\d{1,3}[.、．]\\s*[A-D√×对错]{1,4}(?=\\s|$)").matcher(text);
        int hits = 0;
        while (matcher.find()) {
            hits++;
            if (hits >= 4) return true;
        }
        return false;
    }

    /**
     * 原题提取模式：按原文顺序保留完整连续片段，避免截断题干/选项。
     */
    private List<MaterialSegment> resolveExtractContextSegments(List<MaterialSegment> scopedPool, int targetCount) {
        if (scopedPool == null || scopedPool.isEmpty()) {
            return List.of();
        }
        int segmentCap = Math.min(QUESTION_LARGE_SEGMENT_LIMIT, Math.max(10, targetCount));
        int charBudget = targetCount >= MAP_REDUCE_MIN_QUESTIONS ? 24000 : 14000;
        List<MaterialSegment> ordered = sortQuestionContextSegments(scopedPool);
        List<MaterialSegment> selected = new ArrayList<>();
        int totalChars = 0;
        for (MaterialSegment segment : ordered) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            int len = segment.getContentText().length();
            if (!selected.isEmpty() && (selected.size() >= segmentCap || totalChars + len > charBudget)) {
                break;
            }
            selected.add(segment);
            totalChars += len;
        }
        return selected.isEmpty() ? List.of(ordered.get(0)) : sortQuestionContextSegments(selected);
    }

    /**
     * 原题提取模式的 AI/Mock 调用，支持大题量分块并发提取。
     */
    private GeneratedQuestionBatch callExtractAiOrMock(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<MaterialSegment> answerKeySegments,
            QuestionPlan questionPlan,
            int difficultyLevel,
            String modelName,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles
    ) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return new GeneratedQuestionBatch(
                    buildMockQuestions(material, segments, questionPlan, difficultyLevel),
                    GenerationModes.MOCK);
        }

        int targetCount = questionPlan.totalCount();
        Map<Integer, List<QuestionImageService.QuestionImageAsset>> pageImages = extractEmbeddedImagesForSegments(
                userId, material, segments);
        String systemPrompt = buildExtractSystemPrompt();
        List<ExtractedQuestionEntry> rawExtracted;
        if (targetCount >= 12 && segments.size() >= MAP_REDUCE_MIN_SEGMENTS) {
            int batchCount = Math.min(4, Math.max(2, (int) Math.ceil(targetCount / 10.0D)));
            batchCount = Math.min(batchCount, Math.max(2, segments.size() / 2));
            List<List<MaterialSegment>> segmentBatches = partitionList(segments, batchCount);
            int[] quotas = distributeCount(targetCount, segmentBatches.size(), 0);
            String inheritedScene = AiUsageContext.currentSceneOrDefault(AiUsageContext.SCENE_QUIZ_GENERATE);
            Long inheritedUserId = UserContext.getCurrentUserId() != null ? UserContext.getCurrentUserId() : userId;

            List<CompletableFuture<List<ExtractedQuestionEntry>>> futures = new ArrayList<>(segmentBatches.size());
            for (int i = 0; i < segmentBatches.size(); i++) {
                List<MaterialSegment> subSegments = segmentBatches.get(i);
                int subQuota = Math.max(1, quotas[i]);
                futures.add(CompletableFuture.supplyAsync(() -> {
                    Long previousUser = UserContext.getCurrentUserId();
                    UserContext.setCurrentUserId(inheritedUserId);
                    try {
                        return AiUsageContext.callWithScene(inheritedScene, () -> {
                            String userPrompt = buildExtractUserPrompt(
                                    material, subSegments, answerKeySegments, subQuota,
                                    startPage, endPage, chapterTitles, pageImages);
                            String content = aiChatService.chat(systemPrompt, userPrompt, modelName, 0.2);
                            return parseExtractedQuestions(content, subQuota, false);
                        });
                    } finally {
                        if (previousUser == null) UserContext.clear();
                        else UserContext.setCurrentUserId(previousUser);
                    }
                }, questionBatchExecutor));
            }
            rawExtracted = new ArrayList<>();
            Set<String> seenStems = new HashSet<>();
            try {
                CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                for (CompletableFuture<List<ExtractedQuestionEntry>> future : futures) {
                    for (ExtractedQuestionEntry entry : future.join()) {
                        String stemKey = normalizeSignalText(entry.question().stemText());
                        if (StringUtils.hasText(stemKey) && seenStems.add(stemKey)) {
                            rawExtracted.add(entry);
                            if (rawExtracted.size() >= targetCount) break;
                        }
                    }
                    if (rawExtracted.size() >= targetCount) break;
                }
            } catch (CompletionException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof BusinessException businessException) throw businessException;
                if (cause instanceof RuntimeException runtimeException) throw runtimeException;
                throw new BusinessException(500, "并发提取习题失败，请重试");
            }
            if (rawExtracted.isEmpty()) {
                throw new BusinessException("未能从所选范围提取出有效习题，请确认所选页码包含题目正文后重试");
            }
        } else {
            String userPrompt = buildExtractUserPrompt(
                    material, segments, answerKeySegments, targetCount, startPage, endPage, chapterTitles, pageImages);
            String content = aiChatService.chat(systemPrompt, userPrompt, modelName, 0.2);
            rawExtracted = parseExtractedQuestions(content, targetCount, true);
        }

        List<GeneratedQuestion> finalQuestions = attachFallbackDiagramsIfNeeded(
                userId, material, segments, rawExtracted, modelName);
        return new GeneratedQuestionBatch(finalQuestions, GenerationModes.LIVE);
    }

    private Map<Integer, List<QuestionImageService.QuestionImageAsset>> extractEmbeddedImagesForSegments(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments
    ) {
        if (questionImageService == null || segments == null || segments.isEmpty()) {
            return Map.of();
        }
        Set<Integer> pages = new HashSet<>();
        for (MaterialSegment segment : segments) {
            if (segment != null && segment.getPageNo() != null && segment.getPageNo() > 0) {
                pages.add(segment.getPageNo());
            }
        }
        return questionImageService.extractEmbeddedImages(userId, material, pages);
    }

    /**
     * 对于题干引用图示但尚未包含 Markdown 图片的题目，触发视觉裁剪或原卷参考附图兜底。
     */
    private List<GeneratedQuestion> attachFallbackDiagramsIfNeeded(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<ExtractedQuestionEntry> entries,
            String modelName
    ) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        if (questionImageService == null) {
            return entries.stream().map(ExtractedQuestionEntry::question).toList();
        }
        Map<Integer, QuestionImageService.QuestionImageAsset> pageCache = new HashMap<>();
        Integer fallbackDefaultPage = segments.stream()
                .map(MaterialSegment::getPageNo)
                .filter(p -> p != null && p > 0)
                .findFirst()
                .orElse(null);

        List<GeneratedQuestion> result = new ArrayList<>(entries.size());
        int resolvedCount = 0;
        for (ExtractedQuestionEntry entry : entries) {
            GeneratedQuestion q = entry.question();
            String stem = q.stemText();
            if (resolvedCount < 6 && needsDiagramFallback(stem)) {
                Integer targetPage = entry.pageNo() != null && entry.pageNo() > 0
                        ? entry.pageNo()
                        : inferQuestionPageNo(stem, segments, fallbackDefaultPage);
                if (targetPage != null && targetPage > 0) {
                    QuestionImageService.QuestionImageAsset asset = questionImageService
                            .resolveFallbackDiagramForQuestion(userId, material, targetPage, stem, modelName, pageCache);
                    if (asset != null && StringUtils.hasText(asset.url())) {
                        String enrichedStem = stem + "\n\n![" + asset.label() + "](" + asset.url() + ")";
                        q = new GeneratedQuestion(
                                q.questionType(), enrichedStem, q.optionA(), q.optionB(), q.optionC(), q.optionD(),
                                q.correctAnswer(), q.answerAnalysis(), q.knowledgePoint(), q.score());
                        resolvedCount++;
                    }
                }
            }
            result.add(q);
        }
        return result;
    }

    private boolean needsDiagramFallback(String stemText) {
        if (!StringUtils.hasText(stemText) || stemText.contains("![")) {
            return false;
        }
        return stemText.matches("(?s).*(?:如图|下图|见图|右图|左图|上图|图中|图示|示意图|电路图|波形图|流程图|图\\s*[0-9一二三四五六七八九十]).*");
    }

    private Integer inferQuestionPageNo(String stemText, List<MaterialSegment> segments, Integer defaultPage) {
        String normalizedStem = normalizeSignalText(stemText);
        if (StringUtils.hasText(normalizedStem)) {
            String probe = normalizedStem.length() > 14 ? normalizedStem.substring(0, 14) : normalizedStem;
            for (MaterialSegment segment : segments) {
                if (segment == null || segment.getPageNo() == null) continue;
                if (normalizeSignalText(segment.getContentText()).contains(probe)) {
                    return segment.getPageNo();
                }
            }
        }
        return defaultPage;
    }

    private String buildExtractSystemPrompt() {
        return """
                你是一个精准的中文习题结构化提取助手。
                你会收到一份 PDF 习题集/试卷的文本摘录（可能附带已抽取的 [可用配图] Markdown 链接），请从中忠实提取原题并转换为标准 JSON，不要输出 Markdown 代码块，不要输出任何额外解释。
                提取原则：
                1. 忠实保留原题的题干、选项、公式（可用 LaTeX 如 $x^2$ 表示）与数值，不要擅自编造资料中不存在的题目。
                2. 题型自动映射：单选题 -> SINGLE，多选题/不定项 -> MULTIPLE，判断题 -> JUDGE，填空题/计算题/证明题/简答题 -> SHORT_ANSWER。
                3. 若摘录中已包含原卷答案与解析，严格以原卷为准；若原卷未附答案，请准确求解补全 correctAnswer 与 answerAnalysis，并在解析末尾注明“（参考答案由 AI 补全）”。
                4. 如果某道题题干依赖同页的 [可用配图]（如出现“如图/下图/图1”），请直接把对应的 Markdown 图片 `![配图说明](/api/question-images/...)` 换行附加在 `stemText` 中；不要捏造不存在的图片链接。
                5. 请在每道题中记录其所在页码 `pageNo`（取自摘录中的 `[第 X 页]`，无页码可省略）。
                6. 忽略目录、封面、页眉页脚、纯提示文字与残缺不完整的半截题目。
                7. 返回格式必须是：
                {
                  "title": "题集标题",
                  "questions": [
                    {
                      "questionType": "SINGLE",
                      "pageNo": 3,
                      "stemText": "原题题干（如有配图可换行附带 ![配图](/api/question-images/xxx.png)）",
                      "optionA": "选项A",
                      "optionB": "选项B",
                      "optionC": "选项C",
                      "optionD": "选项D",
                      "correctAnswer": "A",
                      "answerAnalysis": "答案解析",
                      "knowledgePoint": "所属知识点",
                      "score": 5
                    }
                  ]
                }
                SINGLE 必须提供 optionA 到 optionD，correctAnswer 用 A/B/C/D。
                MULTIPLE 必须提供 optionA 到 optionD，至少两个正确选项，correctAnswer 用逗号分隔字母如 A,C。
                JUDGE 必须提供 optionA=正确、optionB=错误，correctAnswer 用 正确 或 错误。
                SHORT_ANSWER 不要提供 optionC/optionD，correctAnswer 填完整参考答案。
                """;
    }

    private String buildExtractUserPrompt(
            StudyMaterial material,
            List<MaterialSegment> segments,
            List<MaterialSegment> answerKeySegments,
            int maxCount,
            Integer startPage,
            Integer endPage,
            List<String> chapterTitles,
            Map<Integer, List<QuestionImageService.QuestionImageAsset>> pageImages
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("请从以下习题集原文中按原卷顺序提取最多 ").append(maxCount).append(" 道完整原题。").append(System.lineSeparator());
        builder.append("如果原文包含的完整题目少于 ").append(maxCount).append(" 道，请只提取真实存在的原题，不要凑数编造。").append(System.lineSeparator());
        if (startPage != null || endPage != null) {
            builder.append("提取页码范围: 第 ").append(startPage == null ? 1 : startPage).append(" 页至第 ")
                    .append(endPage == null ? "末" : endPage).append(" 页").append(System.lineSeparator());
        }
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            builder.append("提取章节范围: ").append(String.join("、", chapterTitles)).append(System.lineSeparator());
        }
        builder.append("习题集名称: ").append(material.getTitle()).append(System.lineSeparator());
        if (pageImages != null && pageImages.containsKey(0) && !pageImages.get(0).isEmpty()) {
            builder.append("文档可用配图: ");
            for (QuestionImageService.QuestionImageAsset img : pageImages.get(0)) {
                builder.append("![").append(img.label()).append("](").append(img.url()).append(") ");
            }
            builder.append(System.lineSeparator());
        }
        builder.append("习题集原文摘录: ").append(System.lineSeparator());
        Set<Integer> emittedImagePages = new HashSet<>();
        for (MaterialSegment segment : segments) {
            builder.append("[片段#").append(segment.getSegmentNo() == null ? "--" : segment.getSegmentNo()).append("]");
            if (segment.getPageNo() != null) {
                builder.append("[第 ").append(segment.getPageNo()).append(" 页]");
            }
            if (StringUtils.hasText(segment.getSectionTitle())) {
                builder.append("[").append(segment.getSectionTitle().trim()).append("]");
            }
            builder.append(" ").append(segment.getContentText()).append(System.lineSeparator());
            if (segment.getPageNo() != null && pageImages != null
                    && emittedImagePages.add(segment.getPageNo())) {
                List<QuestionImageService.QuestionImageAsset> imgs = pageImages.get(segment.getPageNo());
                if (imgs != null && !imgs.isEmpty()) {
                    builder.append("[第 ").append(segment.getPageNo()).append(" 页可用配图]: ");
                    for (QuestionImageService.QuestionImageAsset img : imgs) {
                        builder.append("![").append(img.label()).append("](").append(img.url()).append(") ");
                    }
                    builder.append(System.lineSeparator());
                }
            }
        }
        if (answerKeySegments != null && !answerKeySegments.isEmpty()) {
            builder.append(System.lineSeparator())
                    .append("【参考答案与解析对照区】（请严格按题号将上述题目与以下参考答案逐题配对，优先采用对照区答案与解析）：")
                    .append(System.lineSeparator());
            for (MaterialSegment answerSeg : answerKeySegments) {
                if (answerSeg.getPageNo() != null) {
                    builder.append("[答案第 ").append(answerSeg.getPageNo()).append(" 页] ");
                }
                builder.append(answerSeg.getContentText()).append(System.lineSeparator());
            }
        }
        return builder.toString();
    }

    /**
     * 解析原题提取结果：不强制固定题型配比，容错过滤个别残缺项，保留所有合法原题。
     */
    private List<ExtractedQuestionEntry> parseExtractedQuestions(String content, int maxCount, boolean requireNonEmpty) {
        try {
            String normalized = normalizeJsonContent(content);
            GeneratedQuestionSetPayload payload = objectMapper.readValue(normalized, GeneratedQuestionSetPayload.class);
            if (payload == null || payload.questions == null || payload.questions.isEmpty()) {
                if (requireNonEmpty) {
                    throw new BusinessException("未能从该习题集提取出有效题目，请调整页码范围或重试");
                }
                return List.of();
            }
            List<ExtractedQuestionEntry> extracted = new ArrayList<>();
            for (GeneratedQuestionPayload item : payload.questions) {
                if (extracted.size() >= maxCount) break;
                if (item == null || !StringUtils.hasText(item.stemText)) continue;
                String questionType = normalizeQuestionType(item.questionType);
                if (!Set.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER").contains(questionType)) {
                    questionType = "SHORT_ANSWER";
                }
                try {
                    if ("MULTIPLE".equals(questionType)
                            && (!StringUtils.hasText(item.optionA) || !StringUtils.hasText(item.optionB)
                            || !StringUtils.hasText(item.optionC) || !StringUtils.hasText(item.optionD))) {
                        continue;
                    }
                    String optionA = "JUDGE".equals(questionType) ? "正确" : trimToNull(item.optionA);
                    String optionB = "JUDGE".equals(questionType) ? "错误" : trimToNull(item.optionB);
                    String optionC = "JUDGE".equals(questionType) || "SHORT_ANSWER".equals(questionType) ? null : trimToNull(item.optionC);
                    String optionD = "JUDGE".equals(questionType) || "SHORT_ANSWER".equals(questionType) ? null : trimToNull(item.optionD);
                    String correctAnswer = normalizeCorrectAnswer(questionType, item.correctAnswer);
                    if ("SINGLE".equals(questionType)) {
                        String selectedOption = switch (correctAnswer) {
                            case "A" -> optionA;
                            case "B" -> optionB;
                            case "C" -> optionC;
                            case "D" -> optionD;
                            default -> null;
                        };
                        if (!StringUtils.hasText(selectedOption)) continue;
                    }
                    GeneratedQuestion q = new GeneratedQuestion(
                            questionType,
                            sanitizeQuestionStem(item.stemText, questionType),
                            optionA,
                            optionB,
                            optionC,
                            optionD,
                            correctAnswer,
                            trimToNull(item.answerAnalysis),
                            trimToNull(item.knowledgePoint),
                            item.score == null || item.score <= 0 ? ("SHORT_ANSWER".equals(questionType) ? 10 : 5) : item.score
                    );
                    extracted.add(new ExtractedQuestionEntry(q, item.pageNo));
                } catch (BusinessException ignored) {
                    // 单道残缺原题跳过，不影响整卷其余合法原题。
                }
            }
            if (extracted.isEmpty() && requireNonEmpty) {
                throw new BusinessException("未能从该习题集提取出符合格式的有效题目，请调整页码范围后重试");
            }
            return extracted;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "解析习题提取结果失败: " + exception.getMessage());
        }
    }

    private record ExtractedQuestionEntry(GeneratedQuestion question, Integer pageNo) {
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
                    ? buildMockQuestions(material, segments, questionPlan, difficultyLevel)
                    : buildScopedMockQuestions(segments, questionPlan, difficultyLevel, knowledgePoints);
            return new GeneratedQuestionBatch(questions, GenerationModes.MOCK);
        }

        if (shouldUseMapReduce(questionPlan, segments, knowledgePoints)) {
            List<GeneratedQuestion> merged = generateQuestionsMapReduce(
                    userId, material, segments, questionPlan, difficultyLevel, modelName,
                    knowledgePoints, startPage, endPage, chapterTitles);
            return new GeneratedQuestionBatch(merged, GenerationModes.LIVE);
        }

        List<QuestionPlan> batches = splitQuestionPlanIntoBatches(questionPlan, MAX_QUESTIONS_PER_BATCH);
        List<GeneratedQuestion> merged = new ArrayList<>(questionPlan.totalCount());
        List<String> existingStems = new ArrayList<>();
        for (QuestionPlan batchPlan : batches) {
            String userPrompt = buildQuestionUserPrompt(
                    material, segments, batchPlan, difficultyLevel, knowledgePoints,
                    startPage, endPage, chapterTitles, existingStems);
            String content = aiChatService.chat(buildQuestionSystemPrompt(), userPrompt, modelName, 0.4);
            List<GeneratedQuestion> batchQuestions = parseGeneratedQuestions(content, batchPlan);
            merged.addAll(batchQuestions);
            for (GeneratedQuestion item : batchQuestions) {
                if (StringUtils.hasText(item.stemText())) {
                    existingStems.add(item.stemText().trim());
                }
            }
        }
        return new GeneratedQuestionBatch(merged, GenerationModes.LIVE);
    }

    private boolean shouldUseMapReduce(
            QuestionPlan questionPlan,
            List<MaterialSegment> segments,
            List<String> knowledgePoints
    ) {
        if (questionPlan.totalCount() < MAP_REDUCE_MIN_QUESTIONS || segments.size() < MAP_REDUCE_MIN_SEGMENTS) {
            return false;
        }
        if (!knowledgePoints.isEmpty() && knowledgePoints.size() < 2) {
            return false;
        }
        return true;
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

        List<QuestionPlan> batchPlans = splitQuestionPlan(totalPlan, batchCount);
        List<List<String>> batchKnowledgePoints = knowledgePoints.isEmpty()
                ? null : partitionList(knowledgePoints, batchPlans.size());
        List<List<MaterialSegment>> batchSegments = knowledgePoints.isEmpty()
                ? partitionList(segments, batchPlans.size())
                : buildScopedBatchSegments(segments, batchKnowledgePoints);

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
                        return parseGeneratedQuestions(content, subPlan);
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
        return normalizeQuestionsByPlan(merged, totalPlan);
    }

    private List<QuestionPlan> splitQuestionPlan(QuestionPlan plan, int batchCount) {
        int[] singles = distributeCount(plan.singleCount(), batchCount, 0);
        int[] multiples = distributeCount(plan.multipleCount(), batchCount, 1);
        int[] judges = distributeCount(plan.judgeCount(), batchCount, 2);
        int[] shorts = distributeCount(plan.shortAnswerCount(), batchCount, 3);
        List<QuestionPlan> result = new ArrayList<>(batchCount);
        for (int i = 0; i < batchCount; i++) {
            int total = singles[i] + multiples[i] + judges[i] + shorts[i];
            if (total > 0) {
                result.add(new QuestionPlan(singles[i], multiples[i], judges[i], shorts[i], total));
            }
        }
        return result;
    }

    private int[] distributeCount(int total, int buckets, int offset) {
        int[] counts = new int[buckets];
        if (total <= 0 || buckets <= 0) {
            return counts;
        }
        int base = total / buckets;
        int rem = total % buckets;
        for (int i = 0; i < buckets; i++) {
            counts[i] = base;
        }
        for (int i = 0; i < rem; i++) {
            counts[(i + offset) % buckets]++;
        }
        return counts;
    }

    private <T> List<List<T>> partitionList(List<T> items, int parts) {
        int actualParts = Math.max(1, Math.min(parts, items.size()));
        List<List<T>> result = new ArrayList<>(actualParts);
        int size = items.size();
        for (int i = 0; i < actualParts; i++) {
            int from = (int) Math.floor((double) i * size / actualParts);
            int to = (int) Math.floor((double) (i + 1) * size / actualParts);
            if (to <= from) {
                to = Math.min(size, from + 1);
            }
            result.add(items.subList(from, to));
        }
        return result;
    }

    private List<List<MaterialSegment>> buildScopedBatchSegments(
            List<MaterialSegment> allScopedSegments,
            List<List<String>> batchKnowledgePoints
    ) {
        List<List<MaterialSegment>> result = new ArrayList<>(batchKnowledgePoints.size());
        for (List<String> points : batchKnowledgePoints) {
            Set<String> pointSet = new HashSet<>(points);
            List<MaterialSegment> matched = allScopedSegments.stream()
                    .filter(seg -> seg != null && pointSet.contains(seg.getKeywords()))
                    .toList();
            result.add(matched.isEmpty() ? allScopedSegments : matched);
        }
        return result;
    }

    private record GeneratedQuestionBatch(List<GeneratedQuestion> questions, String mode) {
    }

    /** 将超过单批上限的出题计划均衡拆分，确保各批题型合计严格等于原计划。 */
    private List<QuestionPlan> splitQuestionPlanIntoBatches(QuestionPlan plan, int maxPerBatch) {
        int total = plan.totalCount();
        if (total <= maxPerBatch) {
            return List.of(plan);
        }
        int batchCount = (total + maxPerBatch - 1) / maxPerBatch;
        int[] remaining = {plan.singleCount(), plan.multipleCount(), plan.judgeCount(), plan.shortAnswerCount()};
        int[][] batches = new int[batchCount][4];
        int[] targets = new int[batchCount];
        int base = total / batchCount;
        int extra = total % batchCount;
        for (int i = 0; i < batchCount; i++) {
            targets[i] = base + (i < extra ? 1 : 0);
        }
        int cursor = 0;
        for (int typeIdx = 0; typeIdx < 4; typeIdx++) {
            while (remaining[typeIdx] > 0) {
                if (sumRow(batches[cursor]) < targets[cursor]) {
                    batches[cursor][typeIdx]++;
                    remaining[typeIdx]--;
                }
                cursor = (cursor + 1) % batchCount;
            }
        }
        List<QuestionPlan> plans = new ArrayList<>(batchCount);
        for (int i = 0; i < batchCount; i++) {
            int bTotal = sumRow(batches[i]);
            if (bTotal > 0) {
                plans.add(new QuestionPlan(batches[i][0], batches[i][1], batches[i][2], batches[i][3], bTotal));
            }
        }
        return plans;
    }

    private int sumRow(int[] row) {
        return row[0] + row[1] + row[2] + row[3];
    }

    /**
     * 为指定知识点选择证据片段：先做精确/标题/频次与目录降权筛选，长资料再叠加 BM25+向量混合检索补充语义依据。
     */
    private List<MaterialSegment> resolveScopedKnowledgeSegments(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> scopedPool,
            List<String> knowledgePoints,
            int questionCount,
            boolean mockMode
    ) {
        int maxPerPoint = (!mockMode && scopedPool.size() > QUESTION_FALLBACK_SEGMENT_LIMIT) ? 2 : 1;
        List<MaterialSegment> exactSelected = new ArrayList<>(
                QuestionKnowledgeScope.selectSegments(scopedPool, knowledgePoints, maxPerPoint));
        if (mockMode || scopedPool.size() <= HYBRID_SCOPE_MIN_SEGMENTS) {
            return List.copyOf(exactSelected);
        }

        Map<Long, MaterialSegment> allowedById = new HashMap<>();
        for (MaterialSegment segment : scopedPool) {
            if (segment != null && segment.getId() != null) {
                allowedById.put(segment.getId(), segment);
            }
        }
        Set<Long> selectedIds = new HashSet<>();
        for (MaterialSegment segment : exactSelected) {
            if (segment.getId() != null) {
                selectedIds.add(segment.getId());
            }
        }

        int charBudget = questionCount >= MAP_REDUCE_MIN_QUESTIONS
                ? QUESTION_MAP_REDUCE_MAX_CONTEXT_CHARS : QUESTION_MAX_CONTEXT_CHARS;
        int currentChars = exactSelected.stream()
                .mapToInt(seg -> seg.getContentText() == null ? 0 : seg.getContentText().length())
                .sum();

        for (String point : knowledgePoints) {
            if (currentChars >= charBudget) {
                break;
            }
            try {
                RetrievalService.RetrievalResult result = retrievalService.retrieve(
                        userId, material.getId(), point, 4, RetrievalService.STRATEGY_HYBRID_RRF);
                if (result == null || result.segments() == null) {
                    continue;
                }
                int addedForPoint = 0;
                for (RetrievedSegment hit : result.segments()) {
                    if (addedForPoint >= 1 || currentChars >= charBudget) {
                        break;
                    }
                    if (hit == null || hit.segmentId() == null || selectedIds.contains(hit.segmentId())) {
                        continue;
                    }
                    MaterialSegment allowed = allowedById.get(hit.segmentId());
                    if (allowed == null || !StringUtils.hasText(allowed.getContentText())) {
                        continue;
                    }
                    if (computeQuestionContextScore(allowed) < 0D) {
                        continue;
                    }
                    MaterialSegment copy = new MaterialSegment();
                    copy.setId(allowed.getId());
                    copy.setMaterialId(allowed.getMaterialId());
                    copy.setSegmentNo(allowed.getSegmentNo());
                    copy.setPageNo(allowed.getPageNo());
                    copy.setSectionTitle(allowed.getSectionTitle());
                    copy.setKeywords(point);
                    copy.setContentText(allowed.getContentText());
                    exactSelected.add(copy);
                    selectedIds.add(allowed.getId());
                    currentChars += copy.getContentText().length();
                    addedForPoint++;
                }
            } catch (Exception ignored) {
                // 混合检索不可用时保留精确匹配证据，不阻断出题。
            }
        }
        return List.copyOf(exactSelected);
    }

    /**
     * 为出题任务选择上下文片段。
     * 长资料采用「全书/范围分层分桶抽样 + 历史出题片段降权 + 语义检索融合」，保证覆盖均匀且反复出题不撞车。
     */
    private List<MaterialSegment> resolveQuestionContextSegments(
            Long userId,
            StudyMaterial material,
            List<MaterialSegment> scopedSegments,
            QuestionPlan questionPlan,
            List<String> chapterTitles
    ) {
        int segmentLimit = resolveQuestionContextSegmentLimit(questionPlan.totalCount());
        Map<Long, Integer> recentUsage = scopedSegments.size() > segmentLimit
                ? loadRecentlyUsedSegmentCounts(userId, material.getId())
                : Map.of();

        Map<Long, Double> semanticScoreById = new HashMap<>();
        List<RetrievedSegment> retrievedSegments = List.of();
        try {
            retrievedSegments = retrievalService.retrieveMaterialSegments(
                    userId,
                    material.getId(),
                    buildQuestionRetrievalQuery(material, chapterTitles),
                    Math.max(QUESTION_RETRIEVAL_LIMIT, segmentLimit)
            );
            if (retrievedSegments != null) {
                for (RetrievedSegment retrieved : retrievedSegments) {
                    if (retrieved != null && retrieved.segmentId() != null && retrieved.score() != null) {
                        semanticScoreById.put(retrieved.segmentId(), retrieved.score());
                    }
                }
            }
        } catch (Exception ignored) {
            retrievedSegments = List.of();
        }

        // 长资料/多段范围：直接在目标分段池上按全书顺序分桶抽样，兼顾语义分、结构价值分与历史去重。
        if (scopedSegments.size() > segmentLimit) {
            return selectStratifiedQuestionContextSegments(
                    scopedSegments, semanticScoreById, recentUsage, questionPlan.totalCount());
        }

        if (retrievedSegments == null || retrievedSegments.isEmpty()) {
            return buildFallbackQuestionContextSegments(scopedSegments, questionPlan.totalCount());
        }

        Set<Long> allowedIds = new HashSet<>();
        for (MaterialSegment seg : scopedSegments) {
            if (seg != null && seg.getId() != null) {
                allowedIds.add(seg.getId());
            }
        }
        List<RetrievedSegment> filteredRetrieved = retrievedSegments.stream()
                .filter(hit -> hit != null && (hit.segmentId() == null || allowedIds.isEmpty() || allowedIds.contains(hit.segmentId())))
                .toList();
        if (filteredRetrieved.isEmpty()) {
            return buildFallbackQuestionContextSegments(scopedSegments, questionPlan.totalCount());
        }
        return selectQuestionContextFromRetrievedSegments(filteredRetrieved, questionPlan.totalCount());
    }

    /**
     * 读取用户在该资料下最近若干次已发布题集用过的片段频次，供重复出题降权。
     */
    private Map<Long, Integer> loadRecentlyUsedSegmentCounts(Long userId, Long materialId) {
        try {
            List<QuestionSet> recentSets = questionSetMapper.selectList(new LambdaQueryWrapper<QuestionSet>()
                    .select(QuestionSet::getSourceSegmentsJson)
                    .eq(QuestionSet::getUserId, userId)
                    .eq(QuestionSet::getMaterialId, materialId)
                    .eq(QuestionSet::getStatus, "PUBLISHED")
                    .orderByDesc(QuestionSet::getId)
                    .last("limit " + RECENT_HISTORY_SET_LIMIT));
            if (recentSets == null || recentSets.isEmpty()) {
                return Map.of();
            }
            Map<Long, Integer> counts = new HashMap<>();
            for (QuestionSet set : recentSets) {
                List<RetrievedSegmentVO> sources = QuestionSetSources.decode(objectMapper, set.getSourceSegmentsJson());
                for (RetrievedSegmentVO source : sources) {
                    if (source != null && source.getSegmentId() != null) {
                        counts.merge(source.getSegmentId(), 1, Integer::sum);
                    }
                }
            }
            return counts;
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private int resolveQuestionRetrievalLimit(int questionCount) {
        if (questionCount <= 20) {
            return QUESTION_RETRIEVAL_LIMIT;
        }
        return Math.min(QUESTION_LARGE_SEGMENT_LIMIT, QUESTION_RETRIEVAL_LIMIT + (questionCount - 20 + 2) / 3);
    }

    /**
     * 全书分层分桶抽样：将目标分段池按原文顺序均匀切分为多个区段，每区段轮转挑选高分且未在近期出过题的片段。
     */
    private List<MaterialSegment> selectStratifiedQuestionContextSegments(
            List<MaterialSegment> scopedSegments,
            Map<Long, Double> semanticScoreById,
            Map<Long, Integer> recentUsage,
            int questionCount
    ) {
        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        List<MaterialSegment> validSegments = scopedSegments.stream()
                .filter(seg -> seg != null && StringUtils.hasText(seg.getContentText()))
                .toList();
        if (validSegments.isEmpty()) {
            return List.of();
        }

        int bucketCount = Math.min(segmentLimit, Math.max(4, Math.min(8, validSegments.size() / 4)));
        List<List<QuestionContextCandidate>> buckets = new ArrayList<>(bucketCount);
        for (int b = 0; b < bucketCount; b++) {
            int from = (int) Math.floor((double) b * validSegments.size() / bucketCount);
            int to = (int) Math.floor((double) (b + 1) * validSegments.size() / bucketCount);
            List<QuestionContextCandidate> bucketCandidates = new ArrayList<>();
            for (int idx = from; idx < to; idx++) {
                MaterialSegment seg = validSegments.get(idx);
                double semScore = seg.getId() == null ? 0D : semanticScoreById.getOrDefault(seg.getId(), 0D);
                int usedCount = seg.getId() == null ? 0 : recentUsage.getOrDefault(seg.getId(), 0);
                double historyPenalty = Math.min(0.75D, usedCount * 0.32D);
                double rankScore = semScore * 0.65D + computeQuestionContextScore(seg) - historyPenalty;
                bucketCandidates.add(new QuestionContextCandidate(seg, rankScore, idx));
            }
            bucketCandidates.sort(Comparator.comparingDouble(QuestionContextCandidate::rankScore).reversed()
                    .thenComparingInt(QuestionContextCandidate::originalIndex));
            buckets.add(bucketCandidates);
        }

        List<MaterialSegment> selected = new ArrayList<>();
        pickFromBucketsRoundRobin(selected, buckets, segmentLimit, true);
        pickFromBucketsRoundRobin(selected, buckets, segmentLimit, false);
        if (selected.isEmpty()) {
            selected.add(validSegments.get(0));
        }
        return trimQuestionContextSegments(sortQuestionContextSegments(selected), questionCount);
    }

    private void pickFromBucketsRoundRobin(
            List<MaterialSegment> selected,
            List<List<QuestionContextCandidate>> buckets,
            int segmentLimit,
            boolean strict
    ) {
        boolean progressed = true;
        int[] pointers = new int[buckets.size()];
        while (selected.size() < segmentLimit && progressed) {
            progressed = false;
            for (int b = 0; b < buckets.size() && selected.size() < segmentLimit; b++) {
                List<QuestionContextCandidate> bucket = buckets.get(b);
                while (pointers[b] < bucket.size()) {
                    MaterialSegment candidate = bucket.get(pointers[b]++).segment();
                    if (!isQuestionContextDuplicate(candidate, selected, strict)) {
                        selected.add(candidate);
                        progressed = true;
                        break;
                    }
                }
            }
        }
    }

    /**
     * 构造语义检索查询词（仅保留主题与概念锚点，移除题量/题型/难度等控制指令噪音）。
     */
    private String buildQuestionRetrievalQuery(StudyMaterial material, List<String> chapterTitles) {
        StringBuilder query = new StringBuilder();
        if (material != null && StringUtils.hasText(material.getTitle())) {
            query.append(material.getTitle().trim()).append(' ');
        }
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            query.append(String.join(" ", chapterTitles)).append(' ');
        }
        query.append("核心概念 关键原理 重要定义 流程步骤 对比区别 典型应用 易错点");
        return query.toString().trim();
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
     * 语义检索失败时，根据启发式分数从全部片段里选上下文。
     */
    private List<MaterialSegment> buildFallbackQuestionContextSegments(List<MaterialSegment> allSegments, int questionCount) {
        if (allSegments == null || allSegments.isEmpty()) {
            return List.of();
        }

        List<QuestionContextCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < allSegments.size(); index++) {
            MaterialSegment segment = allSegments.get(index);
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            candidates.add(new QuestionContextCandidate(segment, computeQuestionContextScore(segment), index));
        }
        if (candidates.isEmpty()) {
            return List.of();
        }
        return selectPriorityQuestionContextSegments(candidates, questionCount);
    }

    /**
     * 控制上下文片段数量和总长度，防止模型输入过长。
     */
    private List<MaterialSegment> trimQuestionContextSegments(List<MaterialSegment> segments, int questionCount) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }

        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        int maxContextChars = questionCount >= MAP_REDUCE_MIN_QUESTIONS
                ? QUESTION_MAP_REDUCE_MAX_CONTEXT_CHARS : QUESTION_MAX_CONTEXT_CHARS;
        List<MaterialSegment> trimmed = new ArrayList<>();
        int totalChars = 0;
        for (MaterialSegment segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            int segmentChars = segment.getContentText().length();
            if (!trimmed.isEmpty()
                    && (trimmed.size() >= segmentLimit || totalChars + segmentChars > maxContextChars)) {
                break;
            }
            trimmed.add(segment);
            totalChars += segmentChars;
        }
        return trimmed.isEmpty() ? segments.stream().limit(Math.min(segmentLimit, segments.size())).toList() : trimmed;
    }

    /**
     * 将向量检索结果转换成候选片段并重新排序。
     */
    private List<MaterialSegment> selectQuestionContextFromRetrievedSegments(
            List<RetrievedSegment> retrievedSegments,
            int questionCount
    ) {
        List<QuestionContextCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < retrievedSegments.size(); index++) {
            RetrievedSegment retrievedSegment = retrievedSegments.get(index);
            MaterialSegment segment = toContextSegment(retrievedSegment);
            double semanticScore = retrievedSegment.score() == null ? 0D : retrievedSegment.score();
            double rankScore = semanticScore * 0.82D + computeQuestionContextScore(segment);
            candidates.add(new QuestionContextCandidate(segment, rankScore, index));
        }
        return selectPriorityQuestionContextSegments(candidates, questionCount);
    }

    /**
     * 从候选片段中优先选择高分、非重复、非相邻的内容。
     */
    private List<MaterialSegment> selectPriorityQuestionContextSegments(
            List<QuestionContextCandidate> candidates,
            int questionCount
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        int segmentLimit = resolveQuestionContextSegmentLimit(questionCount);
        List<QuestionContextCandidate> sortedCandidates = candidates.stream()
                .sorted(Comparator.comparingDouble(QuestionContextCandidate::rankScore).reversed()
                        .thenComparingInt(QuestionContextCandidate::originalIndex))
                .toList();

        List<MaterialSegment> selected = new ArrayList<>();
        appendQuestionContextCandidates(selected, sortedCandidates, segmentLimit, true);
        appendQuestionContextCandidates(selected, sortedCandidates, segmentLimit, false);
        if (selected.isEmpty()) {
            selected.add(sortedCandidates.get(0).segment());
        }
        return trimQuestionContextSegments(sortQuestionContextSegments(selected), questionCount);
    }

    /**
     * 追加候选片段；strict=true 时会更严格地避免同章节重复。
     */
    private void appendQuestionContextCandidates(
            List<MaterialSegment> selected,
            List<QuestionContextCandidate> sortedCandidates,
            int segmentLimit,
            boolean strict
    ) {
        for (QuestionContextCandidate candidate : sortedCandidates) {
            if (selected.size() >= segmentLimit) {
                return;
            }
            MaterialSegment segment = candidate.segment();
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            if (isQuestionContextDuplicate(segment, selected, strict)) {
                continue;
            }
            selected.add(segment);
        }
    }

    /**
     * 根据题目数量推导上下文片段上限。
     */
    private int resolveQuestionContextSegmentLimit(int questionCount) {
        if (questionCount > 20) {
            return Math.min(QUESTION_LARGE_SEGMENT_LIMIT, Math.max(16, questionCount));
        }
        if (questionCount >= MAP_REDUCE_MIN_QUESTIONS) {
            return Math.min(QUESTION_MAP_REDUCE_SEGMENT_LIMIT, Math.max(12, questionCount * 2));
        }
        return Math.max(6, Math.min(QUESTION_FALLBACK_SEGMENT_LIMIT, Math.max(8, questionCount * 3)));
    }

    /**
     * 计算片段适合出题的分数。
     */
    private double computeQuestionContextScore(MaterialSegment segment) {
        if (segment == null) {
            return 0D;
        }

        String title = trimToNull(segment.getSectionTitle());
        String content = trimToNull(segment.getContentText());
        String normalizedTitle = normalizeSignalText(title);
        String normalizedContent = normalizeSignalText(content);
        if (!StringUtils.hasText(normalizedContent)) {
            return Double.NEGATIVE_INFINITY;
        }

        double score = 0.22D;
        score += scoreSignalHits(normalizedTitle, QUESTION_PRIORITY_TERMS, 0.18D, 0.92D);
        score += scoreSignalHits(normalizedContent, QUESTION_PRIORITY_TERMS, 0.08D, 0.76D);
        score += computeQuestionStructureScore(content);

        int contentLength = normalizedContent.length();
        if (contentLength >= 80 && contentLength <= 900) {
            score += 0.14D;
        } else if (contentLength >= 40 && contentLength <= 1400) {
            score += 0.08D;
        } else if (contentLength < 40) {
            score -= 0.18D;
        } else if (contentLength > 1800) {
            score -= 0.10D;
        }

        score -= scoreSignalHits(normalizedTitle, QUESTION_LOW_SIGNAL_TERMS, 0.26D, 1.0D);
        score -= scoreSignalHits(normalizedContent, QUESTION_LOW_SIGNAL_TERMS, 0.10D, 0.64D);
        if (looksLikeDenseReference(content)) {
            score -= 0.22D;
        }
        return score;
    }

    /**
     * 统计文本中命中关键词的得分。
     */
    private double scoreSignalHits(String normalizedText, List<String> signals, double hitWeight, double maxScore) {
        if (!StringUtils.hasText(normalizedText) || signals == null || signals.isEmpty()) {
            return 0D;
        }
        double score = 0D;
        for (String signal : signals) {
            String normalizedSignal = normalizeSignalText(signal);
            if (StringUtils.hasText(normalizedSignal) && normalizedText.contains(normalizedSignal)) {
                score += hitWeight;
                if (score >= maxScore) {
                    return maxScore;
                }
            }
        }
        return Math.min(score, maxScore);
    }

    /**
     * 根据列表、冒号和结构词判断片段是否具有清晰结构。
     */
    private double computeQuestionStructureScore(String content) {
        if (!StringUtils.hasText(content)) {
            return 0D;
        }
        double score = scoreSignalHits(normalizeSignalText(content), QUESTION_STRUCTURE_TERMS, 0.05D, 0.28D);
        int listMarkerHits = 0;
        for (String marker : List.of("1.", "2.", "3.", "4.", "一、", "二、", "三、", "①", "②", "③", "◦", "•", "- ")) {
            if (content.contains(marker)) {
                listMarkerHits++;
            }
        }
        if (listMarkerHits >= 2) {
            score += 0.10D;
        } else if (listMarkerHits == 1) {
            score += 0.04D;
        }
        if (content.contains("：") || content.contains(":")) {
            score += 0.04D;
        }
        return Math.min(score, 0.42D);
    }

    /**
     * 判断片段是否像参考链接堆积内容。
     */
    private boolean looksLikeDenseReference(String content) {
        if (!StringUtils.hasText(content)) {
            return false;
        }
        String normalized = content.toLowerCase(Locale.ROOT);
        int urlHits = 0;
        for (String token : List.of("http://", "https://", "www.", "github.com", "docs.", "built with mdpress")) {
            if (normalized.contains(token)) {
                urlHits++;
            }
        }
        return urlHits >= 2;
    }

    /**
     * 判断候选片段是否和已选片段重复。
     */
    private boolean isQuestionContextDuplicate(MaterialSegment candidate, List<MaterialSegment> selected, boolean strict) {
        String candidateKey = buildSegmentKey(candidate);
        String candidateSectionKey = normalizeSectionKey(candidate.getSectionTitle());
        for (MaterialSegment existing : selected) {
            if (buildSegmentKey(existing).equals(candidateKey)) {
                return true;
            }
            if (isAdjacentQuestionSegment(candidate, existing)) {
                return true;
            }
            if (strict
                    && StringUtils.hasText(candidateSectionKey)
                    && candidateSectionKey.equals(normalizeSectionKey(existing.getSectionTitle()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断两个片段是否相邻，避免上下文被连续片段占满。
     */
    private boolean isAdjacentQuestionSegment(MaterialSegment left, MaterialSegment right) {
        if (left == null || right == null) {
            return false;
        }
        if (left.getSegmentNo() == null || right.getSegmentNo() == null) {
            return false;
        }
        if (left.getPageNo() != null && right.getPageNo() != null && !left.getPageNo().equals(right.getPageNo())) {
            return false;
        }
        return Math.abs(left.getSegmentNo() - right.getSegmentNo()) <= 1;
    }

    /**
     * 构造片段去重用的 key。
     */
    private String buildSegmentKey(MaterialSegment segment) {
        if (segment == null) {
            return "";
        }
        if (segment.getId() != null) {
            return "id:" + segment.getId();
        }
        return (segment.getPageNo() == null ? "-" : segment.getPageNo())
                + "#"
                + (segment.getSegmentNo() == null ? "-" : segment.getSegmentNo())
                + "#"
                + normalizeSignalText(trimForComparison(segment.getContentText(), 48));
    }

    /**
     * 按页码和片段序号排序，保证展示顺序符合资料原文。
     */
    private List<MaterialSegment> sortQuestionContextSegments(List<MaterialSegment> segments) {
        return segments.stream()
                .sorted(Comparator
                        .comparingInt((MaterialSegment segment) -> segment.getPageNo() == null ? Integer.MAX_VALUE : segment.getPageNo())
                        .thenComparingInt(segment -> segment.getSegmentNo() == null ? Integer.MAX_VALUE : segment.getSegmentNo()))
                .toList();
    }

    /**
     * 标题归一化，供同章节去重使用。
     */
    private String normalizeSectionKey(String title) {
        return normalizeSignalText(title);
    }

    /**
     * 截取一小段文本用于比较。
     */
    private String trimForComparison(String text, int maxLength) {
        String normalized = trimToNull(text);
        if (!StringUtils.hasText(normalized)) {
            return "";
        }
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 将文本转成适合关键词匹配的形式。
     */
    private String normalizeSignalText(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？；：、“”‘’（）()【】《》<>·—…-]+", "");
    }

    /**
     * 将向量检索结果转换成前端片段展示对象。
     */
    public static List<RetrievedSegmentVO> toRetrievedSegmentVOList(List<RetrievedSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        return segments.stream()
                .map(segment -> RetrievedSegmentVO.builder()
                        .segmentId(segment.segmentId())
                        .segmentNo(segment.segmentNo())
                        .pageNo(segment.pageNo())
                        .sectionTitle(segment.sectionTitle())
                        .contentText(segment.contentText())
                        .keywords(segment.keywords())
                        .score(segment.score())
                        .build())
                .toList();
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
     * 按题型计划筛选 AI 返回结果，确保最终题型数量符合要求。
     */
    private List<GeneratedQuestion> normalizeQuestionsByPlan(List<GeneratedQuestion> questions, QuestionPlan questionPlan) {
        Map<String, List<GeneratedQuestion>> grouped = new LinkedHashMap<>();
        grouped.put("SINGLE", new ArrayList<>());
        grouped.put("MULTIPLE", new ArrayList<>());
        grouped.put("JUDGE", new ArrayList<>());
        grouped.put("SHORT_ANSWER", new ArrayList<>());

        for (GeneratedQuestion question : questions) {
            String type = normalizeQuestionType(question.questionType());
            List<GeneratedQuestion> bucket = grouped.get(type);
            if (bucket != null) {
                bucket.add(new GeneratedQuestion(
                        type,
                        question.stemText(),
                        question.optionA(),
                        question.optionB(),
                        question.optionC(),
                        question.optionD(),
                        question.correctAnswer(),
                        question.answerAnalysis(),
                        question.knowledgePoint(),
                        question.score()
                ));
            }
        }

        List<GeneratedQuestion> normalized = new ArrayList<>();
        appendQuestionsByType(normalized, grouped.get("SINGLE"), questionPlan.singleCount(), "单选题");
        appendQuestionsByType(normalized, grouped.get("MULTIPLE"), questionPlan.multipleCount(), "多选题");
        appendQuestionsByType(normalized, grouped.get("JUDGE"), questionPlan.judgeCount(), "判断题");
        appendQuestionsByType(normalized, grouped.get("SHORT_ANSWER"), questionPlan.shortAnswerCount(), "简答题");
        return normalized;
    }

    /**
     * 按题型追加指定数量的题目。
     */
    private void appendQuestionsByType(
            List<GeneratedQuestion> target,
            List<GeneratedQuestion> source,
            int expectedCount,
            String label
    ) {
        if (expectedCount <= 0) {
            return;
        }
        if (source == null || source.size() < expectedCount) {
            throw new BusinessException("AI 未按要求返回足够的" + label + "数量，请重试");
        }
        target.addAll(source.subList(0, expectedCount));
    }

    /**
     * 统一题型名称，兼容模型返回 SHORT 这类简写。
     */
    private String normalizeQuestionType(String questionType) {
        String normalized = StringUtils.hasText(questionType) ? questionType.trim().toUpperCase() : "";
        return switch (normalized) {
            case "MULTI" -> "MULTIPLE";
            case "SHORT" -> "SHORT_ANSWER";
            default -> normalized;
        };
    }

    /**
     * 解析 AI 返回的 JSON，并转换成内部题目对象。
     */
    private List<GeneratedQuestion> parseGeneratedQuestions(String content, QuestionPlan questionPlan) {
        try {
            String normalized = normalizeJsonContent(content);
            GeneratedQuestionSetPayload payload = objectMapper.readValue(normalized, GeneratedQuestionSetPayload.class);
            if (payload == null || payload.questions == null || payload.questions.isEmpty()) {
                throw new BusinessException("AI 未返回有效题目");
            }

            List<GeneratedQuestion> questions = new ArrayList<>();
            Map<String, Integer> remainingByType = new LinkedHashMap<>();
            remainingByType.put("SINGLE", questionPlan.singleCount());
            remainingByType.put("MULTIPLE", questionPlan.multipleCount());
            remainingByType.put("JUDGE", questionPlan.judgeCount());
            remainingByType.put("SHORT_ANSWER", questionPlan.shortAnswerCount());
            for (GeneratedQuestionPayload item : payload.questions) {
                if (item == null) {
                    continue;
                }
                String questionType = normalizeQuestionType(item.questionType);
                // 先按题型额度筛选，再校验答案；额外题目不能占掉其他题型，也不能让已满足的计划失败。
                int remaining = remainingByType.getOrDefault(questionType, 0);
                if (remaining <= 0 || !StringUtils.hasText(item.stemText)) {
                    continue;
                }
                if ("MULTIPLE".equals(questionType)
                        && (!StringUtils.hasText(item.optionA) || !StringUtils.hasText(item.optionB)
                        || !StringUtils.hasText(item.optionC) || !StringUtils.hasText(item.optionD))) {
                    throw new BusinessException("AI 返回的多选题缺少选项，请重试");
                }
                String correctAnswer = normalizeCorrectAnswer(questionType, item.correctAnswer);
                if ("SINGLE".equals(questionType)) {
                    String selectedOption = switch (correctAnswer) {
                        case "A" -> item.optionA;
                        case "B" -> item.optionB;
                        case "C" -> item.optionC;
                        case "D" -> item.optionD;
                        default -> null;
                    };
                    if (!StringUtils.hasText(selectedOption)) {
                        throw new BusinessException("AI 返回的单选题答案对应选项不存在，请重试");
                    }
                }
                questions.add(new GeneratedQuestion(
                        questionType,
                        sanitizeQuestionStem(item.stemText, questionType),
                        trimToNull(item.optionA),
                        trimToNull(item.optionB),
                        trimToNull(item.optionC),
                        trimToNull(item.optionD),
                        correctAnswer,
                        trimToNull(item.answerAnalysis),
                        trimToNull(item.knowledgePoint),
                        item.score == null || item.score <= 0 ? 5 : item.score
                ));
                remainingByType.put(questionType, remaining - 1);
                if (remainingByType.values().stream().allMatch(count -> count == 0)) {
                    break;
                }
            }

            if (questions.isEmpty()) {
                throw new BusinessException("AI 返回的题目无法解析");
            }
            return normalizeQuestionsByPlan(questions, questionPlan);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "解析 AI 出题结果失败: " + exception.getMessage());
        }
    }

    /**
     * 去掉模型可能额外包裹的 Markdown 代码块。
     */
    private String normalizeJsonContent(String content) {
        String normalized = content == null ? "" : content.trim();
        if (normalized.startsWith("```json")) {
            normalized = normalized.substring(7).trim();
        } else if (normalized.startsWith("```")) {
            normalized = normalized.substring(3).trim();
        }
        if (normalized.endsWith("```")) {
            normalized = normalized.substring(0, normalized.length() - 3).trim();
        }
        return normalized;
    }

    /**
     * 去空格，空字符串统一转成 null。
     */
    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 解析题集标题，前端未传时使用资料标题生成默认标题。
     */
    private String resolveQuestionSetTitle(StudyMaterial material, QuestionGenerateRequest request) {
        String requestedTitle = request == null ? null : trimToNull(request.getTitle());
        if (!StringUtils.hasText(requestedTitle)) {
            requestedTitle = (material == null ? "学习资料" : material.getTitle()) + " - AI练习题";
        }
        return requestedTitle.length() <= 200 ? requestedTitle : requestedTitle.substring(0, 200);
    }

    /**
     * 精确解析整段正确答案；未知或互相矛盾的内容不能默认为正确答案。
     */
    private String normalizeCorrectAnswer(String questionType, String value) {
        if ("MULTIPLE".equals(questionType)) {
            String answer = MultipleChoiceAnswers.normalize(value);
            if (answer == null || !answer.contains(",")) {
                throw new BusinessException("AI 返回的多选题答案无效，必须包含至少两个不同的 A-D 选项，请重试");
            }
            return answer;
        }
        String normalized = trimToNull(value);
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException("AI 返回的题目缺少正确答案，请重试");
        }

        if ("SINGLE".equals(questionType)) {
            String answer = unwrapAnswerMarker(normalized).toUpperCase(Locale.ROOT);
            if (answer.matches("[A-D]")) {
                return answer;
            }
            throw new BusinessException("AI 返回的单选题答案无效，必须明确指定一个 A-D 选项，请重试");
        }

        if ("JUDGE".equals(questionType)) {
            return switch (unwrapAnswerMarker(normalized).toLowerCase(Locale.ROOT)) {
                case "正确", "对", "是", "真", "true", "t", "yes", "correct", "1", "√", "✓", "✔" -> "正确";
                case "错误", "错", "不正确", "不对", "否", "假", "false", "f", "no", "incorrect", "wrong", "0", "×", "✗", "✘" -> "错误";
                default -> throw new BusinessException("AI 返回的判断题答案无效，必须明确表示正确或错误，请重试");
            };
        }

        return normalized.length() > 1000 ? normalized.substring(0, 1000) : normalized;
    }

    /** 只移除明确的答案前缀和成对括号，不从解释句、多个标记或否定句中猜答案。 */
    private String unwrapAnswerMarker(String value) {
        String marker = Normalizer.normalize(value, Normalizer.Form.NFKC).trim();
        marker = marker.replaceFirst(
                "(?i)^(?:(?:correct\\s+answer|answer)\\s*[:=]\\s*|(?:正确答案|参考答案|答案)\\s*(?:[:=]|为|是)\\s*)", "").trim();
        if (marker.endsWith("。") || marker.endsWith(".")) {
            marker = marker.substring(0, marker.length() - 1).trim();
        }
        if ((marker.startsWith("(") && marker.endsWith(")"))
                || (marker.startsWith("[") && marker.endsWith("]"))
                || (marker.startsWith("【") && marker.endsWith("】"))) {
            marker = marker.substring(1, marker.length() - 1).trim();
        }
        return marker;
    }

    /**
     * 清理题干中的“根据资料”等套话，让题目更像正常练习题。
     */
    private String sanitizeQuestionStem(String stemText, String questionType) {
        String sanitized = trimToNull(stemText);
        if (!StringUtils.hasText(sanitized)) {
            return sanitized;
        }

        String original = sanitized;
        sanitized = sanitized.replaceFirst("^第\\s*\\d+\\s*题[：:]\\s*", "").trim();
        sanitized = sanitized.replaceFirst("^(请)?(?:根据|依据|结合)(?:学习)?(?:资料|材料|本文|文档)(?:内容)?[，,：: ]*", "").trim();
        sanitized = sanitized.replaceFirst("^(?:资料|材料)(?:中)?(?:提到|指出|写明|说明|提及|显示)[，,：: ]*", "").trim();
        for (String prefix : STEM_FILLER_PREFIXES) {
            if (sanitized.startsWith(prefix)) {
                sanitized = sanitized.substring(prefix.length()).trim();
                break;
            }
        }
        sanitized = sanitized.replaceFirst("^下列哪一项是资料中(?:给出|提到|列出)的", "下列哪一项是");
        sanitized = sanitized.replaceFirst("^请根据[^，,：:]{0,12}简要", "请简要");
        if (!StringUtils.hasText(sanitized)) {
            sanitized = original;
        }
        if ("JUDGE".equals(questionType) && sanitized.endsWith("？")) {
            sanitized = sanitized.substring(0, sanitized.length() - 1).trim() + "。";
        }
        return sanitized;
    }

    /** 选定范围时，返回的知识点标签必须合法，且不能遗漏任何选定知识点。 */
    private void validateKnowledgeCoverage(List<GeneratedQuestion> questions, List<String> knowledgePoints) {
        if (knowledgePoints.isEmpty()) {
            return;
        }
        List<String> covered = new ArrayList<>();
        for (GeneratedQuestion question : questions) {
            if (!knowledgePoints.contains(question.knowledgePoint())) {
                throw new BusinessException("AI 返回了所选范围以外的知识点，请重新生成");
            }
            covered.add(question.knowledgePoint());
        }
        if (!covered.containsAll(knowledgePoints)) {
            throw new BusinessException("AI 未覆盖全部所选知识点，请重新生成");
        }
    }

    /** 演示题也取自当前知识点对应的摘录，便于检查范围、题型和作答流程。 */
    private List<GeneratedQuestion> buildScopedMockQuestions(
            List<MaterialSegment> segments,
            QuestionPlan plan,
            int difficultyLevel,
            List<String> points
    ) {
        List<String> types = new ArrayList<>();
        for (int count = 0; count < plan.singleCount(); count++) types.add("SINGLE");
        for (int count = 0; count < plan.multipleCount(); count++) types.add("MULTIPLE");
        for (int count = 0; count < plan.judgeCount(); count++) types.add("JUDGE");
        for (int count = 0; count < plan.shortAnswerCount(); count++) types.add("SHORT_ANSWER");
        List<GeneratedQuestion> questions = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            int pointIndex = index % points.size();
            String point = points.get(pointIndex);
            MaterialSegment matchedSegment = segments.stream()
                    .filter(seg -> seg != null && point.equals(seg.getKeywords()))
                    .findFirst()
                    .orElse(segments.get(Math.min(pointIndex, segments.size() - 1)));
            String evidence = scopedMockEvidence(matchedSegment.getContentText(), point);
            String analysis = "知识点「" + point + "」的资料依据：“" + evidence + "”。";
            GeneratedQuestion question = switch (types.get(index)) {
                case "SINGLE" -> new GeneratedQuestion(
                        "SINGLE", "关于「" + point + "」，哪项说明有资料依据？",
                        evidence, "资料未包含该知识点的任何说明", "资料明确否定了所列摘录中的全部内容",
                        "该知识点与所选资料完全无关", "A", analysis, point, 5);
                case "MULTIPLE" -> new GeneratedQuestion(
                        "MULTIPLE", "关于「" + point + "」的摘录，哪些说法成立？",
                        "摘录包含以下内容：“" + evidence + "”", "该知识点有可供复习的资料依据",
                        "资料未包含该知识点的任何说明", "摘录与该知识点完全无关", "A,B",
                        analysis + "A复述摘录，B说明依据存在；C、D与摘录不符。全部选对得分。", point, 5);
                case "JUDGE" -> new GeneratedQuestion(
                        "JUDGE", "「" + point + "」的资料说明包含以下内容：“" + evidence + "”。",
                        "正确", "错误", null, null, "正确", analysis, point, 5);
                default -> new GeneratedQuestion(
                        "SHORT_ANSWER", "请概括「" + point + "」的主要内容。",
                        null, null, null, null, evidence, analysis + "回答应覆盖摘录中的关键表述。", point,
                        difficultyLevel >= 4 ? 15 : 10);
            };
            questions.add(question);
        }
        return questions;
    }

    private String scopedMockEvidence(String content, String point) {
        String[] sentences = content.split("(?<=[。！？])|\\R+");
        String evidence = content;
        for (String sentence : sentences) {
            if (sentence.toLowerCase(Locale.ROOT).contains(point.toLowerCase(Locale.ROOT))) {
                evidence = sentence.strip();
                break;
            }
        }
        if (evidence.length() > 360) {
            int pointPosition = evidence.toLowerCase(Locale.ROOT).indexOf(point.toLowerCase(Locale.ROOT));
            int start = Math.max(0, pointPosition - 80);
            int end = Math.min(evidence.length(), start + 360);
            evidence = (start > 0 ? "…" : "") + evidence.substring(start, end) + (end < evidence.length() ? "…" : "");
        }
        return evidence.strip();
    }

    /**
     * Mock 模式下生成固定结构的示例题目。
     */
    private List<GeneratedQuestion> buildMockQuestions(
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan questionPlan,
            int difficultyLevel
    ) {
        List<String> lines = new ArrayList<>();
        for (MaterialSegment segment : segments) {
            lines.add(segment.getContentText());
        }
        String materialText = String.join(" ", lines);
        String shortText = materialText.length() > 120 ? materialText.substring(0, 120) + "..." : materialText;

        List<GeneratedQuestion> questions = new ArrayList<>();
        for (int i = 1; i <= questionPlan.singleCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "SINGLE",
                    "下列哪一项最符合该资料的核心主题？",
                    "核心知识点与基本概念",
                    "前端界面像素规范",
                    "云服务器巡检策略",
                    "图像识别训练流程",
                    "A",
                    "题目围绕资料的核心知识点设计。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.multipleCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "MULTIPLE",
                    "哪些学习方式有助于理解该资料的核心内容？",
                    "梳理核心概念与定义",
                    "结合具体场景分析应用",
                    "只记目录而不理解内容",
                    "忽略概念之间的联系",
                    "A,B",
                    "A、B 有助于理解核心知识；C、D 无法建立完整的知识理解。本题全部选对得分。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.judgeCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "JUDGE",
                    "关键原理通常需要结合应用场景理解。",
                    "正确",
                    "错误",
                    null,
                    null,
                    "正确",
                    "这是学习资料类题目的常见考查方式。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.shortAnswerCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "SHORT_ANSWER",
                    "请概括一个核心知识点并说明其作用。可参考资料摘要：“" + shortText + "”。",
                    null,
                    null,
                    null,
                    null,
                    "可从定义、特点、作用和适用场景几个角度组织答案",
                    "回答时尽量覆盖定义、特点和应用场景。",
                    material.getTitle(),
                    difficultyLevel >= 4 ? 15 : 10
            ));
        }
        return questions;
    }

    /**
     * 将检索片段转换成资料片段对象。
     */
    private MaterialSegment toContextSegment(RetrievedSegment segment) {
        MaterialSegment materialSegment = new MaterialSegment();
        materialSegment.setId(segment.segmentId());
        materialSegment.setSegmentNo(segment.segmentNo());
        materialSegment.setPageNo(segment.pageNo());
        materialSegment.setSectionTitle(segment.sectionTitle());
        materialSegment.setContentText(segment.contentText());
        materialSegment.setKeywords(segment.keywords());
        return materialSegment;
    }

    /**
     * 内部题目数据结构。
     */
    private record GeneratedQuestion(
            String questionType,
            String stemText,
            String optionA,
            String optionB,
            String optionC,
            String optionD,
            String correctAnswer,
            String answerAnalysis,
            String knowledgePoint,
            int score
    ) {
    }

    /**
     * 本次出题数量计划。
     */
    private record QuestionPlan(
            int singleCount,
            int multipleCount,
            int judgeCount,
            int shortAnswerCount,
            int totalCount
    ) {
    }

    /**
     * 出题上下文候选片段。
     */
    private record QuestionContextCandidate(
            MaterialSegment segment,
            double rankScore,
            int originalIndex
    ) {
    }

    /**
     * AI 返回 JSON 的外层结构。
     */
    private static class GeneratedQuestionSetPayload {
        public String title;
        public List<GeneratedQuestionPayload> questions;
    }

    /**
     * AI 返回 JSON 中的单道题结构。
     */
    private static class GeneratedQuestionPayload {
        public String questionType;
        public Integer pageNo;
        public String stemText;
        public String optionA;
        public String optionB;
        public String optionC;
        public String optionD;
        public String correctAnswer;
        public String answerAnalysis;
        public String knowledgePoint;
        public Integer score;
    }
}
