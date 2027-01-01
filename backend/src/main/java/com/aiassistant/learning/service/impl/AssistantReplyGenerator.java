package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantPreparedResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.ToolStepEvent;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantTool;
import com.aiassistant.learning.service.assistant.AssistantToolExecutionSupport;
import com.aiassistant.learning.service.assistant.AssistantWebSearchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

/** 同步增强回复与 SSE 共用的搜索路由、模型调用和无模型兜底。 */
@Slf4j
final class AssistantReplyGenerator {
    private final AiChatService aiChatService;
    private final AssistantWebSearchService webSearchService;
    private final ObjectMapper objectMapper;

    AssistantReplyGenerator(AiChatService aiChatService, AssistantWebSearchService webSearchService, ObjectMapper objectMapper) {
        this.aiChatService = aiChatService;
        this.objectMapper = objectMapper;
        this.webSearchService = webSearchService;
    }

    String generate(AssistantPreparedResult base, AssistantMessageSendRequest request, AssistantReplyTurn turn) {
        boolean deepThinking = !Boolean.FALSE.equals(request.getDeepThinking());
        Consumer<String> reasoning = deepThinking ? turn::appendThinking : null;
        boolean search = Boolean.TRUE.equals(request.getWebSearch())
                && !shouldSkipWebSearchForStationTools(base, request.getContentText());
        if (search && base.useModel() && aiChatService.supportsNativeWebSearch(base.modelName())) {
            try {
                generateWithNativeSearch(base, request, turn, deepThinking, reasoning);
                return turn.completeAnswer();
            } catch (AiChatService.NativeWebSearchUnsupportedException unsupported) {
                log.info("对话不支持原生联网搜索，回退到本地搜索: {}", unsupported.getMessage());
            }
        }
        AssistantPreparedResult prepared = search
                ? prepareWebSearch(base, request, turn::step)
                : base;
        turn.prepared(prepared);
        turn.trace(prepared);
        if (!prepared.useModel()) {
            turn.appendFallback(prepared.fallbackReply());
        } else if (turn.streaming() && StringUtils.hasText(request.getThinkingEffort())) {
            aiChatService.streamChatWithOptions(
                    prepared.systemPrompt(), prepared.messages(), prepared.modelName(), 0.3,
                    turn::appendAnswer, reasoning, AiChatService.StreamChatOptions.of(deepThinking, request.getThinkingEffort()));
        } else {
            aiChatService.streamChat(prepared.systemPrompt(), prepared.messages(), prepared.modelName(), 0.3,
                    turn::appendAnswer, reasoning, deepThinking);
        }
        return turn.completeAnswer();
    }

    private void generateWithNativeSearch(AssistantPreparedResult base, AssistantMessageSendRequest request,
                                          AssistantReplyTurn turn, boolean deepThinking, Consumer<String> reasoning) {
        Consumer<AiChatService.NativeWebSearchTrace> update = null;
        if (turn.streaming()) {
            turn.trace(base);
            turn.step(webStep("RUNNING", "正在联网检索相关来源…"));
            update = live -> {
                // 中间轨迹只用于展示，最终结果返回后再合并到本轮持久化数据。
                turn.trace(enrichPreparedWithNativeWebSearch(base, live));
                turn.step(live.items().isEmpty()
                        ? webStep("RUNNING", "正在核对搜索结果…")
                        : webStep("SUCCESS", "已命中 " + live.items().size() + " 条网页来源"));
            };
        }
        var trace = aiChatService.streamChatWithOptions(
                base.systemPrompt(), base.messages(), base.modelName(), 0.3,
                turn::appendAnswer, reasoning,
                new AiChatService.StreamChatOptions(deepThinking, request.getThinkingEffort(), true, update));
        if (trace == null) {
            if (turn.streaming()) turn.step(webStep("EMPTY", "本轮无需外部网页检索"));
            return;
        }
        AssistantPreparedResult prepared = enrichPreparedWithNativeWebSearch(base, trace);
        turn.prepared(prepared);
        turn.trace(prepared);
        String pages = turn.streaming() && trace.pagesRead() > 0 ? "，已阅读 " + trace.pagesRead() + " 个页面" : "";
        turn.step(trace.items().isEmpty()
                ? webStep("EMPTY", "未找到直接相关网页")
                : webStep("SUCCESS", "已命中 " + trace.items().size() + " 条网页来源" + pages));
    }

    private ToolStepEvent webStep(String status, String detail) {
        return new ToolStepEvent("web-search", "web.search", AssistantAgentOrchestrator.toolDisplayLabel("web.search"),
                status, detail, 2);
    }

    /**
     * 当站内业务工具（公共资源库、个人资料库、笔记、错题本、学情统计、打卡、任务、RAG 等）已成功命中有效结果，
     * 且用户未明确要求联网/实时外部核验时，跳过外部网页检索，避免对站内找资料等操作产生多余的 Bing/联网补调。
     */
    private boolean shouldSkipWebSearchForStationTools(
            AssistantPreparedResult prepared,
            String userMessage
    ) {
        if (AssistantWebSearchService.skipWebSearch(userMessage)) return true;
        if (prepared != null && StringUtils.hasText(prepared.reasoningJson())) {
            try {
                if (objectMapper.readTree(prepared.reasoningJson()).path("restrictSearch").asBoolean(false)) return true;
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                // 历史轨迹格式可能不完整，仍使用下方的站内工具检查。
            }
        }
        if (prepared == null || prepared.toolExecutions() == null || prepared.toolExecutions().isEmpty()) {
            return false;
        }
        if (AssistantWebSearchService.isExplicitWebSearchRequest(userMessage)) {
            return false;
        }
        return prepared.toolExecutions().stream()
                .filter(exec -> exec != null && StringUtils.hasText(exec.toolName()) && !"web.search".equals(exec.toolName()))
                .anyMatch(exec -> "SUCCESS".equals(AssistantToolExecutionSupport.resolveStepStatus(exec)));
    }

