package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.MultipleChoiceAnswers;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.QuestionItem;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 交卷时的即时判分和模型不可用时的兜底规则。这里不访问外部服务。 */
final class PracticeGradingRules {
    static final String RULE = "RULE";
    static final String AI = "AI";
    static final String AI_PENDING = "AI_PENDING";
    static final String PENDING_COMMENT = "客观题已完成判分，简答题正在由 AI 评分，请稍后刷新查看。";

    private PracticeGradingRules() {
    }

    record Grade(boolean correct, int score, String mode, String comment) {
        boolean pending() {
            return AI_PENDING.equals(mode);
        }

        /** 待评阅的答案暂时不得分，也不计入错题。 */
        void applyTo(PracticeAnswer answer) {
            answer.setIsCorrect(correct ? 1 : 0);
            answer.setObtainedScore(score);
            answer.setReviewMode(mode);
            answer.setReviewComment(comment);
            answer.setMarkedWrong(pending() || correct ? 0 : 1);
        }
    }

    static boolean isShortAnswer(String type) {
        return "SHORT".equalsIgnoreCase(type) || "SHORT_ANSWER".equalsIgnoreCase(type);
    }

    static int fullScore(Integer score) {
        return score == null || score <= 0 ? 1 : score;
    }

    static int passingScore(int fullScore) {
        return Math.max(1, Math.round(fullScore * 0.6f));
    }

    static Grade onSubmission(QuestionItem question, String userAnswer) {
        if (isShortAnswer(question.getQuestionType())) {
            return StringUtils.hasText(userAnswer)
                    ? new Grade(false, 0, AI_PENDING, PENDING_COMMENT)
                    : new Grade(false, 0, AI, "未作答，AI 无法完成评分。");
        }
        boolean correct = isCorrect(question, userAnswer);
        return new Grade(correct, correct ? fullScore(question.getScore()) : 0, RULE, objectiveComment(correct));
    }

    static String objectiveComment(boolean correct) {
        return correct ? "系统已根据标准答案完成判定。" : "系统已根据标准答案完成判定，当前答案未命中参考答案。";
    }

    private static boolean isCorrect(QuestionItem question, String userAnswer) {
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

    /** 综合字符覆盖度、长度比例和关键词覆盖度，对只摘录了片段的答案限制得分。 */
    static Grade fallback(String userAnswer, String referenceAnswer, int fullScore, String prefixComment) {
        String normalizedUser = PracticeAnswerText.normalizeText(userAnswer);
        String normalizedReference = PracticeAnswerText.normalizeText(referenceAnswer);
        if (!StringUtils.hasText(normalizedUser) || !StringUtils.hasText(normalizedReference)) {
            return new Grade(false, 0, RULE, prefixComment + " 答案文本过短或缺少有效内容。");
        }
        if (normalizedUser.equals(normalizedReference)) {
            return new Grade(true, fullScore, RULE, prefixComment + " 答案与参考答案高度一致。");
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

        int passingScore = passingScore(fullScore);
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
        return new Grade(awardedScore >= passingScore, awardedScore, RULE, prefixComment + " " + feedback);
    }

    private static double calculateCoverage(String reference, String userAnswer) {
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

    private static double calculateLengthRatio(String reference, String userAnswer) {
        if (!StringUtils.hasText(reference) || !StringUtils.hasText(userAnswer)) {
            return 0;
        }
        int longer = Math.max(reference.length(), userAnswer.length());
        int shorter = Math.min(reference.length(), userAnswer.length());
        return longer == 0 ? 0 : shorter * 1.0 / longer;
    }

    private static double calculateKeywordCoverage(String referenceAnswer, String userAnswer) {
        Set<String> keywords = PracticeAnswerText.extractKeywords(referenceAnswer);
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
}
