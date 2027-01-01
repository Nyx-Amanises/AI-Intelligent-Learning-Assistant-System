package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.impl.PracticeGradingRules.Grade;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.util.StringUtils;

/** 对单道简答题进行评阅。模型与规则共用满分和及格线，持久化由练习服务统一完成。 */
final class ShortAnswerGrader {
    private final AiConfigService aiConfigService;
    private final AiChatService aiChatService;
    private final PracticeEvidence evidence;
    private final ObjectMapper objectMapper;

    ShortAnswerGrader(AiConfigService aiConfigService, AiChatService aiChatService,
                      PracticeEvidence evidence, ObjectMapper objectMapper) {
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.evidence = evidence;
        this.objectMapper = objectMapper;
    }

    record Review(Grade grade, String modelName, String sourceSegmentsJson) {
        Review(Grade grade) {
            this(grade, null, null);
        }
    }

    Review grade(Long userId, Long materialId, QuestionItem question, String userAnswer, int fullScore) {
        if (!StringUtils.hasText(userAnswer)) {
            return new Review(new Grade(false, 0, PracticeGradingRules.AI, "未作答，AI 无法识别到有效答题内容。"));
        }
        String referenceAnswer = PracticeAnswerText.trimToNull(question.getCorrectAnswer());
        if (!StringUtils.hasText(referenceAnswer)) {
            return new Review(new Grade(false, 0, PracticeGradingRules.RULE, "题目暂未配置参考答案，无法执行 AI 判分。"));
        }

        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())
                || Boolean.TRUE.equals(config.mockMode())
                || !StringUtils.hasText(config.apiKey())) {
            return new Review(PracticeGradingRules.fallback(userAnswer, referenceAnswer, fullScore,
                    "AI 判分暂时不可用，已按参考答案规则暂代评分。"));
        }

        // 先固定本次的评分依据。模型失败时沿用，快照序列化失败时不能悄悄按规则判分。
        List<RetrievedSegmentVO> sourceSegments = evidence.retrieve(userId, materialId, question);
        String snapshot;
        try {
            snapshot = objectMapper.writeValueAsString(sourceSegments);
        } catch (JsonProcessingException exception) {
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
            return new Review(parseGrade(content, fullScore), modelName, snapshot);
        } catch (Exception exception) {
            Grade fallback = PracticeGradingRules.fallback(userAnswer, referenceAnswer, fullScore,
                    "AI 判分失败，已按参考答案规则暂代评分。");
            return new Review(fallback, null, snapshot);
        }
    }

    private Grade parseGrade(String content, int fullScore) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(ModelJson.stripCodeFence(content));
        if (root == null || !root.path("score").canConvertToInt()) {
            throw new BusinessException("AI 判分结果缺少 score");
        }
        int score = Math.max(0, Math.min(fullScore, root.get("score").asInt()));
        boolean correct = root.hasNonNull("correct")
                ? root.get("correct").asBoolean()
                : score >= PracticeGradingRules.passingScore(fullScore);
        String comment = PracticeAnswerText.trimToNull(root.path("comment").asText(null));
        if (!StringUtils.hasText(comment)) {
            comment = "AI 已根据参考答案完成判分。";
        }
        // 评语列为 VARCHAR(1000)，按 Unicode 码点截断。
        if (comment.codePointCount(0, comment.length()) > 1000) {
            comment = comment.substring(0, comment.offsetByCodePoints(0, 999)) + "…";
        }
        return new Grade(correct, score, PracticeGradingRules.AI, comment);
    }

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

    private String trimSourceExcerpt(String content) {
        String normalized = PracticeAnswerText.trimToNull(content);
        if (!StringUtils.hasText(normalized)) {
            return "";
        }
        String singleLine = normalized.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 260 ? singleLine : singleLine.substring(0, 260) + "...";
    }
}
