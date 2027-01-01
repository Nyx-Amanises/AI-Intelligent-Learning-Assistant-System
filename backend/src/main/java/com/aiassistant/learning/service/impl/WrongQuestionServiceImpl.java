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
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.PracticeService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionKnowledgePointVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 错题本业务实现类。
 *
 * <p>错题本的核心思路是：先找到当前用户已提交的练习会话，
 * 再从这些会话的答案中筛选 markedWrong = 1 的记录，
 * 最后补充题目、题集和资料标题等展示信息。</p>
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

    /**
     * 构造方法注入依赖。
     *
     * @param practiceAnswerMapper 练习答案 Mapper
     * @param practiceSessionMapper 练习会话 Mapper
     * @param questionItemMapper 题目 Mapper
     * @param questionSetMapper 题集 Mapper
     * @param studyMaterialService 学习资料服务，用于读取资料标题
     */
    public WrongQuestionServiceImpl(
            PracticeAnswerMapper practiceAnswerMapper,
            PracticeSessionMapper practiceSessionMapper,
            QuestionItemMapper questionItemMapper,
            QuestionSetMapper questionSetMapper,
            StudyMaterialService studyMaterialService,
            PracticeService practiceService
    ) {
        this.practiceAnswerMapper = practiceAnswerMapper;
        this.practiceSessionMapper = practiceSessionMapper;
        this.questionItemMapper = questionItemMapper;
        this.questionSetMapper = questionSetMapper;
        this.studyMaterialService = studyMaterialService;
        this.practiceService = practiceService;
    }

    /**
     * 分页查询错题本。
     *
     * <p>这里先按用户和资料筛选练习会话，再查这些会话下标记为错题的答案。
     * 因为还需要按题型和关键词过滤拼装后的展示字段，所以最终分页在内存中完成。</p>
     *
     * @param userId 当前登录用户 ID
     * @param query 分页和筛选条件
     * @return 错题分页结果
     */
    @Override
    public PageVO<WrongQuestionVO> pageWrongQuestions(Long userId, WrongQuestionPageQuery query) {
        return page(filterWrongQuestions(userId, query), query);
    }

    @Override
    public Analysis analyzeWrongQuestions(Long userId, WrongQuestionPageQuery query) {
        List<WrongQuestionVO> filtered = filterWrongQuestions(userId, query);
        // “未标注知识点”只用于错题本筛选，不能作为生成练习的知识点。
        var points = countKnowledgePoints(filtered).stream()
                .filter(point -> !UNLABELED_KNOWLEDGE_POINT.equals(point.knowledgePoint()))
                .toList();
        return new Analysis(page(filtered, query), points);
    }

    private List<WrongQuestionVO> filterWrongQuestions(Long userId, WrongQuestionPageQuery query) {
        return listVisibleWrongQuestions(userId, query.getMaterialId(), query.getQuestionType())
                .stream()
                .filter(item -> matchesKnowledgePoint(item, query.getKnowledgePoint()))
                .filter(item -> matchesKeyword(item, query.getKeyword()))
                .toList();
    }

    private PageVO<WrongQuestionVO> page(List<WrongQuestionVO> filtered, WrongQuestionPageQuery query) {
        long total = filtered.size();
        long current = query.getCurrent();
        long size = query.getSize();
        int fromIndex = (int) Math.min(total, Math.max(0, (current - 1) * size));
        int toIndex = (int) Math.min(total, fromIndex + size);
        return PageVO.<WrongQuestionVO>builder()
                .current(current)
                .size(size)
                .total(total)
                .pages(total == 0 ? 0L : (long) Math.ceil((double) total / size))
                .records(filtered.subList(fromIndex, toIndex))
                .build();
    }

    @Override
    public List<WrongQuestionKnowledgePointVO> listKnowledgePoints(Long userId, Long materialId, String questionType) {
        return countKnowledgePoints(listVisibleWrongQuestions(userId, materialId, questionType));
    }

    private List<WrongQuestionKnowledgePointVO> countKnowledgePoints(List<WrongQuestionVO> questions) {
        Map<String, Long> counts = new TreeMap<>();
        for (WrongQuestionVO item : questions) {
            for (String label : knowledgePointLabels(item)) {
                counts.merge(label, 1L, Long::sum);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new WrongQuestionKnowledgePointVO(entry.getKey(), entry.getValue()))
                .toList();
    }

    /** 分页和候选共享用户、资料、错题状态与题型口径。 */
    private List<WrongQuestionVO> listVisibleWrongQuestions(Long userId, Long materialId, String questionType) {
        List<PracticeSession> sessions = practiceSessionMapper.selectList(new LambdaQueryWrapper<PracticeSession>()
                .eq(PracticeSession::getUserId, userId)
                .eq(PracticeSession::getSessionStatus, SESSION_STATUS_SUBMITTED)
                .eq(materialId != null, PracticeSession::getMaterialId, materialId)
                .orderByDesc(PracticeSession::getSubmitTime));
        if (sessions.isEmpty()) {
            return List.of();
        }

        Map<Long, PracticeSession> sessionMap = sessions.stream()
                .collect(Collectors.toMap(PracticeSession::getId, Function.identity()));
        List<PracticeAnswer> answers = practiceAnswerMapper.selectList(new LambdaQueryWrapper<PracticeAnswer>()
                .in(PracticeAnswer::getSessionId, sessionMap.keySet())
                .eq(PracticeAnswer::getMarkedWrong, 1)
                .orderByDesc(PracticeAnswer::getAnswerTime)
                .orderByDesc(PracticeAnswer::getId));
        if (answers.isEmpty()) {
            return List.of();
        }

        RelatedData relatedData = loadRelatedData(userId, sessions, answers);
        return answers.stream()
                .map(answer -> toWrongQuestionVO(answer, sessionMap.get(answer.getSessionId()), relatedData))
                .filter(Objects::nonNull)
                .filter(item -> matchesQuestionType(item, questionType))
                .sorted(Comparator
                        .comparing(WrongQuestionVO::getAnswerTime, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(WrongQuestionVO::getAnswerId, Comparator.reverseOrder()))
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
                        .in(QuestionSet::getId, questionSetIds))
                .stream()
                .collect(Collectors.toMap(QuestionSet::getId, Function.identity()));
        Map<Long, StudyMaterial> materialMap = materialIds.isEmpty()
                ? Map.of()
                : studyMaterialService.listByIds(materialIds).stream()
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

    /**
     * 判断错题是否匹配指定题型。
     *
     * @param item 错题展示对象
     * @param questionType 题型筛选条件
     * @return true 表示匹配
     */
    private boolean matchesQuestionType(WrongQuestionVO item, String questionType) {
        return !StringUtils.hasText(questionType)
                || normalizeQuestionType(questionType).equals(normalizeQuestionType(item.getQuestionType()));
    }

    private String normalizeQuestionType(String type) {
        if (type == null) return "";
        return switch (type.trim().toUpperCase(Locale.ROOT)) {
            case "MULTI" -> "MULTIPLE";
            case "SHORT" -> "SHORT_ANSWER";
            default -> type.trim().toUpperCase(Locale.ROOT);
        };
    }

    private List<String> knowledgePointLabels(WrongQuestionVO item) {
        List<String> labels = KnowledgePointLabels.split(item.getKnowledgePoint());
        return labels.isEmpty() ? List.of(UNLABELED_KNOWLEDGE_POINT) : labels;
    }

    private boolean matchesKnowledgePoint(WrongQuestionVO item, String knowledgePoint) {
        return !StringUtils.hasText(knowledgePoint) || knowledgePointLabels(item).contains(knowledgePoint.trim());
    }

    /**
     * 判断错题是否匹配关键词。
     *
     * <p>关键词会匹配题干、知识点、资料标题、题集标题和练习名称。</p>
     *
     * @param item 错题展示对象
     * @param keyword 关键词
     * @return true 表示匹配
     */
    private boolean matchesKeyword(WrongQuestionVO item, String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return true;
        }
        String normalizedKeyword = keyword.trim().toLowerCase(Locale.ROOT);
        return containsIgnoreCase(item.getStemText(), normalizedKeyword)
                || containsIgnoreCase(item.getKnowledgePoint(), normalizedKeyword)
                || containsIgnoreCase(item.getMaterialTitle(), normalizedKeyword)
                || containsIgnoreCase(item.getQuestionSetTitle(), normalizedKeyword)
                || containsIgnoreCase(item.getSessionName(), normalizedKeyword);
    }

    /**
     * 忽略大小写判断文本是否包含关键词。
     *
     * @param source 原始文本
     * @param normalizedKeyword 已转小写的关键词
     * @return true 表示包含
     */
    private boolean containsIgnoreCase(String source, String normalizedKeyword) {
        return StringUtils.hasText(source) && source.toLowerCase(Locale.ROOT).contains(normalizedKeyword);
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
