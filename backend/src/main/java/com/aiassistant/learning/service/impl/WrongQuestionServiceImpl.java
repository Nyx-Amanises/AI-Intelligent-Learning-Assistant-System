package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.KnowledgePointLabels;
import com.aiassistant.learning.dto.practice.PracticeStartRequest;
import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.WrongQuestionMapper;
import com.aiassistant.learning.mapper.WrongQuestionMapper.Filter;
import com.aiassistant.learning.mapper.WrongQuestionMapper.RawPoint;
import com.aiassistant.learning.service.PracticeService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionKnowledgePointVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 错题本业务实现类。
 *
 * <p>先按用户和筛选条件查当前页答案编号，再批量还原本页题面。
 * 计数、分页和详情使用同一份数据库快照，避免翻页时遇到并发移除造成空缺。</p>
 */
@Service
public class WrongQuestionServiceImpl implements WrongQuestionService {

    /**
     * 只统计已提交的练习，避免进行中的练习被提前加入错题本。
     */
    private static final String SESSION_STATUS_SUBMITTED = "SUBMITTED";
    private static final String UNLABELED_KNOWLEDGE_POINT = "未标注知识点";

    private final PracticeAnswerMapper practiceAnswerMapper;
    private final PracticeSessionMapper practiceSessionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final QuestionSetMapper questionSetMapper;
    private final StudyMaterialService studyMaterialService;
    private final PracticeService practiceService;
    private final WrongQuestionMapper wrongQuestionMapper;