    private AssistantPreparedResult prepareWebSearch(
            AssistantPreparedResult prepared,
            AssistantMessageSendRequest request,
            Consumer<ToolStepEvent> stepListener) {
        if (webSearchService == null) return prepared;
        // 当前增强提示不参与检索词改写；只使用历史和用户原始问题。
        var history = prepared.messages().subList(0, Math.max(0, prepared.messages().size() - 1));
        String question = request.getContentText().trim();
        String query = webSearchService.planQuery(question, history, prepared.modelName());
        if (!StringUtils.hasText(query)) return prepared;
        String previewQuery = query.length() <= 36 ? query : query.substring(0, 36) + "…";
        AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search", "RUNNING",
                "正在检索：" + previewQuery, 2);
        try {
            // 保留原始问题用于核对结果主题，不能只按模型改写后的日期或泛化关键词判断搜索成功。
            AssistantWebSearchService.WebSearchOutcome outcome = webSearchService.search(query, question, prepared.modelName());
            if (outcome != null && outcome.toolExecution() != null) {
                AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                        AssistantToolExecutionSupport.resolveStepStatus(outcome.toolExecution()),
                        AssistantToolExecutionSupport.summarizeStepDetail(outcome.toolExecution()), 2);
            } else {
                AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                        "EMPTY", "未找到直接相关网页", 2);
            }
            return enrichPreparedWithWebSearch(prepared, outcome);
        } catch (RuntimeException exception) {
            AssistantToolExecutionSupport.emitStep(stepListener, "web-search", "web.search",
                    "FAILED", "联网检索暂时不可用", 2);
            throw exception;
        }
    }

    private AssistantPreparedResult enrichPreparedWithWebSearch(
            AssistantPreparedResult base,
            AssistantWebSearchService.WebSearchOutcome outcome
    ) {
        if (outcome == null) {
            return base;
        }
        List<AssistantTool.ToolExecutionResult> mergedTools = new ArrayList<>();
        if (base.toolExecutions() != null) {
            mergedTools.addAll(base.toolExecutions());
        }
        if (outcome.toolExecution() != null) {
            mergedTools.add(outcome.toolExecution());
        }
        String promptAddition = webSearchService.formatForPrompt(outcome);
        String nextSystemPrompt = StringUtils.hasText(promptAddition)
                ? (StringUtils.hasText(base.systemPrompt()) ? base.systemPrompt().trim() + "\n\n" + promptAddition : promptAddition)
                : base.systemPrompt();
        String webFallback = webSearchService.formatFallbackReply(outcome);
        String nextFallback = StringUtils.hasText(webFallback) ? webFallback : base.fallbackReply();
        return new AssistantPreparedResult(
                base.useModel() || webSearchService.canSynthesizeAnswer(),
                nextSystemPrompt,
                base.userPrompt(),
                nextFallback,
                base.reasoningJson(),
                base.toolPlanJson(),
                base.modelName(),
                mergedTools,
                base.usedMemories(),
                base.messages()
        );
    }

    private AssistantPreparedResult enrichPreparedWithNativeWebSearch(
            AssistantPreparedResult base,
            AiChatService.NativeWebSearchTrace trace
    ) {
        if (trace == null || (trace.items().isEmpty() && trace.queries().isEmpty())) {
            return base;
        }
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> serializedItems = new ArrayList<>();
        for (AiChatService.NativeWebSearchItem item : trace.items()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", item.title());
            row.put("url", item.url());
            row.put("snippet", item.snippet());
            row.put("source", item.source());
            row.put("publishedAt", item.publishedAt());
            row.put("pageRead", item.pageRead());
            serializedItems.add(row);
        }
        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("provider", trace.provider());
        resultPayload.put("queries", trace.queries());
        resultPayload.put("totalCandidates", trace.totalCandidates());
        resultPayload.put("count", trace.items().size());
        resultPayload.put("pagesRead", trace.pagesRead());
        resultPayload.put("items", serializedItems);

        Map<String, Object> argsPayload = new LinkedHashMap<>();
        argsPayload.put("provider", trace.provider());
        if (!trace.queries().isEmpty()) {
            argsPayload.put("query", String.join("；", trace.queries()));
        }

        String summary = "DeepSeek 原生联网搜索命中 " + trace.items().size() + " 条网页来源"
                + (trace.pagesRead() > 0 ? "，并阅读了 " + trace.pagesRead() + " 个页面" : "") + "。";

        AssistantTool.ToolExecutionResult webTool = new AssistantTool.ToolExecutionResult(
                "web.search",
                "SUCCESS",
                toSafeJson(argsPayload),
                toSafeJson(resultPayload),
                summary,
                null,
                now,
                now
        );

        List<AssistantTool.ToolExecutionResult> mergedTools = new ArrayList<>();
        if (base.toolExecutions() != null) {
            base.toolExecutions().stream()
                    .filter(existing -> !"web.search".equals(existing.toolName()))
                    .forEach(mergedTools::add);
        }
        mergedTools.add(webTool);

        return new AssistantPreparedResult(
                base.useModel(),
                base.systemPrompt(),
                base.userPrompt(),
                base.fallbackReply(),
                base.reasoningJson(),
                base.toolPlanJson(),
                base.modelName(),
                mergedTools,
                base.usedMemories(),
                base.messages()
        );
    }

    private String toSafeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ignored) {
            return "{}";
        }
    }
}
