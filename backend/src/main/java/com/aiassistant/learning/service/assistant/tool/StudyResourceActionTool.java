package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 公共资源库安全操作工具：将「找资料」中的教材/讲义一键导入个人资料库，或加入/取消收藏。
 */
@Component
public class StudyResourceActionTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "study_resource.action";
    private static final Pattern RESOURCE_ID_PATTERN = Pattern.compile("(?:资源\\s*#?|resourceId\\s*[=:]?\\s*)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTE_PATTERN = Pattern.compile("[《“\"]([^》”\"]{2,80})[》”\"]");

    private final StudyResourceService studyResourceService;

    public StudyResourceActionTool(StudyResourceService studyResourceService, ObjectMapper objectMapper) {
        super(objectMapper);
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
        String action = resolveAction(context);
        Long resourceId = resolveResourceId(context);
        String keyword = resolveKeyword(context);

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("action", action);
        if (resourceId != null) {
            args.put("resourceId", resourceId);
        }
        if (StringUtils.hasText(keyword)) {
            args.put("keyword", keyword);
        }

        try {
            ResourceVO target = null;
            if (resourceId != null && resourceId > 0) {
                target = studyResourceService.detail(context.userId(), resourceId, false, false);
            } else if (StringUtils.hasText(keyword)) {
                ResourcePageQuery query = new ResourcePageQuery();
                query.setKeyword(keyword);
                query.setCurrent(1L);
                query.setSize(5L);
                PageVO<ResourceVO> page = studyResourceService.page(context.userId(), query);
                List<ResourceVO> records = page == null || page.getRecords() == null ? List.of() : page.getRecords();
                if (records.size() == 1) {
                    target = records.get(0);
                } else if (records.size() > 1) {
                    target = records.stream()
                            .filter(r -> keyword.equalsIgnoreCase(r.getTitle() == null ? "" : r.getTitle().trim()))
                            .findFirst()
                            .orElse(null);
                    if (target == null) {
                        Map<String, Object> result = new LinkedHashMap<>();
                        result.put("action", action);
                        result.put("ambiguous", true);
                        result.put("candidates", records.stream().map(r -> Map.of(
                                "id", r.getId(),
                                "title", r.getTitle() == null ? "" : r.getTitle(),
                                "subject", r.getSubject() == null ? "" : r.getSubject()
                        )).toList());
                        return success(name(), args, result,
                                "在「找资料」中匹配到 " + records.size() + " 份相关资源，请告知要操作的具体资源编号或完整书名。",
                                startedAt);
                    }
                }
            }

            if (target == null || target.getId() == null) {
                return failure(name(), args, "未在「找资料」中找到对应的资源，请先搜索并指定资源名称或编号。", startedAt);
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("action", action);
            result.put("resourceId", target.getId());
            result.put("title", target.getTitle());
            result.put("subject", target.getSubject());
            result.put("coverUrl", target.getCoverUrl());

            if ("BOOKMARK".equals(action) || "UNBOOKMARK".equals(action)) {
                boolean bookmark = "BOOKMARK".equals(action);
                studyResourceService.bookmark(context.userId(), target.getId(), bookmark);
                result.put("bookmarked", bookmark);
                String summary = bookmark
                        ? "已将「找资料」中的《" + target.getTitle() + "》（资源 #" + target.getId() + "）加入收藏。"
                        : "已取消收藏《" + target.getTitle() + "》（资源 #" + target.getId() + "）。";
                return success(name(), args, result, summary, startedAt);
            }

            Long materialId = studyResourceService.importMaterial(context.userId(), target.getId());
            result.put("materialId", materialId);
            result.put("imported", true);
            String summary = "已将「找资料」中的《" + target.getTitle() + "》（资源 #" + target.getId()
                    + "）导入你的个人资料库（资料 #" + materialId + "），现在可以直接阅读、总结或出题。";
            return success(name(), args, result, summary, startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "操作公共学习资源失败：" + exception.getMessage(), startedAt);
        }
    }

    private String resolveAction(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getResourceAction())) {
            String normalized = intent.getResourceAction().trim().toUpperCase();
            if ("BOOKMARK".equals(normalized) || "UNBOOKMARK".equals(normalized) || "IMPORT".equals(normalized)) {
                return normalized;
            }
        }
        String message = context.userMessage() == null ? "" : context.userMessage();
        if (message.contains("取消收藏")) {
            return "UNBOOKMARK";
        }
        if (message.contains("收藏") && !message.contains("导入")) {
            return "BOOKMARK";
        }
        return "IMPORT";
    }

    private Long resolveResourceId(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && intent.getResourceId() != null && intent.getResourceId() > 0) {
            return intent.getResourceId();
        }
        String message = context.userMessage();
        if (!StringUtils.hasText(message)) {
            return null;
        }
        Matcher matcher = RESOURCE_ID_PATTERN.matcher(message);
        if (matcher.find()) {
            try {
                return Long.parseLong(matcher.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String resolveKeyword(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getResourceKeyword())) {
            return intent.getResourceKeyword().trim();
        }
        String message = context.userMessage();
        if (!StringUtils.hasText(message)) {
            return null;
        }
        Matcher quote = QUOTE_PATTERN.matcher(message);
        if (quote.find()) {
            return quote.group(1).trim();
        }
        return null;
    }
}