    public WrongQuestionServiceImpl(
            PracticeAnswerMapper practiceAnswerMapper,
            PracticeSessionMapper practiceSessionMapper,
            QuestionItemMapper questionItemMapper,
            QuestionSetMapper questionSetMapper,
            StudyMaterialService studyMaterialService,
            PracticeService practiceService,
            WrongQuestionMapper wrongQuestionMapper
    ) {
        this.practiceAnswerMapper = practiceAnswerMapper;
        this.practiceSessionMapper = practiceSessionMapper;
        this.questionItemMapper = questionItemMapper;
        this.questionSetMapper = questionSetMapper;
        this.studyMaterialService = studyMaterialService;
        this.practiceService = practiceService;
        this.wrongQuestionMapper = wrongQuestionMapper;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageVO<WrongQuestionVO> pageWrongQuestions(Long userId, WrongQuestionPageQuery query) {
        return queryBook(userId, query, false).page();
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Analysis analyzeWrongQuestions(Long userId, WrongQuestionPageQuery query) {
        return queryBook(userId, query, true);
    }

    @Override
    public List<WrongQuestionKnowledgePointVO> listKnowledgePoints(Long userId, Long materialId, String questionType) {
        Filter filter = new Filter(userId, materialId, normalizeQuestionType(questionType), null, null);
        return countKnowledgePoints(wrongQuestionMapper.countPoints(filter));
    }

    private Analysis queryBook(Long userId, WrongQuestionPageQuery query, boolean analyze) {
        String keyword = StringUtils.hasText(query.getKeyword()) ? query.getKeyword().trim().toLowerCase(Locale.ROOT) : null;
        Filter filter = new Filter(userId, query.getMaterialId(), normalizeQuestionType(query.getQuestionType()), keyword, null);

        // 只有筛选完整标签或分析全量分布时才查原始标签。一个原始串可拆出多项，
        // 总记录数必须累加拆分前的组计数，不能累加拆分后的各个标签频次。
        boolean byPoint = StringUtils.hasText(query.getKnowledgePoint());
        List<RawPoint> groups = analyze || byPoint ? wrongQuestionMapper.countPoints(filter) : List.of();
        if (byPoint) {
            String point = query.getKnowledgePoint().trim();
            groups = groups.stream().filter(group -> labels(group.rawPoint()).contains(point)).toList();
            filter = filter.withRawPoints(groups.stream().map(RawPoint::rawPoint).toList());
        }
        long total = analyze || byPoint
                ? groups.stream().mapToLong(RawPoint::wrongCount).sum()
                : wrongQuestionMapper.count(filter);

        long current = query.getCurrent();
        long size = query.getSize();
        long pages = total == 0 ? 0 : 1 + (total - 1) / size;
        // 先判断页码范围，避免极大页码计算偏移量溢出。
        List<WrongQuestionVO> records = current > pages ? List.of() : loadPage(userId,
                wrongQuestionMapper.selectPageIds(filter, size, (current - 1) * size));
        var page = PageVO.<WrongQuestionVO>builder()
                .current(current).size(size).total(total).pages(pages).records(records).build();
        // 未标注只用于错题本筛选，不能作为生成练习的知识点。
        List<WrongQuestionKnowledgePointVO> points = analyze ? countKnowledgePoints(groups).stream()
                .filter(point -> !UNLABELED_KNOWLEDGE_POINT.equals(point.knowledgePoint()))
                .toList() : List.of();
        return new Analysis(page, points);
    }

    private List<WrongQuestionKnowledgePointVO> countKnowledgePoints(List<RawPoint> groups) {
        Map<String, Long> counts = new TreeMap<>();
        for (RawPoint group : groups) {
            for (String label : labels(group.rawPoint())) {
                counts.merge(label, group.wrongCount(), Long::sum);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new WrongQuestionKnowledgePointVO(entry.getKey(), entry.getValue()))
                .toList();
    }

    private List<String> labels(String raw) {
        List<String> labels = KnowledgePointLabels.split(raw);
        return labels.isEmpty() ? List.of(UNLABELED_KNOWLEDGE_POINT) : labels;
    }

    /** 只读取当前页答案及其所属会话；IN 查询的返回顺序由最初的分页 ID 还原。 */
    private List<WrongQuestionVO> loadPage(Long userId, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .in(PracticeAnswer::getId, ids)
                .eq(PracticeAnswer::getMarkedWrong, 1));
        if (answers.isEmpty()) return List.of();

        Set<Long> sessionIds = answers.stream().map(PracticeAnswer::getSessionId).collect(Collectors.toSet());
        List<PracticeSession> sessions = practiceSessionMapper.selectList(new LambdaQueryWrapper<PracticeSession>()
                .select(PracticeSession::getId, PracticeSession::getMaterialId, PracticeSession::getQuestionSetId,
                        PracticeSession::getSessionName, PracticeSession::getGenerationMode,
                        PracticeSession::getTotalQuestions, PracticeSession::getTotalScore)
                .in(PracticeSession::getId, sessionIds)
                .eq(PracticeSession::getUserId, userId)
                .eq(PracticeSession::getSessionStatus, SESSION_STATUS_SUBMITTED));
        if (sessions.isEmpty()) return List.of();
        Map<Long, PracticeSession> sessionMap = sessions.stream()
                .collect(Collectors.toMap(PracticeSession::getId, Function.identity()));
        Map<Long, PracticeAnswer> answerMap = answers.stream()
                .collect(Collectors.toMap(PracticeAnswer::getId, Function.identity()));
        RelatedData relatedData = loadRelatedData(userId, sessions, answers);
        return ids.stream()
                .map(answerMap::get)
                .filter(Objects::nonNull)
                .map(answer -> toWrongQuestionVO(answer, sessionMap.get(answer.getSessionId()), relatedData))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * 查询单道错题详情。
     *
     * @param userId 当前登录用户 ID
     * @param answerId 练习答案记录 ID
     * @return 错题详情
     */
    @Override
    public WrongQuestionVO getWrongQuestion(Long userId, Long answerId) {
        OwnedWrongAnswer owned = getOwnedWrongAnswer(userId, answerId);
        PracticeAnswer answer = owned.answer();
        PracticeSession session = owned.session();
        RelatedData relatedData = loadRelatedData(userId, List.of(session), List.of(answer));
        WrongQuestionVO vo = toWrongQuestionVO(answer, session, relatedData);
        if (vo == null) {
            throw new BusinessException(404, "错题不存在");
        }
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PracticeDetailVO redoWrongQuestion(Long userId, Long answerId) {
        OwnedWrongAnswer owned = getOwnedWrongAnswer(userId, answerId);
        if (owned.answer().getQuestionId() == null || owned.session().getQuestionSetId() == null) {
            throw new BusinessException(404, "错题对应的题目或题集已不存在");
        }
        PracticeStartRequest request = new PracticeStartRequest();
        request.setQuestionSetId(owned.session().getQuestionSetId());
        request.setQuestionIds(List.of(owned.answer().getQuestionId()));
        return practiceService.startPractice(userId, request);
    }

    /**
     * 将错题移出错题本。
     *
     * <p>只修改 markedWrong 标记，不删除原始练习答案记录。</p>
     *
     * @param userId 当前登录用户 ID
     * @param answerId 练习答案记录 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeFromWrongBook(Long userId, Long answerId) {
        PracticeAnswer answer = getOwnedWrongAnswer(userId, answerId).answer();
        answer.setMarkedWrong(0);
        practiceAnswerMapper.updateById(answer);
    }

    /**
     * 查询并校验当前用户拥有的错题答案。
     *
     * @param userId 当前登录用户 ID
     * @param answerId 练习答案记录 ID
     * @return 练习答案记录
     */
    private OwnedWrongAnswer getOwnedWrongAnswer(Long userId, Long answerId) {
        PracticeAnswer answer = practiceAnswerMapper.selectById(answerId);
        if (answer == null || answer.getMarkedWrong() == null || answer.getMarkedWrong() != 1) {
            throw new BusinessException(404, "错题不存在");
        }
        PracticeSession session = practiceSessionMapper.selectOne(new LambdaQueryWrapper<PracticeSession>()
                .eq(PracticeSession::getId, answer.getSessionId())
                .eq(PracticeSession::getUserId, userId)
                .last("limit 1"));
        if (session == null || !SESSION_STATUS_SUBMITTED.equals(session.getSessionStatus())) {
            throw new BusinessException(404, "错题不存在");
        }
        return new OwnedWrongAnswer(answer, session);
    }

    private record OwnedWrongAnswer(PracticeAnswer answer, PracticeSession session) {
    }

    /**
     * 批量加载错题展示需要的关联数据。
     *
     * <p>错题展示需要题目内容、题集标题和资料标题。这里先收集 ID 再批量查询，
     * 比循环一条条查数据库更高效。</p>
     *
     * @param sessions 练习会话列表
     * @param answers 错题答案列表
     * @return 关联数据集合
     */
    private RelatedData loadRelatedData(Long userId, List<PracticeSession> sessions, List<PracticeAnswer> answers) {
        Set<Long> sessionIds = answers.stream().map(PracticeAnswer::getSessionId).collect(Collectors.toSet());
        Map<Long, Map<Long, QuestionItem>> snapshots = practiceSessionMapper.selectQuestionSnapshots(userId, sessionIds)
                .stream().collect(Collectors.toMap(PracticeSession::getId, session -> PracticeQuestions.read(session)
                        .stream().collect(Collectors.toMap(QuestionItem::getId, Function.identity()))));
        Set<Long> questionIds = answers.stream()
                .filter(answer -> !snapshots.containsKey(answer.getSessionId()))
                .map(PracticeAnswer::getQuestionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> questionSetIds = sessions.stream()
                .map(PracticeSession::getQuestionSetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> materialIds = sessions.stream()
                .map(PracticeSession::getMaterialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, QuestionItem> questionMap = questionIds.isEmpty()
                ? Map.of()
                : questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                        .in(QuestionItem::getId, questionIds))
                .stream()
                .collect(Collectors.toMap(QuestionItem::getId, Function.identity()));
        Map<Long, QuestionSet> questionSetMap = questionSetIds.isEmpty()
                ? Map.of()
                : questionSetMapper.selectList(new LambdaQueryWrapper<QuestionSet>()
                        .select(QuestionSet::getId, QuestionSet::getTitle)
                        .eq(QuestionSet::getUserId, userId)
                        .in(QuestionSet::getId, questionSetIds))
                .stream()
                .collect(Collectors.toMap(QuestionSet::getId, Function.identity()));
        Map<Long, StudyMaterial> materialMap = materialIds.isEmpty()
                ? Map.of()
                : studyMaterialService.list(new LambdaQueryWrapper<StudyMaterial>()
                        .select(StudyMaterial::getId, StudyMaterial::getTitle)
                        .eq(StudyMaterial::getUserId, userId)
                        .in(StudyMaterial::getId, materialIds)).stream()
                .collect(Collectors.toMap(StudyMaterial::getId, Function.identity()));

        return new RelatedData(questionMap, questionSetMap, materialMap, snapshots);
    }

    /**
     * 把练习答案转换成错题本返回对象。
     *
     * @param answer 练习答案记录
     * @param session 所属练习会话
     * @param relatedData 批量加载好的关联数据
     * @return 错题展示对象；必要关联数据不存在时返回 null
     */
    private WrongQuestionVO toWrongQuestionVO(PracticeAnswer answer, PracticeSession session, RelatedData relatedData) {
        if (answer == null || session == null) {
            return null;
        }
        QuestionItem question = relatedData.snapshots().getOrDefault(session.getId(), relatedData.questionMap())
                .get(answer.getQuestionId());
        if (question == null) {
            return null;
        }
        QuestionSet questionSet = relatedData.questionSetMap().get(session.getQuestionSetId());
        StudyMaterial material = session.getMaterialId() == null ? null : relatedData.materialMap().get(session.getMaterialId());
        return WrongQuestionVO.builder()
                .answerId(answer.getId())
                .sessionId(session.getId())
                .questionId(question.getId())
                .questionSetId(session.getQuestionSetId())
                .materialId(session.getMaterialId())
                .materialTitle(material == null ? null : material.getTitle())
                .questionSetTitle(questionSet == null ? null : questionSet.getTitle())
                .sessionName(session.getSessionName())
                .generationMode(GenerationModes.normalize(session.getGenerationMode()))
                .questionType(question.getQuestionType())
                .stemText(question.getStemText())
                .optionA(question.getOptionA())
                .optionB(question.getOptionB())
                .optionC(question.getOptionC())
                .optionD(question.getOptionD())
                .correctAnswer(question.getCorrectAnswer())
                .userAnswer(answer.getUserAnswer())
                .isCorrect(answer.getIsCorrect())
                .obtainedScore(answer.getObtainedScore())
                .fullScore(PracticeQuestions.recordedScore(session, answer))
                .reviewMode(answer.getReviewMode())
                .reviewComment(answer.getReviewComment())
                .answerAnalysis(question.getAnswerAnalysis())
                .knowledgePoint(question.getKnowledgePoint())
                .difficultyLevel(question.getDifficultyLevel())
                .answerTime(answer.getAnswerTime())
                .createdAt(answer.getCreatedAt())
                .build();
    }

    private String normalizeQuestionType(String type) {
        if (!StringUtils.hasText(type)) return null;
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "MULTI" -> "MULTIPLE";
            case "SHORT" -> "SHORT_ANSWER";
            default -> normalized;
        };
    }

    /**
     * 错题展示所需的关联数据。
     *
     * @param questionMap key 为题目 ID
     * @param questionSetMap key 为题集 ID
     * @param materialMap key 为资料 ID
     */
    private record RelatedData(
            Map<Long, QuestionItem> questionMap,
            Map<Long, QuestionSet> questionSetMap,
            Map<Long, StudyMaterial> materialMap,
            Map<Long, Map<Long, QuestionItem>> snapshots
    ) {
    }
}
