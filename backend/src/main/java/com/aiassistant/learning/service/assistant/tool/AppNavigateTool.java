package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 系统安全页面导航工具：仅返回白名单内的用户学习页面快捷入口卡片，不触碰敏感管理与破坏性操作。
 */
@Component
public class AppNavigateTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "app.navigate";

    private record RouteTarget(String key, String path, Map<String, String> defaultQuery, String label, String description) {}

    private static final List<RouteTarget> ALLOWLIST = List.of(
            new RouteTarget("dashboard", "/dashboard", Map.of(), "首页工作台", "查看每日打卡、今日学习计划与学习概览"),
            new RouteTarget("resources", "/resources", Map.of(), "找资料", "搜索公共课程教材、讲义并一键导入个人资料库"),
            new RouteTarget("materials", "/materials", Map.of("view", "library"), "个人资料库", "阅读已导入的 PDF/文档资料或上传新资料"),
            new RouteTarget("content_hub", "/materials", Map.of(), "我的内容", "内容中心总览：找资料、资料库、学习总结与我的笔记"),
            new RouteTarget("summary", "/summary", Map.of(), "学习总结", "查看或生成 AI 资料重点总结与考试提纲"),
            new RouteTarget("notes", "/notes", Map.of(), "我的笔记", "打开语雀风知识库工作台，管理笔记本与文档"),
            new RouteTarget("quiz", "/quiz", Map.of(), "题集出题", "按资料或知识点智能出题并开始练习"),
            new RouteTarget("practice", "/practice", Map.of(), "练习记录", "查看历史作答成绩、判分解析与继续答题"),
            new RouteTarget("wrong_questions", "/wrong-questions", Map.of(), "错题本", "集中复盘高频错题并针对性重做"),
            new RouteTarget("study_plan", "/study-plan", Map.of(), "学习计划", "查看个性化备考日历与每日学习任务"),
            new RouteTarget("analytics", "/analytics", Map.of("view", "overview"), "学习统计", "查看近 7 天学习时长、练习次数与正确率趋势"),
            new RouteTarget("mastery", "/mastery", Map.of(), "知识掌握", "诊断各知识点掌握度并定位薄弱考点"),
            new RouteTarget("ai_tasks", "/ai-tasks", Map.of(), "任务中心", "查看后台 AI 总结与出题任务的执行进度"),
            new RouteTarget("profile", "/profile", Map.of("view", "account"), "个人信息", "查看个人资料与学习偏好设置")
    );

    public AppNavigateTool(ObjectMapper objectMapper) {
        super(objectMapper);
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
        String requested = resolveTargetKey(context);
        RouteTarget target = findTarget(requested);

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("target", requested == null ? "dashboard" : requested);

        if (target == null) {
            return failure(name(), args, "该页面不在安全快捷跳转范围内，请通过顶部导航手动访问。", startedAt);
        }

        Map<String, String> query = new LinkedHashMap<>(target.defaultQuery());
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getNavigateKeyword())) {
            String kw = intent.getNavigateKeyword().trim();
            if ("resources".equals(target.key()) || "materials".equals(target.key())) {
                query.put("keyword", kw);
            } else if ("wrong_questions".equals(target.key())) {
                query.put("knowledgePoint", kw);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("targetKey", target.key());
        result.put("path", target.path());
        result.put("query", query);
        result.put("label", target.label());
        result.put("description", target.description());

        String summary = "已为你准备好前往「" + target.label() + "」的快捷入口，点击下方卡片即可直达。";
        return success(name(), args, result, summary, startedAt);
    }

    private String resolveTargetKey(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getNavigateTarget())) {
            return intent.getNavigateTarget().trim().toLowerCase(Locale.ROOT);
        }
        String msg = context.userMessage() == null ? "" : context.userMessage();
        if (msg.contains("找资料") || msg.contains("资源库")) return "resources";
        if (msg.contains("资料库")) return "materials";
        if (msg.contains("我的内容")) return "content_hub";
        if (msg.contains("学习总结") || msg.contains("总结页")) return "summary";
        if (msg.contains("笔记")) return "notes";
        if (msg.contains("错题")) return "wrong_questions";
        if (msg.contains("学习计划") || msg.contains("备考计划")) return "study_plan";
        if (msg.contains("题集") || msg.contains("出题")) return "quiz";
        if (msg.contains("练习记录")) return "practice";
        if (msg.contains("学习统计") || msg.contains("统计")) return "analytics";
        if (msg.contains("知识掌握") || msg.contains("掌握度")) return "mastery";
        if (msg.contains("任务中心")) return "ai_tasks";
        if (msg.contains("个人信息") || msg.contains("设置")) return "profile";
        return "dashboard";
    }

    private RouteTarget findTarget(String key) {
        if (!StringUtils.hasText(key)) {
            return ALLOWLIST.get(0);
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return ALLOWLIST.stream().filter(t -> t.key().equals(normalized)).findFirst().orElse(null);
    }
}
