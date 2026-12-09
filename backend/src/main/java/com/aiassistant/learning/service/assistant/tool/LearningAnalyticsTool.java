package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.analytics.LearningAnalyticsQuery;
import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.LearningAnalyticsService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.vo.analytics.LearningAnalyticsOverviewVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 学习统计与薄弱知识点诊断工具：聚合近 7 天学习时长、正确率、刷题次数与薄弱知识点。
 */
@Component
public class LearningAnalyticsTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "learning_analytics.overview";

    private final LearningAnalyticsService learningAnalyticsService;
    private final KnowledgeMasteryService knowledgeMasteryService;

    public LearningAnalyticsTool(
            LearningAnalyticsService learningAnalyticsService,
            KnowledgeMasteryService knowledgeMasteryService,
            ObjectMapper objectMapper
    ) {
        super(objectMapper);
        this.learningAnalyticsService = learningAnalyticsService;
        this.knowledgeMasteryService = knowledgeMasteryService;
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public boolean supports(ToolContext context) {
        return context != null && context.userId() != null;
    }

    @Override
    public ToolExecutionResult execute(ToolContext context) {
        LocalDateTime startedAt = LocalDateTime.now();
        Map<String, Object> args = Map.of("days", 7);

        try {
            LearningAnalyticsQuery analyticsQuery = new LearningAnalyticsQuery();
            analyticsQuery.setDays(7);
            analyticsQuery.setTrendLimit(7);
            LearningAnalyticsOverviewVO analytics = learningAnalyticsService.overview(context.userId(), analyticsQuery);
            KnowledgeMasteryOverviewVO mastery = knowledgeMasteryService.overview(context.userId(), new KnowledgeMasteryQuery());

            long studyMinutes = analytics == null || analytics.getTotalStudySeconds() == null
                    ? 0L : Math.round(analytics.getTotalStudySeconds() / 60.0);
            int practiceCount = analytics == null || analytics.getTotalPracticeCount() == null ? 0 : analytics.getTotalPracticeCount();
            int questionAttempts = analytics == null || analytics.getTotalQuestionAttempts() == null ? 0 : analytics.getTotalQuestionAttempts();
            double accuracy = analytics == null || analytics.getAverageAccuracyRate() == null
                    ? 0.0 : analytics.getAverageAccuracyRate().doubleValue();

            List<Map<String, Object>> weakPoints = new ArrayList<>();
            if (mastery != null && mastery.getWeakestPoints() != null) {
                for (KnowledgeMasteryItemVO item : mastery.getWeakestPoints().stream().limit(5).toList()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("knowledgePoint", item.getKnowledgePoint());
                    row.put("masteryPercent", item.getMasteryPercent());
                    row.put("materialTitle", item.getMaterialTitle());
                    weakPoints.add(row);
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("days", 7);
            result.put("studyMinutes", studyMinutes);
            result.put("totalPracticeCount", practiceCount);
            result.put("totalQuestionAttempts", questionAttempts);
            result.put("averageAccuracyRate", accuracy);
            result.put("weakKnowledgePoints", weakPoints);

            StringBuilder summary = new StringBuilder();
            summary.append("近 7 天学习统计：完成 ").append(practiceCount).append(" 次练习（共 ")
                    .append(questionAttempts).append(" 题），累计有效学习约 ").append(studyMinutes)
                    .append(" 分钟，平均正确率 ").append(String.format("%.1f%%", accuracy)).append("。");
            if (!weakPoints.isEmpty()) {
                summary.append("\n当前最需优先巩固的薄弱知识点：");
                for (Map<String, Object> kp : weakPoints) {
                    summary.append("\n- ").append(kp.get("knowledgePoint"))
                            .append("（掌握度 ").append(kp.get("masteryPercent")).append("%）");
                }
            }
            return success(name(), args, result, summary.toString(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "查询学习统计失败：" + exception.getMessage(), startedAt);
        }
    }
}
