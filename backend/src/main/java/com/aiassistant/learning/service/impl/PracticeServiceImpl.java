package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.MultipleChoiceAnswers;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.dto.practice.PracticeAnswerRequest;
import com.aiassistant.learning.dto.practice.PracticeStartRequest;
import com.aiassistant.learning.dto.practice.PracticeSubmitRequest;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper.PendingReview;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.PracticeService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.practice.PracticeAnswerVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.practice.PracticeDraftVO;
import com.aiassistant.learning.vo.practice.PracticeReviewStatusVO;
import com.aiassistant.learning.vo.practice.PracticeSessionPageVO;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * 练习业务实现类。
 *
 * <p>这里处理一次练习的完整生命周期：开始练习、提交答案、客观题规则判分、
 * 简答题异步 AI 判分、查询练习详情和删除练习记录。</p>
 */
@Service
public class PracticeServiceImpl implements PracticeService {

    /**
     * 规则判分模式，主要用于选择题、判断题等客观题。
     */
    private static final String REVIEW_MODE_RULE = "RULE";

    /**
     * AI 判分模式，主要用于简答题。
     */
    private static final String REVIEW_MODE_AI = "AI";

    /**
     * AI 判分排队中，表示提交后尚未得到最终评分。
     */
    private static final String REVIEW_MODE_AI_PENDING = "AI_PENDING";

    /**
     * 简答题题型编码。
     */
    private static final String QUESTION_TYPE_SHORT = "SHORT";

    /**
     * 简答题题型的另一种编码，兼容不同生成逻辑。
     */
    private static final String QUESTION_TYPE_SHORT_ANSWER = "SHORT_ANSWER";

    /**
     * 练习进行中状态。
     */
    private static final String SESSION_STATUS_IN_PROGRESS = "IN_PROGRESS";

    /**
     * 练习已提交状态。
     */
    private static final String SESSION_STATUS_SUBMITTED = "SUBMITTED";

    /**
     * 简答题判分时最终提供给 AI 的资料片段数量。
     */
    private static final int SHORT_ANSWER_SOURCE_LIMIT = 2;

    /**
     * 简答题判分时先从向量库召回的候选片段数量。
     */
    private static final int SHORT_ANSWER_SOURCE_CANDIDATE_LIMIT = 8;

    /**
     * 低价值资料片段标记。
     *
     * <p>如果检索结果像目录、附录、参考链接，判分参考价值通常较低，会在排序时降权。</p>
     */
    private static final Set<String> SHORT_ANSWER_LOW_SIGNAL_MARKERS = Set.of(
            "参考文档", "参考链接", "参考资料", "附录", "目录", "模板", "资源", "官网", "官方文档", "mdpress"
    );

    /**
     * 提取简答题关键词时忽略的常见泛词。
     */
    private static final Set<String> SHORT_ANSWER_KEYWORD_STOP_WORDS = Set.of(
            "根据", "资料", "材料", "内容", "简要", "说明", "概括", "写出", "列出", "任意", "其中",
            "一个", "两个", "三个", "四个", "答案", "学生", "题目", "示例", "即可", "作答", "回答"
    );

    private final PracticeSessionMapper practiceSessionMapper;
    private final PracticeAnswerMapper practiceAnswerMapper;
    private final QuestionSetMapper questionSetMapper;
    private final QuestionItemMapper questionItemMapper;
    private final AiConfigService aiConfigService;
    private final AiChatService aiChatService;
    private final RetrievalService retrievalService;
    private final ObjectMapper objectMapper;
    private final AiTaskService aiTaskService;
    private final PracticeAssistantCleanup assistantCleanup;
    /** 编程式事务模板：AI 判分完成后，只用一个短事务写回分数。 */
    private final TransactionTemplate transactionTemplate;

    /**
     * 构造方法注入依赖。
     *
     * @param practiceSessionMapper 练习会话 Mapper
     * @param practiceAnswerMapper 练习答案 Mapper
     * @param questionSetMapper 题集 Mapper
     * @param questionItemMapper 题目 Mapper
     * @param aiConfigService AI 配置服务
     * @param aiChatService AI 聊天服务
     * @param retrievalService 资料片段检索服务
     * @param objectMapper JSON 解析器
     * @param aiTaskService 简答题评分任务服务，延迟注入避免与任务处理器循环依赖
     * @param transactionTemplate 编程式事务模板
     * @param assistantCleanup 删除练习时解除关联的助手会话引用
     */
    public PracticeServiceImpl(
            PracticeSessionMapper practiceSessionMapper,
            PracticeAnswerMapper practiceAnswerMapper,
            QuestionSetMapper questionSetMapper,
            QuestionItemMapper questionItemMapper,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            RetrievalService retrievalService,
            ObjectMapper objectMapper,
            @Lazy AiTaskService aiTaskService,
            TransactionTemplate transactionTemplate,
            PracticeAssistantCleanup assistantCleanup
    ) {
        this.assistantCleanup = assistantCleanup;
        this.transactionTemplate = transactionTemplate;
        this.practiceSessionMapper = practiceSessionMapper;
        this.practiceAnswerMapper = practiceAnswerMapper;
        this.questionSetMapper = questionSetMapper;
        this.questionItemMapper = questionItemMapper;
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.retrievalService = retrievalService;
        this.objectMapper = objectMapper;
        this.aiTaskService = aiTaskService;
    }

