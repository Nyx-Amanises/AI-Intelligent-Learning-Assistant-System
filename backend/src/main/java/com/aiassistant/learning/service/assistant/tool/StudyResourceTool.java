package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.service.assistant.AssistantToolSupport;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 学习资源库工具：按用户薄弱知识点或指定主题推荐教材、课程包与章节内容。
 */
@Component
public class StudyResourceTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "study_resource.recommend";
    private static final Pattern QUOTE_PATTERN = Pattern.compile("[《“\"]([^》”\"]{2,60})[》”\"]");
    private static final Pattern RESOURCE_TOPIC_PATTERN = Pattern.compile(
            "(?:推荐|找一份|找一本|找一下|查找|搜索|搜一下|有没有|查一下|找)\\s*(?:一份|一本|一些|几本|关于|有关)?\\s*([^，。！？,.]{1,40}?)(?:相关|有关|方面)?(?:的)?(?:考研复习资料|考研资料|复习资料|备考资料|学习资料|参考资料|教材|课程资源|学习资源|资源库|章节|课程包|资料|书籍|书目)"
    );
    private static final Pattern HEADING_LINE_PATTERN = Pattern.compile("^(?:#{1,3}\\s+|第[一二三四五六七八九十百0-9]+[章节篇讲]\\s*).*$");
    private static final Pattern LEADING_FILLER_PATTERN = Pattern.compile(
            "^(?:一份|一本|一些|几本|关于|有关|对于|按|根据|针对|围绕|从|在|我的|薄弱知识点|薄弱项|对应|配套|学习资源库|资源库|考研|期末|期中|的|\\s)+"
    );
    private static final Pattern TRAILING_FILLER_PATTERN = Pattern.compile(
            "(?:相关|有关|方面|知识点|薄弱知识点|学习资源库|资源库|考研复习资料|考研复习|考研资料|复习资料|备考资料|学习资料|参考资料|参考书|电子书|课程资源|学习资源|课程包|教材|章节|资料|书籍|书目|真题|习题集|题库|讲义|笔记|课件|教程|精讲|指南|大纲|总结|整理|推荐|考研|复习|备考|期末|期中|的|\\s)+$"
    );
    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[\\s/、,，;；+＋·与和及的]+");
    private static final List<String> GENERIC_STOP_WORDS = List.of(
            "我", "薄弱", "薄弱知识点", "学习", "课程", "资源", "资源库", "学习资源库",
            "教材", "章节", "资料", "复习", "复习资料", "考研", "考研复习", "考研资料",
            "备考", "期末", "期中", "真题", "题库", "讲义", "笔记", "课件", "教程", "书籍", "推荐"
    );

    private final StudyResourceService studyResourceService;
    private final KnowledgeMasteryService knowledgeMasteryService;

    public StudyResourceTool(
            StudyResourceService studyResourceService,
            KnowledgeMasteryService knowledgeMasteryService,
            ObjectMapper objectMapper
    ) {
        super(objectMapper);
        this.studyResourceService = studyResourceService;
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
        String topic = resolveTopic(context);
        String subject = context.structuredIntent() == null ? null : context.structuredIntent().getResourceSubject();

        Map<String, Object> args = new LinkedHashMap<>();
        if (StringUtils.hasText(topic)) {
            args.put("knowledgePoint", topic);
        }
        if (StringUtils.hasText(subject)) {
            args.put("subject", subject);
        }
        args.put("limit", 6);

        try {
            List<String> weakPoints = loadWeakKnowledgePoints(context.userId());
            List<ResourceVO> resources = new ArrayList<>();

            if (StringUtils.hasText(topic) || StringUtils.hasText(subject)) {
                searchWithFallback(context.userId(), topic, subject, resources);
            } else {
                List<ResourceVO> rec = studyResourceService.recommendations(context.userId(), null, 6);
                if (rec != null) {
                    resources.addAll(rec);
                }
                if (resources.isEmpty()) {
                    ResourcePageQuery query = new ResourcePageQuery();
                    query.setCurrent(1L);
                    query.setSize(6L);
                    PageVO<ResourceVO> page = studyResourceService.page(context.userId(), query);
                    if (page != null && page.getRecords() != null) {
                        resources.addAll(page.getRecords());
                    }
                }
            }

            List<Map<String, Object>> compactResources = new ArrayList<>();
            StringBuilder summary = new StringBuilder();
            if (!weakPoints.isEmpty()) {
                summary.append("当前识别到的薄弱知识点：").append(String.join("、", weakPoints)).append("。\n");
            }
            if (resources.isEmpty()) {
                summary.append(StringUtils.hasText(topic)
                        ? "学习资源库中暂未匹配到与「" + topic + "」直接相关的已上架教材或课程资源。"
                        : "学习资源库中暂无可推荐的已上架资源。");
            } else {
                summary.append("为你从学习资源库筛选出 ").append(resources.size()).append(" 项推荐教材/课程资源：\n");
                for (int i = 0; i < resources.size(); i++) {
                    ResourceVO item = resources.get(i);
                    List<String> chapters = i < 3 ? extractChapterHints(context.userId(), item) : List.of();
                    summary.append("- 资源 #").append(item.getId())
                            .append("《").append(item.getTitle()).append("》");
                    if (StringUtils.hasText(item.getSubject())) {
                        summary.append(" [").append(item.getSubject()).append("]");
                    }
                    if (StringUtils.hasText(item.getRecommendationReason())) {
                        summary.append(" · 推荐理由：").append(item.getRecommendationReason());
                    }
                    if (item.getKnowledgePoints() != null && !item.getKnowledgePoints().isEmpty()) {
                        summary.append("\n  覆盖知识点：").append(String.join("、", item.getKnowledgePoints().stream().limit(6).toList()));
                    }
                    if (!chapters.isEmpty()) {
                        summary.append("\n  建议重点章节：").append(String.join("；", chapters));
                    } else if (StringUtils.hasText(item.getCoverageNote())) {
                        summary.append("\n  章节/内容说明：").append(AssistantToolSupport.abbreviate(item.getCoverageNote(), 140));
                    } else if (StringUtils.hasText(item.getSummary())) {
                        summary.append("\n  简介：").append(AssistantToolSupport.abbreviate(item.getSummary(), 140));
                    }
                    summary.append('\n');

                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", item.getId());
                    row.put("title", item.getTitle());
                    row.put("subject", item.getSubject());
                    row.put("author", item.getAuthor());
                    row.put("summary", AssistantToolSupport.abbreviate(item.getSummary(), 140));
                    row.put("coverUrl", item.getCoverUrl());
                    row.put("documentUrl", item.getDocumentUrl());
                    row.put("pageCount", item.getPageCount());
                    row.put("resourceKind", item.getResourceKind());
                    row.put("accessMode", item.getAccessMode());
                    row.put("bookmarked", item.isBookmarked());
                    row.put("recommendationReason", item.getRecommendationReason());
                    row.put("knowledgePoints", item.getKnowledgePoints());
                    row.put("suggestedChapters", chapters);
                    row.put("coverageNote", item.getCoverageNote());
                    row.put("materialId", item.getMaterialId());
                    compactResources.add(row);
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("queryTopic", topic);
            result.put("subject", subject);
            result.put("weakKnowledgePoints", weakPoints);
            result.put("resources", compactResources);
            return success(name(), args, result, summary.toString().trim(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "查询学习资源库失败：" + exception.getMessage(), startedAt);
        }
    }

    private List<String> loadWeakKnowledgePoints(Long userId) {
        if (knowledgeMasteryService == null) {
            return List.of();
        }
        try {
            KnowledgeMasteryOverviewVO overview = knowledgeMasteryService.overview(userId, new KnowledgeMasteryQuery());
            if (overview == null || overview.getWeakestPoints() == null) {
                return List.of();
            }
            return overview.getWeakestPoints().stream()
                    .filter(Objects::nonNull)
                    .map(KnowledgeMasteryItemVO::getKnowledgePoint)
                    .filter(StringUtils::hasText)
                    .map(String::trim)
                    .distinct()
                    .limit(5)
                    .toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private List<String> extractChapterHints(Long userId, ResourceVO item) {
        if (item == null || item.getId() == null) {
            return List.of();
        }
        try {
            ResourceVO detail = studyResourceService.detail(userId, item.getId(), true, false);
            if (detail == null || !StringUtils.hasText(detail.getContentText())) {
                return List.of();
            }
            List<String> chapters = new ArrayList<>();
            for (String rawLine : detail.getContentText().split("\\R")) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.length() > 90) {
                    continue;
                }
                if (HEADING_LINE_PATTERN.matcher(line).matches()) {
                    String cleaned = line.replaceFirst("^#{1,3}\\s+", "").trim();
                    if (StringUtils.hasText(cleaned) && !chapters.contains(cleaned)) {
                        chapters.add(cleaned);
                        if (chapters.size() >= 4) {
                            break;
                        }
                    }
                }
            }
            return chapters;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private String resolveTopic(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getResourceKeyword())) {
            return sanitizeTopic(intent.getResourceKeyword());
        }
        String message = context.userMessage();
        if (!StringUtils.hasText(message)) {
            return null;
        }
        Matcher quote = QUOTE_PATTERN.matcher(message);
        if (quote.find()) {
            return sanitizeTopic(quote.group(1));
        }
        Matcher matcher = RESOURCE_TOPIC_PATTERN.matcher(message);
        if (matcher.find()) {
            return sanitizeTopic(matcher.group(1));
        }
        return null;
    }

    private void searchWithFallback(Long userId, String topic, String subject, List<ResourceVO> target) {
        Map<Long, ResourceVO> merged = new LinkedHashMap<>();

        // 1. 先按清洗后的主词 + 学科精准查询
        collectPageResults(userId, topic, subject, merged);
        // 2. 若带学科未命中，放宽学科约束重查（避免模型猜错学科标签名，如“计算机”与“计算机科学”）
        if (merged.isEmpty() && StringUtils.hasText(topic) && StringUtils.hasText(subject)) {
            collectPageResults(userId, topic, null, merged);
        }
        // 3. 若仍未命中，按拆分出的核心子词逐一检索并合并（例如“操作系统 考研复习” -> “操作系统”）
        if (merged.isEmpty() && StringUtils.hasText(topic)) {
            for (String candidate : buildFallbackKeywords(topic)) {
                if (merged.size() >= 6) {
                    break;
                }
                collectPageResults(userId, candidate, null, merged);
                if (merged.isEmpty()) {
                    collectRecommendationResults(userId, candidate, merged);
                }
            }
        }
        // 4. 兜底调用知识点推荐接口
        if (merged.isEmpty() && StringUtils.hasText(topic)) {
            collectRecommendationResults(userId, topic, merged);
        }
        target.addAll(merged.values().stream().limit(6).toList());
    }

    private void collectPageResults(Long userId, String keyword, String subject, Map<Long, ResourceVO> merged) {
        ResourcePageQuery query = new ResourcePageQuery();
        query.setKeyword(keyword);
        query.setSubject(subject);
        query.setCurrent(1L);
        query.setSize(6L);
        PageVO<ResourceVO> page = studyResourceService.page(userId, query);
        if (page == null || page.getRecords() == null) {
            return;
        }
        for (ResourceVO item : page.getRecords()) {
            if (item != null && item.getId() != null && merged.size() < 6) {
                merged.putIfAbsent(item.getId(), item);
            }
        }
    }

    private void collectRecommendationResults(Long userId, String keyword, Map<Long, ResourceVO> merged) {
        List<ResourceVO> rec = studyResourceService.recommendations(userId, keyword, 6);
        if (rec == null) {
            return;
        }
        for (ResourceVO item : rec) {
            if (item != null && item.getId() != null && merged.size() < 6) {
                merged.putIfAbsent(item.getId(), item);
            }
        }
    }

    private List<String> buildFallbackKeywords(String topic) {
        Set<String> candidates = new LinkedHashSet<>();
        String sanitized = sanitizeTopic(topic);
        if (StringUtils.hasText(sanitized) && !sanitized.equals(topic)) {
            candidates.add(sanitized);
        }
        for (String part : TOKEN_SPLIT_PATTERN.split(topic)) {
            String cleaned = sanitizeTopic(part);
            if (StringUtils.hasText(cleaned) && cleaned.length() >= 2 && !cleaned.equals(topic)) {
                candidates.add(cleaned);
            }
        }
        return new ArrayList<>(candidates);
    }

    private String sanitizeTopic(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.trim();
        // 循环剥离多层修饰前缀/后缀（如「操作系统的考研复习资料」->「操作系统的」->「操作系统」）
        for (int i = 0; i < 4; i++) {
            String next = LEADING_FILLER_PATTERN.matcher(cleaned).replaceAll("").trim();
            next = TRAILING_FILLER_PATTERN.matcher(next).replaceAll("").trim();
            if (next.equals(cleaned)) {
                break;
            }
            cleaned = next;
        }
        if (!StringUtils.hasText(cleaned) || GENERIC_STOP_WORDS.contains(cleaned)) {
            return null;
        }
        return cleaned.length() <= 80 ? cleaned : cleaned.substring(0, 80);
    }
}
