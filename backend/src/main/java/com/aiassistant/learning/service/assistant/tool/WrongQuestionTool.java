package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.service.assistant.AssistantToolSupport;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionKnowledgePointVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 错题本分析工具：聚合高频错题知识点与错因，并联动推荐对应课程资源。
 */
@Component
public class WrongQuestionTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "wrong_question.analyze";
    private static final Pattern QUOTE_PATTERN = Pattern.compile("[《“\"]([^》”\"]{2,60})[》”\"]");
    private static final Pattern TOPIC_PATTERN = Pattern.compile(
            "(?:关于|针对|分析|查一下|看看|复盘)\\s*([^，。！？,.]{1,40}?)(?:的)?(?:高频)?(?:错题|错因)"
    );

    private final WrongQuestionService wrongQuestionService;
    private final StudyResourceService studyResourceService;

    public WrongQuestionTool(
            WrongQuestionService wrongQuestionService,
            StudyResourceService studyResourceService,
            ObjectMapper objectMapper
    ) {
        super(objectMapper);
        this.wrongQuestionService = wrongQuestionService;
        this.studyResourceService = studyResourceService;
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
        String keyword = resolveKeyword(context);
        Long materialId = AssistantToolSupport.resolveMaterialId(context.session());

        Map<String, Object> args = new LinkedHashMap<>();
        if (StringUtils.hasText(keyword)) {
            args.put("keyword", keyword);
        }
        if (materialId != null) {
            args.put("materialId", materialId);
        }

        try {
            List<WrongQuestionKnowledgePointVO> kpStats = wrongQuestionService.listKnowledgePoints(context.userId(), null, null);
            List<WrongQuestionKnowledgePointVO> rankedPoints = (kpStats == null ? List.<WrongQuestionKnowledgePointVO>of() : kpStats)
                    .stream()
                    .filter(Objects::nonNull)
                    .filter(item -> StringUtils.hasText(item.knowledgePoint()))
                    .sorted(Comparator.comparingLong(WrongQuestionKnowledgePointVO::wrongCount).reversed())
                    .limit(6)
                    .toList();

            WrongQuestionPageQuery query = new WrongQuestionPageQuery();
            query.setCurrent(1L);
            query.setSize(8L);
            if (StringUtils.hasText(keyword)) {
                query.setKeyword(keyword);
            }
            PageVO<WrongQuestionVO> wrongPage = wrongQuestionService.pageWrongQuestions(context.userId(), query);
            List<WrongQuestionVO> wrongRecords = wrongPage == null || wrongPage.getRecords() == null
                    ? List.of() : wrongPage.getRecords();
            long totalWrong = wrongPage == null || wrongPage.getTotal() == null ? wrongRecords.size() : wrongPage.getTotal();

            String recommendFocus = StringUtils.hasText(keyword)
                    ? keyword
                    : (!rankedPoints.isEmpty() ? rankedPoints.get(0).knowledgePoint() : null);

            List<ResourceVO> recommendedResources = List.of();
            if (studyResourceService != null) {
                try {
                    recommendedResources = studyResourceService.recommendations(context.userId(), recommendFocus, 4);
                } catch (Exception ignored) {
                    recommendedResources = List.of();
                }
            }

            StringBuilder summary = new StringBuilder();
            if (totalWrong == 0 && rankedPoints.isEmpty()) {
                summary.append(StringUtils.hasText(keyword)
                        ? "错题本中没有找到与「" + keyword + "」相关的错题记录。"
                        : "你的错题本目前没有待复盘错题，继续保持！");
            } else {
                summary.append("错题本共检索到 ").append(totalWrong).append(" 道错题");
                if (StringUtils.hasText(keyword)) {
                    summary.append("（筛选关键词：").append(keyword).append("）");
                }
                summary.append("。\n");

                if (!rankedPoints.isEmpty()) {
                    summary.append("高频易错知识点：\n");
                    for (WrongQuestionKnowledgePointVO kp : rankedPoints) {
                        summary.append("- ").append(kp.knowledgePoint())
                                .append("（").append(kp.wrongCount()).append(" 道错题）\n");
                    }
                }

                if (!wrongRecords.isEmpty()) {
                    summary.append("典型错题与错因摘录：\n");
                    for (WrongQuestionVO item : wrongRecords) {
                        summary.append("- 错题 #").append(item.getAnswerId())
                                .append(" [").append(safe(item.getQuestionType(), "题目")).append("]");
                        if (StringUtils.hasText(item.getKnowledgePoint())) {
                            summary.append(" 知识点：").append(item.getKnowledgePoint());
                        }
                        summary.append("\n  题干：").append(AssistantToolSupport.abbreviate(item.getStemText(), 140))
                                .append("\n  我的作答：").append(safe(AssistantToolSupport.abbreviate(item.getUserAnswer(), 80), "未作答"))
                                .append(" | 参考答案：").append(safe(AssistantToolSupport.abbreviate(item.getCorrectAnswer(), 80), "未提供"));
                        if (StringUtils.hasText(item.getReviewComment())) {
                            summary.append("\n  判分/错因：").append(AssistantToolSupport.abbreviate(item.getReviewComment(), 120));
                        }
                        if (StringUtils.hasText(item.getAnswerAnalysis())) {
                            summary.append("\n  解析要点：").append(AssistantToolSupport.abbreviate(item.getAnswerAnalysis(), 140));
                        }
                        summary.append('\n');
                    }
                }

                if (!recommendedResources.isEmpty()) {
                    summary.append("配套推荐课程资源：\n");
                    for (ResourceVO resource : recommendedResources) {
                        summary.append("- 资源 #").append(resource.getId())
                                .append("《").append(resource.getTitle()).append("》");
                        if (StringUtils.hasText(resource.getSubject())) {
                            summary.append("（").append(resource.getSubject()).append("）");
                        }
                        if (StringUtils.hasText(resource.getRecommendationReason())) {
                            summary.append(" - ").append(resource.getRecommendationReason());
                        }
                        summary.append('\n');
                    }
                }
            }

            List<Map<String, Object>> compactWrongQuestions = new ArrayList<>();
            for (WrongQuestionVO item : wrongRecords) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("answerId", item.getAnswerId());
                row.put("questionId", item.getQuestionId());
                row.put("sessionId", item.getSessionId());
                row.put("questionType", item.getQuestionType());
                row.put("knowledgePoint", item.getKnowledgePoint());
                row.put("materialTitle", item.getMaterialTitle());
                row.put("stemText", AssistantToolSupport.abbreviate(item.getStemText(), 160));
                row.put("userAnswer", item.getUserAnswer());
                row.put("correctAnswer", item.getCorrectAnswer());
                row.put("reviewComment", item.getReviewComment());
                compactWrongQuestions.add(row);
            }

            List<Map<String, Object>> compactResources = new ArrayList<>();
            for (ResourceVO resource : recommendedResources) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", resource.getId());
                row.put("title", resource.getTitle());
                row.put("subject", resource.getSubject());
                row.put("resourceKind", resource.getResourceKind());
                row.put("recommendationReason", resource.getRecommendationReason());
                row.put("knowledgePoints", resource.getKnowledgePoints());
                compactResources.add(row);
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("totalWrongQuestions", totalWrong);
            result.put("focusKnowledgePoint", recommendFocus);
            result.put("topKnowledgePoints", rankedPoints);
            result.put("wrongQuestions", compactWrongQuestions);
            result.put("recommendedResources", compactResources);
            return success(name(), args, result, summary.toString().trim(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "分析错题本失败：" + exception.getMessage(), startedAt);
        }
    }

    private String resolveKeyword(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getWrongQuestionKeyword())) {
            return sanitizeKeyword(intent.getWrongQuestionKeyword());
        }
        String message = context.userMessage();
        if (!StringUtils.hasText(message)) {
            return null;
        }
        Matcher quote = QUOTE_PATTERN.matcher(message);
        if (quote.find()) {
            return sanitizeKeyword(quote.group(1));
        }
        Matcher matcher = TOPIC_PATTERN.matcher(message);
        if (matcher.find()) {
            return sanitizeKeyword(matcher.group(1));
        }
        return null;
    }

    private String sanitizeKeyword(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.trim()
                .replaceAll("^(我的|全部|所有|最近|高频|这些|哪些)+", "")
                .replaceAll("(相关|有关|方面|知识点)$", "")
                .trim();
        if (!StringUtils.hasText(cleaned) || List.of("我", "全部", "所有", "高频", "最近").contains(cleaned)) {
            return null;
        }
        return cleaned.length() <= 80 ? cleaned : cleaned.substring(0, 80);
    }

    private String safe(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }
}
