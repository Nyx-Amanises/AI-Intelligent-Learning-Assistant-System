package com.aiassistant.learning.service.assistant.tool;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

/** 练习摘要和发给模型的结构化数据使用相同的评分口径。 */
final class PracticeReviewPresentation {
    private PracticeReviewPresentation() {}

    static String status(String taskStatus, boolean retryable) {
        if ("FAILED".equals(taskStatus)) return "评分失败";
        if ("CANCELLED".equals(taskStatus)) return "评分已取消";
        if (retryable) return "评分中断";
        return "RUNNING".equals(taskStatus) ? "AI 评分中" : "等待 AI 评分";
    }

    static String pending(long count, String taskStatus, boolean retryable) {
        return count + " 道题待评分，" + status(taskStatus, retryable)
                + (retryable ? "，可在练习详情重新申请评分" : "") + "，整卷成绩尚未确定";
    }

    // ReAct 同时读取 summary 和 result，不能让 JSON 中的临时零分与摘要冲突。
    static void hideScore(ObjectNode record) {
        record.remove(List.of("obtainedScore", "accuracyRate", "correctCount"));
    }
}
