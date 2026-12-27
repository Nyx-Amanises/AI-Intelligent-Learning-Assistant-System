package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 练习按开卷时的题目判分和复盘；旧数据没有快照时才参照题库。 */
final class PracticeQuestions {
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

    private PracticeQuestions() {}

    static String snapshot(List<QuestionItem> questions) {
        try {
            return JSON.writeValueAsString(questions);
        } catch (Exception exception) {
            throw new BusinessException("保存练习题目快照失败");
        }
    }

    static List<QuestionItem> read(PracticeSession session) {
        try {
            List<QuestionItem> questions = JSON.readValue(session.getQuestionSnapshotJson(), new TypeReference<>() {});
            Set<Long> ids = new HashSet<>();
            if (questions == null || questions.isEmpty() || questions.stream().anyMatch(q ->
                    q == null || q.getId() == null || !ids.add(q.getId())
                            || !Objects.equals(q.getQuestionSetId(), session.getQuestionSetId()))) {
                throw new IllegalArgumentException();
            }
            return questions;
        } catch (Exception exception) {
            throw new BusinessException("练习题目快照无效，无法还原原题");
        }
    }

    /** 统计只需题型、知识点、分值，按每次作答的版本取值，同一题多次练习不能共享当前分值。 */
    static QuestionItem forStats(PracticeSession session, PracticeAnswer answer, Map<Long, QuestionItem> legacy) {
        if (answer.getScoreSnapshot() != null) {
            QuestionItem question = new QuestionItem();
            question.setId(answer.getQuestionId());
            question.setScore(answer.getScoreSnapshot());
            question.setQuestionType(answer.getQuestionTypeSnapshot());
            question.setKnowledgePoint(answer.getKnowledgePointSnapshot());
            return question;
        }
        QuestionItem current = legacy.get(answer.getQuestionId());
        if (current == null) return null;
        QuestionItem question = new QuestionItem();
        question.setId(current.getId());
        question.setQuestionType(current.getQuestionType());
        question.setKnowledgePoint(current.getKnowledgePoint());
        Integer recorded = recordedScore(session, answer);
        // 无法还原的多题卷仅在分项统计中估算，避免把估算值当作历史满分展示。
        question.setScore(recorded != null ? recorded : Math.max(current.getScore() == null ? 0 : current.getScore(),
                answer.getObtainedScore() == null ? 0 : answer.getObtainedScore()));
        return question;
    }

    /** 旧卷只有整卷满分，只有单题卷能据此确定该题满分。 */
    static Integer recordedScore(PracticeSession session, PracticeAnswer answer) {
        if (answer.getScoreSnapshot() != null) return answer.getScoreSnapshot();
        if (session != null && Integer.valueOf(1).equals(session.getTotalQuestions())
                && session.getTotalScore() != null && session.getTotalScore() > 0) {
            return session.getTotalScore();
        }
        return null;
    }
}