    /**
     * 开始一次练习。
     *
     * <p>先校验题集是否属于当前用户，然后加载题目并创建练习会话。
     * 此时还没有答案，返回给前端的是待作答状态。</p>
     *
     * @param userId 当前登录用户 ID
     * @param request 开始练习请求
     * @return 新建练习详情
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PracticeDetailVO startPractice(Long userId, PracticeStartRequest request) {
        QuestionSet questionSet = getOwnedQuestionSet(userId, request.getQuestionSetId());
        if (!"PUBLISHED".equals(questionSet.getStatus())) {
            throw new BusinessException("GENERATING".equals(questionSet.getStatus())
                    ? "题集正在生成，请完成后再开始练习" : "当前题集不可练习，请先完成题集生成");
        }
        List<Long> requestedIds = validateQuestionIds(request.getQuestionIds());
        List<QuestionItem> questions = selectQuestions(listQuestionItems(questionSet.getId()), requestedIds);
        if (questions.isEmpty()) {
            throw new BusinessException("当前题集没有题目，无法开始练习");
        }

        PracticeSession session = new PracticeSession();
        session.setUserId(userId);
        session.setQuestionSetId(questionSet.getId());
        session.setGenerationMode(GenerationModes.normalize(questionSet.getGenerationMode()));
        session.setQuestionIdsJson(requestedIds == null ? null : writeQuestionIds(questions));
        session.setQuestionSnapshotJson(PracticeQuestions.snapshot(questions));
        session.setMaterialId(questionSet.getMaterialId());
        String suffix = requestedIds == null ? " - 练习" : " - 专项复习";
        String title = questionSet.getTitle() == null ? "练习题集" : questionSet.getTitle();
        session.setSessionName(title.substring(0, Math.min(title.length(), 200 - suffix.length())) + suffix);
        session.setStartTime(LocalDateTime.now());
        session.setTotalQuestions(questions.size());
        session.setCorrectCount(0);
        session.setTotalScore(questions.stream().mapToInt(question -> safeScore(question.getScore())).sum());
        session.setObtainedScore(0);
        session.setAccuracyRate(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        session.setSessionStatus(SESSION_STATUS_IN_PROGRESS);
        practiceSessionMapper.insert(session);

        return buildPracticeDetail(session, questions, List.of());
    }

    /**
     * 提交练习答案。
     *
     * <p>客观题会立即按标准答案判分；简答题如果有作答，会先标记为 AI_PENDING，
     * 后续通过异步任务完成 AI 判分。</p>
     *
     * @param userId 当前登录用户 ID
     * @param request 提交答案请求
     * @return 提交后的练习详情
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PracticeDetailVO submitPractice(Long userId, PracticeSubmitRequest request) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .select(PracticeSession.class, field -> true)
                .eq(PracticeSession::getId, request.getSessionId())
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1 for update"));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }
        if (!SESSION_STATUS_IN_PROGRESS.equals(session.getSessionStatus())) {
            throw new BusinessException("本次练习已提交，不能重复提交；请重新开始一次练习");
        }

        List<QuestionItem> questions = listSessionQuestions(session);
        if (questions.isEmpty()) {
            throw new BusinessException("本次练习的题目已不可用，请重新开始练习");
        }
        Map<Long, PracticeAnswerRequest> answerMap = request.getAnswers().stream()
                .collect(Collectors.toMap(PracticeAnswerRequest::getQuestionId, Function.identity(), (left, right) -> right));
        Set<Long> allowedIds = questions.stream().map(QuestionItem::getId).collect(Collectors.toSet());
        if (!allowedIds.containsAll(answerMap.keySet())) {
            throw new BusinessException("提交的答案包含本次练习范围之外的题目");
        }
        // 校验原始列表，避免同一题后面的短答案掩盖前面超限的答案；整卷通过后才允许写入。
        for (PracticeAnswerRequest answerRequest : request.getAnswers()) {
            String userAnswer = answerRequest.getUserAnswer();
            if (userAnswer != null && userAnswer.length() > PracticeAnswerRequest.MAX_USER_ANSWER_LENGTH) {
                throw new BusinessException("题目 ID " + answerRequest.getQuestionId() + " 的答案不能超过"
                        + PracticeAnswerRequest.MAX_USER_ANSWER_LENGTH + "个字符，当前为" + userAnswer.length() + "个字符");
            }
        }

        practiceAnswerMapper.delete(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, session.getId()));

        int correctCount = 0;
        int obtainedScore = 0;
        boolean needsReview = false;
        for (QuestionItem question : questions) {
            PracticeAnswerRequest answerRequest = answerMap.get(question.getId());
            String userAnswer = answerRequest == null ? null : answerRequest.getUserAnswer();
            AnswerReview review = isShortAnswer(question.getQuestionType())
                    ? buildPendingShortAnswerReview(question, userAnswer)
                    : evaluateObjectiveAnswer(question, userAnswer);

            if (!REVIEW_MODE_AI_PENDING.equals(review.mode()) && review.correct()) {
                correctCount++;
            }
            if (!REVIEW_MODE_AI_PENDING.equals(review.mode())) {
                obtainedScore += review.score();
            }

            PracticeAnswer answer = new PracticeAnswer();
            answer.setSessionId(session.getId());
            answer.setQuestionId(question.getId());
            answer.setScoreSnapshot(safeScore(question.getScore()));
            answer.setQuestionTypeSnapshot(question.getQuestionType());
            answer.setKnowledgePointSnapshot(question.getKnowledgePoint());
            answer.setUserAnswer(userAnswer);
            answer.setIsCorrect(REVIEW_MODE_AI_PENDING.equals(review.mode()) ? 0 : (review.correct() ? 1 : 0));
            answer.setObtainedScore(REVIEW_MODE_AI_PENDING.equals(review.mode()) ? 0 : review.score());
            answer.setReviewMode(review.mode());
            answer.setReviewComment(review.comment());
            answer.setAnswerTime(LocalDateTime.now());
            answer.setMarkedWrong(REVIEW_MODE_AI_PENDING.equals(review.mode()) ? 0 : (review.correct() ? 0 : 1));
            practiceAnswerMapper.insert(answer);
            needsReview |= REVIEW_MODE_AI_PENDING.equals(review.mode());
        }

        session.setSubmitTime(LocalDateTime.now());
        session.setDurationSeconds((int) ChronoUnit.SECONDS.between(session.getStartTime(), session.getSubmitTime()));
        session.setCorrectCount(correctCount);
        session.setTotalQuestions(questions.size());
        session.setTotalScore(questions.stream().mapToInt(question -> safeScore(question.getScore())).sum());
        session.setObtainedScore(obtainedScore);
        session.setAccuracyRate(calculateAccuracy(correctCount, questions.size()));
        session.setSessionStatus(SESSION_STATUS_SUBMITTED);
        // 升级前已开卷的练习，至少从交卷时固定判分依据。
        if (session.getQuestionSnapshotJson() == null) {
            session.setQuestionSnapshotJson(PracticeQuestions.snapshot(questions));
        }
        practiceSessionMapper.updateById(session);
        if (needsReview) {
            // 与答案同事务建单，执行仍由任务服务在提交成功后派发。
            session.setReviewTaskId(aiTaskService.submitPracticeReviewTask(userId, session.getId()).getId());
        }

        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, session.getId())
                .orderByAsc(PracticeAnswer::getId));
        return buildPracticeDetail(session, questions, answers);
    }

    /**
     * 分页查询练习记录。
     *
     * @param userId 当前登录用户 ID
     * @param current 当前页码
     * @param size 每页条数
     * @return 练习记录分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageVO<PracticeSessionPageVO> pagePracticeSessions(Long userId, Long current, Long size) {
        Page<PracticeSession> page = practiceSessionMapper.selectPage(
                new Page<>(current, size),
                new LambdaQueryWrapper<PracticeSession>()
                        .eq(PracticeSession::getUserId, userId)
                        .eq(PracticeSession::getSessionStatus, SESSION_STATUS_SUBMITTED)
                        .orderByDesc(PracticeSession::getSubmitTime)
                        .orderByDesc(PracticeSession::getCreatedAt)
        );

        List<Long> ids = page.getRecords().stream().map(PracticeSession::getId).toList();
        Map<Long, PendingReview> pending = ids.isEmpty() ? Map.of()
                : practiceSessionMapper.selectPendingReviews(userId, ids).stream()
                        .collect(Collectors.toMap(PendingReview::sessionId, Function.identity()));
        List<PracticeSessionPageVO> records = page.getRecords().stream()
                .map(item -> historyItem(item, pending.get(item.getId())))
                .toList();

        return PageVO.<PracticeSessionPageVO>builder()
                .current(page.getCurrent())
                .size(page.getSize())
                .total(page.getTotal())
                .pages(page.getPages())
                .records(records)
                .build();
    }

    private PracticeSessionPageVO historyItem(PracticeSession item, PendingReview review) {
        return PracticeSessionPageVO.builder()
                .id(item.getId())
                .questionSetId(item.getQuestionSetId())
                .questionIds(readQuestionIds(item))
                .sessionName(item.getSessionName())
                .generationMode(GenerationModes.normalize(item.getGenerationMode()))
                .totalQuestions(item.getTotalQuestions())
                .correctCount(item.getCorrectCount())
                .obtainedScore(item.getObtainedScore())
                .accuracyRate(item.getAccuracyRate())
                .sessionStatus(item.getSessionStatus())
                .pendingReviewCount(review == null ? 0 : review.pendingCount())
                .reviewTaskStatus(review == null ? null : review.taskStatus())
                .reviewRetryable(review != null && review.retryable())
                .submitTime(item.getSubmitTime())
                .build();
    }

    @Override
    public List<PracticeDraftVO> listPracticeDrafts(Long userId, List<Long> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) return List.of();
        return practiceSessionMapper.selectList(new LambdaQueryWrapper<PracticeSession>()
                        .select(PracticeSession::getId, PracticeSession::getSessionName,
                                PracticeSession::getTotalQuestions, PracticeSession::getMaterialId)
                        .eq(PracticeSession::getUserId, userId)
                        .eq(PracticeSession::getSessionStatus, SESSION_STATUS_IN_PROGRESS)
                        .in(PracticeSession::getId, sessionIds))
                .stream()
                .map(session -> new PracticeDraftVO(session.getId(), session.getSessionName(),
                        session.getTotalQuestions(), session.getMaterialId()))
                .toList();
    }

    /**
     * 查询练习详情。
     *
     * @param userId 当前登录用户 ID
     * @param sessionId 练习会话 ID
     * @return 练习详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PracticeDetailVO getPracticeDetail(Long userId, Long sessionId) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .select(PracticeSession.class, field -> true)
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1"));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }

        List<QuestionItem> questions = listSessionQuestions(session);
        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .select(PracticeAnswer.class, field -> true)
                .eq(PracticeAnswer::getSessionId, sessionId)
                .orderByAsc(PracticeAnswer::getId));
        PracticeDetailVO detail = buildPracticeDetail(session, questions, answers);
        if (answers.stream().anyMatch(answer -> REVIEW_MODE_AI_PENDING.equalsIgnoreCase(answer.getReviewMode()))) {
            practiceSessionMapper.selectPendingReviews(userId, List.of(sessionId)).stream().findFirst().ifPresent(review -> {
                detail.setReviewTaskId(review.taskId());
                detail.setReviewTaskStatus(review.taskStatus());
                detail.setReviewRetryable(review.retryable());
            });
        }
        return detail;
    }

    /**
     * 修改练习名称。
     *
     * @param userId 当前登录用户 ID
     * @param sessionId 练习会话 ID
     * @param sessionName 新练习名称
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void renamePracticeSession(Long userId, Long sessionId, String sessionName) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1"));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }
        String normalizedName = normalizeSessionName(sessionName);
        // 只更新名称，避免与交卷并发时用旧实体把 SUBMITTED 改回 IN_PROGRESS。
        practiceSessionMapper.update(null, new LambdaUpdateWrapper<PracticeSession>()
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId)
                .set(PracticeSession::getSessionName, normalizedName));
    }

    /**
     * 等待 AI 简答题判分完成。
     *
     * <p>这个方法会短时间轮询数据库，直到没有 AI_PENDING 答案或达到等待上限。</p>
     *
     * @param userId 当前登录用户 ID
     * @param sessionId 练习会话 ID
     * @param timeoutMs 最长等待毫秒数
     * @return AI 判分状态
     */
    @Override
    public PracticeReviewStatusVO waitForAiReview(Long userId, Long sessionId, Long timeoutMs) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1"));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }

