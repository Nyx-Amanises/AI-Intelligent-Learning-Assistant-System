package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.PracticeGradingRules.AI_PENDING;
import static com.aiassistant.learning.service.impl.PracticeGradingRules.fullScore;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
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
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.practice.PracticeDraftVO;
import com.aiassistant.learning.vo.practice.PracticeReviewStatusVO;
import com.aiassistant.learning.vo.practice.PracticeSessionPageVO;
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

/** 练习会话与交卷事务。异步评分先在事务外完成评阅，再持锁核对任务并写回。 */
@Service
public class PracticeServiceImpl implements PracticeService {

    private static final String SESSION_STATUS_IN_PROGRESS = "IN_PROGRESS";
    private static final String SESSION_STATUS_SUBMITTED = "SUBMITTED";

    private final PracticeSessionMapper practiceSessionMapper;
    private final PracticeAnswerMapper practiceAnswerMapper;
    private final QuestionSetMapper questionSetMapper;
    private final QuestionItemMapper questionItemMapper;
    private final ShortAnswerGrader shortAnswerGrader;
    private final PracticeDetailAssembler details;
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
        this.shortAnswerGrader = new ShortAnswerGrader(
                aiConfigService, aiChatService, new PracticeEvidence(retrievalService), objectMapper);
        this.details = new PracticeDetailAssembler(objectMapper);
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
        List<Long> questionIds = requestedIds == null ? null : questions.stream().map(QuestionItem::getId).toList();
        session.setQuestionIdsJson(questionIds == null ? null : writeQuestionIds(questionIds));
        session.setQuestionSnapshotJson(PracticeQuestions.snapshot(questions));
        session.setMaterialId(questionSet.getMaterialId());
        String suffix = requestedIds == null ? " - 练习" : " - 专项复习";
        String title = questionSet.getTitle() == null ? "练习题集" : questionSet.getTitle();
        session.setSessionName(title.substring(0, Math.min(title.length(), 200 - suffix.length())) + suffix);
        session.setStartTime(LocalDateTime.now());
        session.setTotalQuestions(questions.size());
        session.setCorrectCount(0);
        session.setTotalScore(questions.stream().mapToInt(question -> fullScore(question.getScore())).sum());
        session.setObtainedScore(0);
        session.setAccuracyRate(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        session.setSessionStatus(SESSION_STATUS_IN_PROGRESS);
        practiceSessionMapper.insert(session);

        return details.assemble(session, questionIds, questions, List.of(), null);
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

        List<Long> questionIds = readQuestionIds(session);
        List<QuestionItem> questions = listSessionQuestions(session, questionIds);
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
            var grade = PracticeGradingRules.onSubmission(question, userAnswer);
            if (grade.correct()) correctCount++;
            obtainedScore += grade.score();
            needsReview |= grade.pending();

            PracticeAnswer answer = new PracticeAnswer();
            answer.setSessionId(session.getId());
            answer.setQuestionId(question.getId());
            answer.setScoreSnapshot(fullScore(question.getScore()));
            answer.setQuestionTypeSnapshot(question.getQuestionType());
            answer.setKnowledgePointSnapshot(question.getKnowledgePoint());
            answer.setUserAnswer(userAnswer);
            grade.applyTo(answer);
            answer.setAnswerTime(LocalDateTime.now());
            practiceAnswerMapper.insert(answer);
        }

        session.setSubmitTime(LocalDateTime.now());
        session.setDurationSeconds((int) ChronoUnit.SECONDS.between(session.getStartTime(), session.getSubmitTime()));
        session.setCorrectCount(correctCount);
        session.setTotalQuestions(questions.size());
        session.setTotalScore(questions.stream().mapToInt(question -> fullScore(question.getScore())).sum());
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
        return details.assemble(session, questionIds, questions, answers, null);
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
                .map(item -> details.historyItem(item, readQuestionIds(item), pending.get(item.getId())))
                .toList();

        return PageVO.<PracticeSessionPageVO>builder()
                .current(page.getCurrent())
                .size(page.getSize())
                .total(page.getTotal())
                .pages(page.getPages())
                .records(records)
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

        List<Long> questionIds = readQuestionIds(session);
        List<QuestionItem> questions = listSessionQuestions(session, questionIds);
        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .select(PracticeAnswer.class, field -> true)
                .eq(PracticeAnswer::getSessionId, sessionId)
                .orderByAsc(PracticeAnswer::getId));
        PendingReview pending = null;
        if (answers.stream().anyMatch(answer -> AI_PENDING.equalsIgnoreCase(answer.getReviewMode()))) {
            pending = practiceSessionMapper.selectPendingReviews(userId, List.of(sessionId))
                    .stream().findFirst().orElse(null);
        }
        return details.assemble(session, questionIds, questions, answers, pending);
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

        List<QuestionItem> questions = listSessionQuestions(session, readQuestionIds(session));
        Map<Long, QuestionItem> questionMap = questions.stream()
                .collect(Collectors.toMap(QuestionItem::getId, Function.identity()));

        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .eq(PracticeAnswer::getSessionId, sessionId)
                .orderByAsc(PracticeAnswer::getId));

        if (answers.stream().noneMatch(answer -> AI_PENDING.equalsIgnoreCase(answer.getReviewMode()))) {
            return List.of();
        }
        if (session.getQuestionSnapshotJson() == null) {
            validateLegacyReviewScope(session, questionMap, answers);
        }

        // 阶段一：逐题调用模型，只在内存里累积评分结果。
        List<PracticeAnswer> reviewedAnswers = new ArrayList<>();
        Set<String> reviewModels = new LinkedHashSet<>();
        for (PracticeAnswer answer : answers) {
            if (!AI_PENDING.equalsIgnoreCase(answer.getReviewMode())) {
                continue;
            }
            QuestionItem question = questionMap.get(answer.getQuestionId());
            if (question == null || !PracticeGradingRules.isShortAnswer(question.getQuestionType())) {
                throw new BusinessException("待评分题目已不可用");
            }
            Integer recorded = PracticeQuestions.recordedScore(session, answer);
            var review = shortAnswerGrader.grade(
                    session.getUserId(), session.getMaterialId(), question, answer.getUserAnswer(),
                    fullScore(recorded != null ? recorded : question.getScore()));
            review.grade().applyTo(answer);
            if (review.sourceSegmentsJson() != null) {
                answer.setSourceSegmentsJson(review.sourceSegmentsJson());
            }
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
                        .eq(PracticeAnswer::getReviewMode, AI_PENDING));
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
            int score = fullScore(answer.getScoreSnapshot() != null ? answer.getScoreSnapshot() : question.getScore());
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
                .eq(PracticeAnswer::getReviewMode, AI_PENDING)) > 0;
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

    private List<QuestionItem> listSessionQuestions(PracticeSession session, List<Long> questionIds) {
        List<QuestionItem> items = session.getQuestionSnapshotJson() == null
                ? listQuestionItems(session.getQuestionSetId()) : PracticeQuestions.read(session);
        return selectQuestions(items, questionIds);
    }

    private String writeQuestionIds(List<Long> questionIds) {
        try {
            return objectMapper.writeValueAsString(questionIds);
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
}
