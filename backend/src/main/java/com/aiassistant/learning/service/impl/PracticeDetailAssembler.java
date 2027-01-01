package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.mapper.PracticeSessionMapper.PendingReview;
import com.aiassistant.learning.vo.practice.PracticeAnswerVO;
import com.aiassistant.learning.vo.practice.PracticeDetailVO;
import com.aiassistant.learning.vo.practice.PracticeSessionPageVO;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.util.StringUtils;

/** 用练习及答案快照组装展示数据。缺少历史评分依据时返回空列表，详情查询不做实时检索。 */
final class PracticeDetailAssembler {
    private final ObjectMapper objectMapper;

    PracticeDetailAssembler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    PracticeSessionPageVO historyItem(PracticeSession item, List<Long> questionIds, PendingReview review) {
        return PracticeSessionPageVO.builder()
                .id(item.getId())
                .questionSetId(item.getQuestionSetId())
                .questionIds(questionIds)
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

    PracticeDetailVO assemble(
            PracticeSession session,
            List<Long> questionIds,
            List<QuestionItem> questions,
            List<PracticeAnswer> answers,
            PendingReview pending
    ) {
        Map<Long, PracticeAnswer> answerMap = answers.stream()
                .collect(Collectors.toMap(PracticeAnswer::getQuestionId, Function.identity(), (left, right) -> right));

        List<PracticeAnswerVO> items = questions.stream()
                .map(question -> answerItem(session, question, answerMap.get(question.getId())))
                .toList();

        return PracticeDetailVO.builder()
                .sessionId(session.getId())
                .reviewTaskId(pending == null ? session.getReviewTaskId() : pending.taskId())
                .reviewTaskStatus(pending == null ? null : pending.taskStatus())
                .reviewRetryable(pending != null && pending.retryable())
                .questionSnapshotAvailable(session.getQuestionSnapshotJson() != null)
                .materialId(session.getMaterialId())
                .questionSetId(session.getQuestionSetId())
                .questionIds(questionIds)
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
                .answers(items)
                .build();
    }

    private PracticeAnswerVO answerItem(PracticeSession session, QuestionItem question, PracticeAnswer answer) {
        DisplayReview review = reviewForDetail(session, question, answer);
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
    }

    private DisplayReview reviewForDetail(PracticeSession session, QuestionItem question, PracticeAnswer answer) {
        boolean shortAnswer = PracticeGradingRules.isShortAnswer(question.getQuestionType());
        if (answer == null) {
            return shortAnswer
                    ? new DisplayReview(0, PracticeGradingRules.AI, "AI 判分：待提交", "提交后将调用 AI 完成简答题判分。")
                    : new DisplayReview(0, PracticeGradingRules.RULE, "规则判定：待提交", "提交后将根据标准答案完成判定。");
        }
        int score = answer.getObtainedScore() == null ? 0 : answer.getObtainedScore();
        if (!shortAnswer) {
            boolean correct = Integer.valueOf(1).equals(answer.getIsCorrect());
            return new DisplayReview(score, PracticeGradingRules.RULE,
                    correct ? "规则判定：答案匹配" : "规则判定：答案不匹配",
                    PracticeGradingRules.objectiveComment(correct));
        }
        String mode = StringUtils.hasText(answer.getReviewMode()) ? answer.getReviewMode() : PracticeGradingRules.RULE;
        if (PracticeGradingRules.AI_PENDING.equalsIgnoreCase(mode)) {
            return new DisplayReview(0, PracticeGradingRules.AI_PENDING, "AI 评分中",
                    StringUtils.hasText(answer.getReviewComment())
                            ? answer.getReviewComment() : PracticeGradingRules.PENDING_COMMENT);
        }
        // 旧多题卷缺少单题满分时，只展示实际得分。
        Integer fullScore = PracticeQuestions.recordedScore(session, answer);
        boolean ai = PracticeGradingRules.AI.equalsIgnoreCase(mode);
        String label = (ai ? "AI 判分：" : "规则评分：") + score + (fullScore == null ? " 分" : "/" + fullScore);
        String comment = StringUtils.hasText(answer.getReviewComment())
                ? answer.getReviewComment()
                : (ai ? "AI 已完成本题判分。" : "已按规则完成本题评分。");
        return new DisplayReview(score, mode, label, comment);
    }

    private record DisplayReview(int score, String mode, String label, String comment) {}
}