        long waitTimeoutMs = Math.max(1000L, Math.min(timeoutMs == null ? 20000L : timeoutMs, 20000L));
        long deadline = System.currentTimeMillis() + waitTimeoutMs;
        boolean pending = hasPendingAiReview(sessionId);
        while (pending && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
            pending = hasPendingAiReview(sessionId);
        }

        return PracticeReviewStatusVO.builder()
                .sessionId(sessionId)
                .completed(!pending)
                .pending(pending)
                .build();
    }

    /**
     * 立即处理所有待 AI 判分的简答题。
     *
     * <p>查出当前会话中 reviewMode 为 AI_PENDING 的答案，逐题调用 AI 或规则兜底评分。
     * 模型调用在无事务状态下进行（可能耗时数分钟，期间不占用数据库连接），
     * 全部评完后再用一个短事务写回每题分数并刷新整场练习的总分和正确率。</p>
     *
     * @param sessionId 练习会话 ID
     */
    @Override
    public List<String> reviewPendingShortAnswersNow(Long userId, Long sessionId, Long taskId) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .select(PracticeSession.class, field -> true)
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }
        if (!SESSION_STATUS_SUBMITTED.equals(session.getSessionStatus())
                || (session.getReviewTaskId() != null && !session.getReviewTaskId().equals(taskId))) {
            throw new BusinessException("练习未提交或已有新的评分任务");
        }

        List<QuestionItem> questions = listSessionQuestions(session);
        Map<Long, QuestionItem> questionMap = questions.stream()
                .collect(Collectors.toMap(QuestionItem::getId, Function.identity()));

        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, sessionId)
                .orderByAsc(PracticeAnswer::getId));

        if (answers.stream().noneMatch(answer -> REVIEW_MODE_AI_PENDING.equalsIgnoreCase(answer.getReviewMode()))) {
            return List.of();
        }
        if (session.getQuestionSnapshotJson() == null) {
            validateLegacyReviewScope(session, questionMap, answers);
        }

        // 阶段一：逐题调用模型，只在内存里累积评分结果。
        List<PracticeAnswer> reviewedAnswers = new ArrayList<>();
        Set<String> reviewModels = new LinkedHashSet<>();
        for (PracticeAnswer answer : answers) {
            if (!REVIEW_MODE_AI_PENDING.equalsIgnoreCase(answer.getReviewMode())) {
                continue;
            }
            QuestionItem question = questionMap.get(answer.getQuestionId());
            if (question == null || !isShortAnswer(question.getQuestionType())) {
                throw new BusinessException("待评分题目已不可用");
            }
            Integer recorded = PracticeQuestions.recordedScore(session, answer);
            AnswerReview review = evaluateShortAnswerWithAi(
                    session.getUserId(),
                    session.getMaterialId(),
                    question,
                    answer,
                    safeScore(recorded != null ? recorded : question.getScore())
            );
            answer.setIsCorrect(review.correct() ? 1 : 0);
            answer.setObtainedScore(review.score());
            answer.setReviewMode(review.mode());
            answer.setReviewComment(review.comment());
            answer.setMarkedWrong(review.correct() ? 0 : 1);
            reviewedAnswers.add(answer);
            if (StringUtils.hasText(review.modelName())) reviewModels.add(review.modelName().trim());
        }
        // 阶段二：短事务写回分数并刷新会话汇总。
        transactionTemplate.executeWithoutResult(status -> {
            PracticeSession latest = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                    .eq(PracticeSession::getId, sessionId)
                    .eq(PracticeSession::getUserId, userId)
                    .last("limit 1 for update"));
            if (latest == null || latest.getReviewTaskId() != null && !latest.getReviewTaskId().equals(taskId)) {
                throw new BusinessException("练习不存在或评分任务已变更");
            }
            for (PracticeAnswer answer : reviewedAnswers) {
                practiceAnswerMapper.update(answer, new LambdaUpdateWrapper<PracticeAnswer>()
                        .eq(PracticeAnswer::getId, answer.getId())
                        .eq(PracticeAnswer::getReviewMode, REVIEW_MODE_AI_PENDING));
            }
            refreshSessionScore(latest, questions);
        });
        return List.copyOf(reviewModels);
    }

    /** 升级前已交卷的多题练习没有单题快照。检测到换题、总分变化或已有得分冲突时保留原卷。 */
    private void validateLegacyReviewScope(
            PracticeSession session, Map<Long, QuestionItem> questions, List<PracticeAnswer> answers
    ) {
        if (session.getTotalQuestions() == null || session.getTotalQuestions() != questions.size()) {
            throw new BusinessException("旧练习的题目数量已变化，无法按原卷评分，请重新开始练习");
        }
        if (questions.size() == 1) return;
        Map<Long, PracticeAnswer> submitted = answers.stream()
                .collect(Collectors.toMap(PracticeAnswer::getQuestionId, Function.identity(), (left, right) -> right));
        if (!questions.keySet().equals(submitted.keySet())) {
            throw new BusinessException("旧练习的题目已变化，无法按原卷评分，请重新开始练习");
        }
        int total = 0;
        for (QuestionItem question : questions.values()) {
            PracticeAnswer answer = submitted.get(question.getId());
            int score = safeScore(answer.getScoreSnapshot() != null ? answer.getScoreSnapshot() : question.getScore());
            if (answer.getObtainedScore() != null && answer.getObtainedScore() > score) {
                throw new BusinessException("旧练习的题目分值已变化，无法按原卷评分，请重新开始练习");
            }
            total += score;
        }
        if (session.getTotalScore() == null || session.getTotalScore() != total) {
            throw new BusinessException("旧练习的总分已变化，无法按原卷评分，请重新开始练习");
        }
    }

    /**
     * 删除练习记录。
     *
     * <p>先解除助手会话引用，再删除该练习下的所有答案和练习会话。</p>
     *
     * @param userId 当前登录用户 ID
     * @param sessionId 练习会话 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePracticeSession(Long userId, Long sessionId) {
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .select(PracticeSession::getId)
                .eq(PracticeSession::getId, sessionId)
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1 for update"));
        if (session == null) {
            throw new BusinessException(404, "练习记录不存在");
        }

        assistantCleanup.detach(userId, null, List.of(sessionId));
        practiceAnswerMapper.delete(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, sessionId));
        practiceSessionMapper.deleteById(sessionId);
    }

    /**
     * 判断练习会话中是否还有等待 AI 判分的答案。
     *
     * @param sessionId 练习会话 ID
     * @return true 表示仍有待判分答案
     */
    private boolean hasPendingAiReview(Long sessionId) {
        return practiceAnswerMapper.selectCount(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, sessionId)
                .eq(PracticeAnswer::getReviewMode, REVIEW_MODE_AI_PENDING)) > 0;
    }

    /**
     * 重新统计练习会话分数。
     *
     * <p>简答题异步判分完成后，原来的总分和正确率需要重新计算。</p>
     *
     * @param session 持锁读取的最新练习记录
     */
    private void refreshSessionScore(PracticeSession session, List<QuestionItem> questions) {
        Set<Long> allowedIds = questions.stream().map(QuestionItem::getId).collect(Collectors.toSet());
        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, session.getId())).stream()
                .filter(answer -> allowedIds.contains(answer.getQuestionId()))
                .toList();

        int correctCount = (int) answers.stream()
                .filter(answer -> answer.getIsCorrect() != null && answer.getIsCorrect() == 1)
                .count();
        int obtainedScore = answers.stream()
                .map(PracticeAnswer::getObtainedScore)
                .filter(score -> score != null && score > 0)
                .mapToInt(Integer::intValue)
                .sum();

        // 仅刷新判分结果，不覆盖交卷时的满分、题数或用户并发修改的名称。
        session.setCorrectCount(correctCount);
        session.setObtainedScore(obtainedScore);
        session.setAccuracyRate(calculateAccuracy(correctCount, questions.size()));
        practiceSessionMapper.updateById(session);
    }

    /**
     * 查询当前用户拥有的题集。
     *
     * @param userId 当前登录用户 ID
     * @param questionSetId 题集 ID
     * @return 题集实体
     */
    private QuestionSet getOwnedQuestionSet(Long userId, Long questionSetId) {
        QuestionSet questionSet = questionSetMapper.selectOne(new LambdaQueryWrapper<QuestionSet>()
                .eq(QuestionSet::getId, questionSetId)
                .eq(QuestionSet::getUserId, userId)
                .last("limit 1 for update"));
        if (questionSet == null) {
            throw new BusinessException(404, "题集不存在");
        }
        return questionSet;
    }

    /**
     * 查询题集下的题目，并按排序号升序排列。
     *
     * @param questionSetId 题集 ID
     * @return 题目列表
     */
    private List<QuestionItem> listQuestionItems(Long questionSetId) {
        return questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getQuestionSetId, questionSetId)
                .orderByAsc(QuestionItem::getSortNo));
    }

    /** 非空范围必须完整且合法，不能因异常或过期题号悄悄扩大为整套题。 */
    private List<Long> validateQuestionIds(List<Long> ids) {
        if (ids == null) return null;
        if (ids.isEmpty() || ids.size() > 100) {
            throw new BusinessException("专项练习题目数量必须在1至100之间");
        }
        if (ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new BusinessException("题目ID必须为正整数");
        }
        if (new LinkedHashSet<>(ids).size() != ids.size()) {
            throw new BusinessException("专项练习不能包含重复题目");
        }
        return List.copyOf(ids);
    }

    private List<QuestionItem> selectQuestions(List<QuestionItem> questions, List<Long> ids) {
        if (ids == null) return questions;
        Set<Long> selectedIds = new LinkedHashSet<>(ids);
        List<QuestionItem> selected = questions.stream().filter(question -> selectedIds.contains(question.getId())).toList();
        if (selected.size() != ids.size()) {
            throw new BusinessException("所选题目不存在或不属于当前题集，请刷新后重试");
        }
        return selected;
    }

    private List<QuestionItem> listSessionQuestions(PracticeSession session) {
        List<QuestionItem> items = session.getQuestionSnapshotJson() == null
                ? listQuestionItems(session.getQuestionSetId()) : PracticeQuestions.read(session);
        return selectQuestions(items, readQuestionIds(session));
    }

    private String writeQuestionIds(List<QuestionItem> questions) {
        try {
            return objectMapper.writeValueAsString(questions.stream().map(QuestionItem::getId).toList());
        } catch (Exception exception) {
            throw new BusinessException("保存练习范围失败");
        }
    }

    private List<Long> readQuestionIds(PracticeSession session) {
        if (session.getQuestionIdsJson() == null) return null;
        try {
            JsonNode root = objectMapper.readTree(session.getQuestionIdsJson());
            if (root == null || !root.isArray()) throw new IllegalArgumentException();
            List<Long> ids = new ArrayList<>();
            for (JsonNode value : root) {
                if (!value.isIntegralNumber() || !value.canConvertToLong()) throw new IllegalArgumentException();
                ids.add(value.longValue());
            }
            return validateQuestionIds(ids);
        } catch (Exception exception) {
            throw new BusinessException("练习范围记录无效，请重新开始练习");
        }
    }

    /**
     * 客观题规则判分。
     *
     * <p>选择题、判断题等题型会直接比较用户答案和标准答案。</p>
     *
     * @param question 题目实体
     * @param userAnswer 用户答案
     * @return 判分结果
     */
    private AnswerReview evaluateObjectiveAnswer(QuestionItem question, String userAnswer) {
        boolean correct = isCorrect(question, userAnswer);
        return new AnswerReview(
                correct,
                correct ? safeScore(question.getScore()) : 0,
                REVIEW_MODE_RULE,
                correct ? "规则判定：答案匹配" : "规则判定：答案不匹配",
                correct ? "系统已根据标准答案完成判定。" : "系统已根据标准答案完成判定，当前答案未命中参考答案。"
        );
    }

    /**
     * 为简答题创建初始判分结果。
     *
     * <p>未作答会直接给 0 分；已作答则标记为 AI_PENDING，等待后续 AI 判分。</p>
     *
     * @param question 题目实体
     * @param userAnswer 用户答案
     * @return 初始判分结果
     */
    private AnswerReview buildPendingShortAnswerReview(QuestionItem question, String userAnswer) {
        int fullScore = safeScore(question.getScore());
        if (!StringUtils.hasText(userAnswer)) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_AI,
                    "AI 判分：0/" + fullScore,
                    "未作答，AI 无法完成评分。"
            );
        }
        return new AnswerReview(
                false,
                0,
                REVIEW_MODE_AI_PENDING,
                "AI 评分中",
                "客观题已完成判分，简答题正在由 AI 评分，请稍后刷新查看。"
        );
    }

    /**
     * 判断客观题答案是否匹配。
     *
     * @param question 题目实体
     * @param userAnswer 用户答案
     * @return true 表示答案正确
     */
    private boolean isCorrect(QuestionItem question, String userAnswer) {
        if (!StringUtils.hasText(userAnswer) || !StringUtils.hasText(question.getCorrectAnswer())) {
            return false;
        }
        if (MultipleChoiceAnswers.isMultiple(question.getQuestionType())) {
            String expected = MultipleChoiceAnswers.normalize(question.getCorrectAnswer());
            String actual = MultipleChoiceAnswers.normalize(userAnswer);
            return expected != null && expected.contains(",") && expected.equals(actual);
        }
        return question.getCorrectAnswer().trim().equalsIgnoreCase(userAnswer.trim());
    }

    /**
     * 使用 AI 评阅简答题。
     *
     * <p>优先调用 AI 模型；如果 AI 配置不可用或调用失败，就使用规则兜底评分，
     * 确保用户最终能看到一个可解释的结果。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 关联资料 ID
     * @param question 题目实体
     * @param answer 作答记录，保存实际检索证据
     * @param fullScore 本次作答适用的满分
     * @return 判分结果
     */
    private AnswerReview evaluateShortAnswerWithAi(
            Long userId,
            Long materialId,
            QuestionItem question,
            PracticeAnswer answer,
            int fullScore
    ) {
        String userAnswer = answer.getUserAnswer();
        if (!StringUtils.hasText(userAnswer)) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_AI,
                    "AI 判分：0/" + fullScore,
                    "未作答，AI 无法识别到有效答题内容。"
            );
        }

        String referenceAnswer = trimToNull(question.getCorrectAnswer());
        if (!StringUtils.hasText(referenceAnswer)) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_RULE,
                    "规则评分：0/" + fullScore,
                    "题目暂未配置参考答案，无法执行 AI 判分。"
            );
        }

        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())
                || Boolean.TRUE.equals(config.mockMode())
                || !StringUtils.hasText(config.apiKey())) {
            return buildRuleFallbackReview(question, userAnswer, referenceAnswer, fullScore,
                    "AI 判分暂时不可用，已按参考答案规则暂代评分。");
        }

        List<RetrievedSegmentVO> sourceSegments = resolvePracticeAnswerSourceSegments(userId, materialId, question);
        try {
            answer.setSourceSegmentsJson(objectMapper.writeValueAsString(sourceSegments));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new BusinessException("保存简答题评分依据失败");
        }
        try {
            String modelName = StringUtils.hasText(config.defaultModel()) ? config.defaultModel() : "gpt-4o-mini";
            String content = aiChatService.chat(
                    buildShortAnswerSystemPrompt(),
                    buildShortAnswerUserPrompt(question, userAnswer, referenceAnswer, fullScore, sourceSegments),
                    modelName,
                    0.2
            );
            ShortAnswerAiReviewPayload payload = parseShortAnswerReview(content);
            int score = clampScore(payload.score(), fullScore);
            boolean correct = payload.correct() != null
                    ? payload.correct()
                    : score >= Math.max(1, Math.round(fullScore * 0.6f));
            String comment = StringUtils.hasText(payload.comment())
                    ? payload.comment().trim()
                    : "AI 已根据参考答案完成判分。";
            // 评语列为 VARCHAR(1000)。模型超长输出不能导致整卷评分回滚。
            if (comment.codePointCount(0, comment.length()) > 1000) {
                comment = comment.substring(0, comment.offsetByCodePoints(0, 999)) + "…";
            }
            return new AnswerReview(
                    correct,
                    score,
                    REVIEW_MODE_AI,
                    "AI 判分：" + score + "/" + fullScore,
                    comment,
                    modelName
            );
        } catch (Exception exception) {
            return buildRuleFallbackReview(
                    question,
                    userAnswer,
                    referenceAnswer,
                    fullScore,
                    "AI 判分失败，已按参考答案规则暂代评分。"
            );
        }
    }

    /**
     * AI 不可用时的规则兜底评分。
     *
     * <p>它会从字符覆盖度、长度比例和关键词覆盖度三个角度估算相似度。</p>
     *
     * @param question 题目实体
     * @param userAnswer 用户答案
     * @param referenceAnswer 参考答案
     * @param fullScore 满分
     * @param prefixComment 评分说明前缀
     * @return 规则评分结果
     */
    private AnswerReview buildRuleFallbackReview(
            QuestionItem question,
            String userAnswer,
            String referenceAnswer,
            int fullScore,
            String prefixComment
    ) {
        String normalizedUser = normalizeText(userAnswer);
        String normalizedReference = normalizeText(referenceAnswer);
        if (!StringUtils.hasText(normalizedUser) || !StringUtils.hasText(normalizedReference)) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_RULE,
                    "规则评分：0/" + fullScore,
                    prefixComment + " 答案文本过短或缺少有效内容。"
            );
        }

        if (normalizedUser.equals(normalizedReference)) {
            return new AnswerReview(
                    true,
                    fullScore,
                    REVIEW_MODE_RULE,
                    "规则评分：" + fullScore + "/" + fullScore,
                    prefixComment + " 答案与参考答案高度一致。"
            );
        }

        double coverage = calculateCoverage(normalizedReference, normalizedUser);
        double lengthRatio = calculateLengthRatio(normalizedReference, normalizedUser);
        double keywordCoverage = calculateKeywordCoverage(referenceAnswer, userAnswer);
        double similarity = Math.min(1.0, coverage * 0.45 + lengthRatio * 0.2 + keywordCoverage * 0.35);
        if (normalizedUser.contains(normalizedReference)) {
            similarity = Math.max(similarity, 0.82);
        } else if (normalizedReference.contains(normalizedUser)) {
            // 单纯摘录片段按实际长度占比计，最多给部分分，避免重复字被算成多个要点。
            similarity = Math.min(lengthRatio, 0.82);
        }

        int passingScore = Math.max(1, Math.round(fullScore * 0.6f));
        int awardedScore;
        String feedback;
        if (similarity >= 0.85) {
            awardedScore = fullScore;
            feedback = "答案覆盖了大部分核心要点，表述已经接近参考答案。";
        } else if (similarity >= 0.65) {
            awardedScore = Math.max(1, Math.round(fullScore * 0.7f));
            feedback = "答案命中了主要知识点，但仍有个别关键表述不完整。";
        } else if (similarity >= 0.4) {
            // 1、2 分题也不能因取整让部分命中直接及格。
            awardedScore = Math.min(passingScore - 1, Math.round(fullScore * 0.4f));
            feedback = "答案只覆盖了部分知识点，建议对照参考答案补全关键概念。";
        } else {
            awardedScore = 0;
            feedback = "答案与参考答案重合较少，核心知识点覆盖不足。";
        }

        boolean correct = awardedScore >= passingScore;
        return new AnswerReview(
                correct,
                awardedScore,
                REVIEW_MODE_RULE,
                "规则评分：" + awardedScore + "/" + fullScore,
                prefixComment + " " + feedback
        );
    }

    /**
     * 构建简答题 AI 判分的系统提示词。
     *
     * <p>系统提示词用于约束 AI 的角色、评分规则和输出格式。</p>
     *
     * @return 系统提示词
     */
    private String buildShortAnswerSystemPrompt() {
        return """
                你是一名严谨的中文主观题阅卷助手。
                请严格依据题目、资料摘录、参考答案、题目解析和学生答案给出分数。
                评分要求：
                1. score 必须是 0 到满分之间的整数。
                2. 可以给部分分，但不要超过满分。
                3. comment 使用中文，简洁说明命中的要点与不足，控制在 80 字以内。
                4. correct 表示是否达到及格线，默认按 60% 满分判断。
                5. 只返回 JSON，不要返回 Markdown，不要输出额外解释。
                返回格式：
                {
                  "score": 6,
                  "correct": true,
                  "comment": "答案覆盖了……，但还缺少……"
                }
                """;
    }

    /**
     * 构建简答题 AI 判分的用户提示词。
     *
     * @param question 题目实体
     * @param userAnswer 用户答案
     * @param referenceAnswer 参考答案
     * @param fullScore 满分
     * @param sourceSegments 资料摘录
     * @return 用户提示词
     */
    private String buildShortAnswerUserPrompt(
            QuestionItem question,
            String userAnswer,
            String referenceAnswer,
            int fullScore,
            List<RetrievedSegmentVO> sourceSegments
    ) {
        String analysis = StringUtils.hasText(question.getAnswerAnalysis()) ? question.getAnswerAnalysis().trim() : "无";
        return """
                请为下面这道简答题评分。

                题目：
                %s

                满分：
                %d

                参考答案：
                %s

                题目解析：
                %s

                评分时请优先参考最贴近题目要点的资料摘录，不要泛化到目录、附录、参考链接。

                资料摘录：
                %s

                学生答案：
                %s
                """.formatted(
                question.getStemText(),
                fullScore,
                referenceAnswer,
                analysis,
                formatRagSegments(sourceSegments),
                userAnswer
        );
    }

    /**
     * 检索简答题判分时需要参考的资料片段。
     *
     * <p>先从向量库召回候选片段，再用关键词和片段质量重新排序，选出最相关的少量片段。</p>
     *
     * @param userId 当前登录用户 ID
     * @param materialId 关联资料 ID
     * @param question 题目实体
     * @return 资料片段列表
     */
    private List<RetrievedSegmentVO> resolvePracticeAnswerSourceSegments(
            Long userId,
            Long materialId,
            QuestionItem question
    ) {
        if (userId == null || materialId == null || question == null) {
            return List.of();
        }

        try {
            List<RetrievedSegment> segments = retrievalService.retrieveMaterialSegments(
                    userId,
                    materialId,
                    buildPracticeRetrievalQuery(question),
                    SHORT_ANSWER_SOURCE_CANDIDATE_LIMIT
            );
            return selectPracticeSourceSegments(question, AiQuestionServiceImpl.toRetrievedSegmentVOList(segments));
        } catch (Exception exception) {
            return List.of();
        }
    }

    /**
     * 构建练习判分的资料检索查询词。
     *
     * @param question 题目实体
     * @return 用于向量检索的查询文本
     */
    private String buildPracticeRetrievalQuery(QuestionItem question) {
        StringBuilder builder = new StringBuilder();
        builder.append(trimForQuery(question.getStemText(), 80)).append(" ");
        if (StringUtils.hasText(question.getKnowledgePoint())) {
            builder.append(question.getKnowledgePoint().trim()).append(" ");
        }
        for (String keyword : buildPracticeFocusKeywords(question)) {
            builder.append(trimForQuery(keyword, 24)).append(" ");
        }
        if (StringUtils.hasText(question.getAnswerAnalysis())) {
            builder.append(trimForQuery(question.getAnswerAnalysis(), 60)).append(" ");
        }
        builder.append("核心知识点 关键要点 定义 特点 作用 原理");
        return builder.toString().trim();
    }

    /**
     * 把资料片段格式化成 AI 提示词中的摘录文本。
     *
     * @param sourceSegments 资料片段列表
     * @return 可放入提示词的摘录文本
     */
    private String formatRagSegments(List<RetrievedSegmentVO> sourceSegments) {
        if (sourceSegments == null || sourceSegments.isEmpty()) {
            return "暂无命中的资料摘录，可仅结合参考答案与题目解析评分。";
        }

        StringBuilder builder = new StringBuilder();
        for (RetrievedSegmentVO segment : sourceSegments) {
            builder.append("[片段#")
                    .append(segment.getSegmentNo() == null ? "--" : segment.getSegmentNo())
                    .append("]");
            if (segment.getPageNo() != null) {
                builder.append("[第 ").append(segment.getPageNo()).append(" 页]");
            }
            if (StringUtils.hasText(segment.getSectionTitle())) {
                builder.append("[")
                        .append(segment.getSectionTitle().trim())
                        .append("]");
            }
            builder.append(" ")
                    .append(trimSourceExcerpt(segment.getContentText()))
                    .append(System.lineSeparator());
        }
        return builder.toString().trim();
    }

    /**
     * 从候选资料片段中选择最适合判分的片段。
     *
     * @param question 题目实体
     * @param candidates 候选片段
     * @return 最终用于判分的片段
     */
    private List<RetrievedSegmentVO> selectPracticeSourceSegments(
            QuestionItem question,
            List<RetrievedSegmentVO> candidates
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        List<String> focusKeywords = buildPracticeFocusKeywords(question);
        List<RankedPracticeSource> rankedSources = new ArrayList<>();
        for (int index = 0; index < candidates.size(); index++) {
            RetrievedSegmentVO segment = candidates.get(index);
            rankedSources.add(new RankedPracticeSource(
                    segment,
                    scorePracticeSourceSegment(question, segment, focusKeywords),
                    index
            ));
        }

        List<RetrievedSegmentVO> selected = rankedSources.stream()
                .sorted(Comparator.comparingDouble(RankedPracticeSource::score).reversed()
                        .thenComparingInt(RankedPracticeSource::originalIndex))
                .map(RankedPracticeSource::segment)
                .limit(SHORT_ANSWER_SOURCE_LIMIT)
                .toList();
        return selected.isEmpty()
                ? candidates.stream().limit(SHORT_ANSWER_SOURCE_LIMIT).toList()
                : selected;
    }

    /**
     * 提取简答题关注关键词。
     *
     * <p>关键词来自题干、知识点、参考答案和解析，用于给资料片段重新排序。</p>
     *
     * @param question 题目实体
     * @return 关键词列表
     */
    private List<String> buildPracticeFocusKeywords(QuestionItem question) {
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        if (question == null) {
            return List.of();
        }
        keywords.addAll(extractKeywords(trimForQuery(question.getStemText(), 80)));
        if (StringUtils.hasText(question.getKnowledgePoint())) {
            keywords.addAll(extractKeywords(question.getKnowledgePoint()));
        }
        if (StringUtils.hasText(question.getCorrectAnswer())) {
            keywords.addAll(extractKeywords(trimForQuery(question.getCorrectAnswer(), 120)));
        }
        if (StringUtils.hasText(question.getAnswerAnalysis())) {
            keywords.addAll(extractKeywords(trimForQuery(question.getAnswerAnalysis(), 60)));
        }
        return keywords.stream().limit(10).toList();
    }

    /**
     * 给候选资料片段打分。
     *
     * <p>分数综合考虑向量相似度、关键词覆盖度、知识点命中和片段质量。</p>
     *
     * @param question 题目实体
     * @param segment 候选片段
     * @param focusKeywords 关注关键词
     * @return 片段排序分数
     */
    private double scorePracticeSourceSegment(
            QuestionItem question,
            RetrievedSegmentVO segment,
            List<String> focusKeywords
    ) {
        if (segment == null) {
            return 0D;
        }

        String title = trimToNull(segment.getSectionTitle());
        String content = trimToNull(segment.getContentText());
        String normalizedTitle = normalizeText(title);
        String normalizedContent = normalizeText(content);
        double semanticScore = segment.getScore() == null ? 0D : segment.getScore();
        double keywordScore = computePracticeKeywordCoverage(focusKeywords, normalizedTitle, normalizedContent);
        double score = semanticScore * 0.78D + keywordScore * 0.98D;

        String normalizedKnowledgePoint = normalizeText(question == null ? null : question.getKnowledgePoint());
        if (StringUtils.hasText(normalizedKnowledgePoint) && normalizedTitle.contains(normalizedKnowledgePoint)) {
            score += 0.22D;
        }
        if (StringUtils.hasText(normalizedKnowledgePoint) && normalizedContent.contains(normalizedKnowledgePoint)) {
            score += 0.12D;
        }
        if (containsLowSignalSourceMarker(title)) {
            score -= 0.32D;
        }
        if (containsLowSignalSourceMarker(content)) {
            score -= 0.16D;
        }

        int contentLength = content == null ? 0 : content.trim().length();
        if (contentLength >= 60 && contentLength <= 420) {
            score += 0.08D;
        } else if (contentLength > 900) {
            score -= 0.08D;
        }
        return score;
    }

    /**
     * 计算关键词在标题和正文中的覆盖度。
     *
     * @param keywords 关键词列表
     * @param normalizedTitle 规范化后的片段标题
     * @param normalizedContent 规范化后的片段正文
     * @return 覆盖度分数
     */
    private double computePracticeKeywordCoverage(
            List<String> keywords,
            String normalizedTitle,
            String normalizedContent
    ) {
        if ((keywords == null || keywords.isEmpty())
                || (!StringUtils.hasText(normalizedTitle) && !StringUtils.hasText(normalizedContent))) {
            return 0D;
        }

        double totalWeight = 0D;
        double matchedWeight = 0D;
        for (String keyword : keywords) {
            String normalizedKeyword = normalizeText(keyword);
            if (!StringUtils.hasText(normalizedKeyword)) {
                continue;
            }
            double weight = Math.max(1D, Math.min(3.2D, normalizedKeyword.length() * 0.4D));
            totalWeight += weight;
            if (normalizedTitle.contains(normalizedKeyword)) {
                matchedWeight += weight * 1.15D;
                continue;
            }
            if (normalizedContent.contains(normalizedKeyword)) {
                matchedWeight += weight;
            }
        }
        return totalWeight <= 0 ? 0D : matchedWeight / totalWeight;
    }

    /**
     * 判断资料片段是否包含低价值标记。
     *
     * @param text 待检查文本
     * @return true 表示片段可能是目录、附录或链接类内容
     */
    private boolean containsLowSignalSourceMarker(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        String normalized = text.toLowerCase();
        for (String marker : SHORT_ANSWER_LOW_SIGNAL_MARKERS) {
            if (text.contains(marker) || normalized.contains(marker.toLowerCase())) {
                return true;
            }
        }
        return normalized.contains("http://") || normalized.contains("https://") || normalized.contains("www.");
    }

    /**
     * 裁剪资料摘录，避免提示词过长。
     *
     * @param content 原始片段正文
     * @return 最多 260 字符的单行摘录
     */
    private String trimSourceExcerpt(String content) {
        String normalized = trimToNull(content);
        if (!StringUtils.hasText(normalized)) {
            return "";
        }
        String singleLine = normalized.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 260 ? singleLine : singleLine.substring(0, 260) + "...";
    }

    /**
     * 裁剪检索查询文本。
     *
     * @param value 原始文本
     * @param maxLength 最大长度
     * @return 裁剪后的文本
     */
    private String trimForQuery(String value, int maxLength) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 解析 AI 返回的简答题判分 JSON。
     *
     * @param content AI 原始返回内容
     * @return 结构化判分结果
     */
    private ShortAnswerAiReviewPayload parseShortAnswerReview(String content) {
        try {
            JsonNode root = objectMapper.readTree(normalizeJsonContent(content));
            if (root == null || root.isMissingNode()) {
                throw new BusinessException("AI 判分结果为空");
            }
            Integer score = root.has("score") && root.get("score").canConvertToInt()
                    ? root.get("score").asInt()
                    : null;
            Boolean correct = root.has("correct") && !root.get("correct").isNull()
                    ? root.get("correct").asBoolean()
                    : null;
            String comment = trimToNull(root.path("comment").asText(null));
            if (score == null) {
                throw new BusinessException("AI 判分结果缺少 score");
            }
            return new ShortAnswerAiReviewPayload(score, correct, comment);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "解析 AI 判分结果失败: " + exception.getMessage());
        }
    }

    /**
     * 清理 AI 返回内容中的 Markdown 代码块包裹。
     *
     * @param content AI 原始返回内容
     * @return 纯 JSON 字符串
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
     * 去除字符串首尾空白，空字符串返回 null。
     *
     * @param value 原始字符串
     * @return 规范化后的字符串或 null
     */
    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 把 AI 分数限制在 0 到满分之间。
     *
     * @param score AI 返回分数
     * @param fullScore 满分
     * @return 合法分数
     */
    private int clampScore(Integer score, int fullScore) {
        if (score == null) {
            return 0;
        }
        return Math.max(0, Math.min(fullScore, score));
    }

    /**
     * 规范化文本，便于做相似度或包含关系判断。
     *
     * @param text 原始文本
     * @return 小写并去掉标点空白后的文本
     */
    private String normalizeText(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return text.toLowerCase().replaceAll("[\\p{Punct}\\p{IsPunctuation}\\s]+", "");
    }

    /**
     * 计算参考答案字符被用户答案覆盖的比例。
     *
     * @param reference 规范化后的参考答案
     * @param userAnswer 规范化后的用户答案
     * @return 覆盖比例，范围 0 到 1
     */
    private double calculateCoverage(String reference, String userAnswer) {
        if (!StringUtils.hasText(reference) || !StringUtils.hasText(userAnswer)) {
            return 0;
        }
        int matched = 0;
        for (int i = 0; i < reference.length(); i++) {
            if (userAnswer.indexOf(reference.charAt(i)) >= 0) {
                matched++;
            }
        }
        return Math.min(1.0, matched * 1.0 / Math.max(1, reference.length()));
    }

    /**
     * 计算用户答案和参考答案的长度接近程度。
     *
     * @param reference 参考答案
     * @param userAnswer 用户答案
     * @return 长度比例，范围 0 到 1
     */
    private double calculateLengthRatio(String reference, String userAnswer) {
        if (!StringUtils.hasText(reference) || !StringUtils.hasText(userAnswer)) {
            return 0;
        }
        int longer = Math.max(reference.length(), userAnswer.length());
        int shorter = Math.min(reference.length(), userAnswer.length());
        return longer == 0 ? 0 : shorter * 1.0 / longer;
    }

    /**
     * 计算参考答案关键词在用户答案中的覆盖度。
     *
     * @param referenceAnswer 参考答案
     * @param userAnswer 用户答案
     * @return 关键词覆盖度
     */
    private double calculateKeywordCoverage(String referenceAnswer, String userAnswer) {
        Set<String> keywords = extractKeywords(referenceAnswer);
        if (keywords.isEmpty() || !StringUtils.hasText(userAnswer)) {
            return 0;
        }
        int matched = 0;
        for (String keyword : keywords) {
            if (userAnswer.contains(keyword)) {
                matched++;
            }
        }
        return matched * 1.0 / keywords.size();
    }

    /**
     * 从文本中提取关键词。
     *
     * <p>当前实现是轻量级规则切分，适合初步兜底评分，不等同于专业分词器。</p>
     *
     * @param text 原始文本
     * @return 关键词集合
     */
    private Set<String> extractKeywords(String text) {
        if (!StringUtils.hasText(text)) {
            return Set.of();
        }
        Set<String> keywords = new LinkedHashSet<>();
        for (String token : text.split("[，。；：,.;:\\s()（）]+")) {
            String item = token.trim();
            if (item.length() >= 2 && !SHORT_ANSWER_KEYWORD_STOP_WORDS.contains(item)) {
                keywords.add(item);
            }
        }
        if (keywords.isEmpty()) {
            keywords.add(text.trim());
        }
        return keywords;
    }

    /**
     * 获取安全分值。
     *
     * @param score 原始分值
     * @return 如果原始分值为空或小于等于 0，则返回 1
     */
    private int safeScore(Integer score) {
        return score == null || score <= 0 ? 1 : score;
    }

    /**
     * 计算正确率百分比。
     *
     * @param correctCount 正确题数
     * @param total 总题数
     * @return 保留两位小数的正确率
     */
    private BigDecimal calculateAccuracy(int correctCount, int total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(correctCount * 100.0 / total).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 校验并规范化练习名称。
     *
     * @param sessionName 原始练习名称
     * @return 去除首尾空白后的练习名称
     */
    private String normalizeSessionName(String sessionName) {
        if (!StringUtils.hasText(sessionName)) {
            throw new BusinessException("练习名称不能为空");
        }
        String normalized = sessionName.trim();
        if (normalized.length() > 200) {
            throw new BusinessException("练习名称长度不能超过200个字符");
        }
        return normalized;
    }

    /**
     * 组装练习详情返回对象。
     *
     * <p>这个方法会把题目列表和答案列表合并成前端需要的一道题一条记录的结构。</p>
     *
     * @param session 练习会话
     * @param questions 题目列表
     * @param answers 答案列表
     * @return 练习详情
     */
    private PracticeDetailVO buildPracticeDetail(
            PracticeSession session,
            List<QuestionItem> questions,
            List<PracticeAnswer> answers
    ) {
        Map<Long, PracticeAnswer> answerMap = answers.stream()
                .collect(Collectors.toMap(PracticeAnswer::getQuestionId, Function.identity(), (left, right) -> right));

        List<PracticeAnswerVO> answerVOS = questions.stream()
                .map(question -> {
                    PracticeAnswer answer = answerMap.get(question.getId());
                    AnswerReview review = buildReviewForDetail(session, question, answer);
                    List<RetrievedSegmentVO> sourceSegments = answer == null ? List.of()
                            : QuestionSetSources.decode(objectMapper, answer.getSourceSegmentsJson());
                    return PracticeAnswerVO.builder()
                            .questionId(question.getId())
                            .questionType(question.getQuestionType())
                            .stemText(question.getStemText())
                            .optionA(question.getOptionA())
                            .optionB(question.getOptionB())
                            .optionC(question.getOptionC())
                            .optionD(question.getOptionD())
                            .correctAnswer(question.getCorrectAnswer())
                            .referenceAnswer(question.getCorrectAnswer())
                            .userAnswer(answer == null ? null : answer.getUserAnswer())
                            .isCorrect(answer == null ? null : answer.getIsCorrect())
                            .obtainedScore(answer == null ? null : answer.getObtainedScore())
                            .aiScore(review.score())
                            .reviewMode(review.mode())
                            .reviewLabel(review.label())
                            .reviewComment(review.comment())
                            .answerAnalysis(question.getAnswerAnalysis())
                            .sourceSegments(sourceSegments)
                            .build();
                })
                .toList();

        return PracticeDetailVO.builder()
                .sessionId(session.getId())
                .reviewTaskId(session.getReviewTaskId())
                .questionSnapshotAvailable(session.getQuestionSnapshotJson() != null)
                .materialId(session.getMaterialId())
                .questionSetId(session.getQuestionSetId())
                .questionIds(readQuestionIds(session))
                .sessionName(session.getSessionName())
                .generationMode(GenerationModes.normalize(session.getGenerationMode()))
                .totalQuestions(session.getTotalQuestions())
                .correctCount(session.getCorrectCount())
                .totalScore(session.getTotalScore())
                .obtainedScore(session.getObtainedScore())
                .accuracyRate(session.getAccuracyRate())
                .sessionStatus(session.getSessionStatus())
                .startTime(session.getStartTime())
                .submitTime(session.getSubmitTime())
                .answers(answerVOS)
                .build();
    }

    /**
     * 为练习详情构建判分说明。
     *
     * @param session 练习会话
     * @param question 题目实体
     * @param answer 用户答案记录，未提交时可能为 null
     * @return 判分结果
     */
    private AnswerReview buildReviewForDetail(PracticeSession session, QuestionItem question, PracticeAnswer answer) {
        if (answer == null) {
            return buildPendingDetailReview(question);
        }
        if (isShortAnswer(question.getQuestionType())) {
            return buildStoredShortAnswerReview(PracticeQuestions.recordedScore(session, answer), answer);
        }
        boolean correct = answer.getIsCorrect() != null && answer.getIsCorrect() == 1;
        return new AnswerReview(
                correct,
                answer.getObtainedScore() == null ? 0 : answer.getObtainedScore(),
                REVIEW_MODE_RULE,
                correct ? "规则判定：答案匹配" : "规则判定：答案不匹配",
                correct ? "系统已根据标准答案完成判定。" : "系统已根据标准答案完成判定，当前答案未命中参考答案。"
        );
    }

    /**
     * 构建未提交时的默认判分展示。
     *
     * @param question 题目实体
     * @return 待提交状态的判分结果
     */
    private AnswerReview buildPendingDetailReview(QuestionItem question) {
        if (isShortAnswer(question.getQuestionType())) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_AI,
                    "AI 判分：待提交",
                    "提交后将调用 AI 完成简答题判分。"
            );
        }
        return new AnswerReview(
                false,
                0,
                REVIEW_MODE_RULE,
                "规则判定：待提交",
                "提交后将根据标准答案完成判定。"
        );
    }

    /**
     * 根据数据库中保存的简答题答案记录构建展示用判分结果。
     *
     * @param fullScore 本次作答记录的满分，旧多题卷可能无法还原
     * @param answer 用户答案记录
     * @return 判分结果
     */
    private AnswerReview buildStoredShortAnswerReview(Integer fullScore, PracticeAnswer answer) {
        String mode = StringUtils.hasText(answer.getReviewMode()) ? answer.getReviewMode() : REVIEW_MODE_RULE;
        if (REVIEW_MODE_AI_PENDING.equalsIgnoreCase(mode)) {
            return new AnswerReview(
                    false,
                    0,
                    REVIEW_MODE_AI_PENDING,
                    "AI 评分中",
                    StringUtils.hasText(answer.getReviewComment())
                            ? answer.getReviewComment()
                            : "客观题已完成判分，简答题正在由 AI 评分，请稍后刷新查看。"
            );
        }

        int score = answer.getObtainedScore() == null ? 0 : answer.getObtainedScore();
        boolean correct = answer.getIsCorrect() != null && answer.getIsCorrect() == 1;
        String labelPrefix = REVIEW_MODE_AI.equalsIgnoreCase(mode) ? "AI 判分：" : "规则评分：";
        String comment = StringUtils.hasText(answer.getReviewComment())
                ? answer.getReviewComment()
                : (REVIEW_MODE_AI.equalsIgnoreCase(mode) ? "AI 已完成本题判分。" : "已按规则完成本题评分。");
        String label = labelPrefix + score + (fullScore == null ? " 分" : "/" + fullScore);
        return new AnswerReview(correct, score, mode, label, comment);
    }

    /**
     * 判断题型是否为简答题。
     *
     * @param questionType 题型编码
     * @return true 表示是简答题
     */
    private boolean isShortAnswer(String questionType) {
        if (!StringUtils.hasText(questionType)) {
            return false;
        }
        return QUESTION_TYPE_SHORT.equalsIgnoreCase(questionType)
                || QUESTION_TYPE_SHORT_ANSWER.equalsIgnoreCase(questionType);
    }

    /**
     * 内部统一判分结果。
     *
     * @param correct 是否正确
     * @param score 得分
     * @param mode 判分模式
     * @param label 判分标签
     * @param comment 判分说明
     */
    private record AnswerReview(
            boolean correct,
            int score,
            String mode,
            String label,
            String comment,
            String modelName
    ) {
        AnswerReview(boolean correct, int score, String mode, String label, String comment) {
            this(correct, score, mode, label, comment, null);
        }
    }

    /**
     * AI 简答题判分返回结果。
     *
     * @param score AI 返回分数
     * @param correct 是否达到正确标准
     * @param comment AI 评语
     */
    private record ShortAnswerAiReviewPayload(
            Integer score,
            Boolean correct,
            String comment
    ) {
    }

    /**
     * 候选资料片段排序对象。
     *
     * @param segment 资料片段
     * @param score 排序分数
     * @param originalIndex 原始位置，用于分数相同时保持稳定排序
     */
    private record RankedPracticeSource(
            RetrievedSegmentVO segment,
            double score,
            int originalIndex
    ) {
    }
}
