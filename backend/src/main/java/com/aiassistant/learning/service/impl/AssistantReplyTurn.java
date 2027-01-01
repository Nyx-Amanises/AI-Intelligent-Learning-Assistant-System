package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantAgentResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantPreparedResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.ToolStepEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.StringUtils;

/** 每个请求独享的增量回复和工具轨迹。连接中断时只保存已成功推送的正文。 */
final class AssistantReplyTurn {
    private static final String INTERRUPTED_REPLY_MARKER = "（回答已停止）";
    private final ObjectMapper objectMapper;
    private final AssistantStreamEvents events;
    private final long turnStartMs;
    private final Map<String, ToolStepEvent> steps = new LinkedHashMap<>();
    private final StringBuilder answer = new StringBuilder();
    private final StringBuilder thinking = new StringBuilder();
    private long thinkingStartMs;
    private long thinkingEndMs;
    private AssistantPreparedResult prepared;

    AssistantReplyTurn(ObjectMapper objectMapper, String modelName, long turnStartMs, AssistantStreamEvents events) {
        this.objectMapper = objectMapper;
        this.turnStartMs = turnStartMs;
        this.events = events;
        // 首包或规划过程中也可能断开，此时还没有工具结果。
        this.prepared = new AssistantPreparedResult(false, "", "", "", "{}", "{}", modelName,
                List.of(), List.of(), List.of());
    }

    boolean streaming() {
        return events != null;
    }

    void prepared(AssistantPreparedResult result) {
        prepared = result;
    }

    void trace(AssistantPreparedResult result) {
        if (streaming()) events.trace(result);
    }

    void step(ToolStepEvent step) {
        if (step == null || !StringUtils.hasText(step.stepId())) return;
        // 同一步骤从进行中到完成原地更新，保留首次出现顺序。
        steps.put(step.stepId(), step);
        if (streaming()) events.step(step);
    }

    void appendAnswer(String delta) {
        finishThinking();
        if (delta == null || delta.isEmpty()) return;
        if (streaming()) events.delta(delta);
        answer.append(delta);
    }

    void appendThinking(String delta) {
        if (!streaming() && (delta == null || delta.isEmpty())) return;
        if (thinkingStartMs == 0L) thinkingStartMs = System.currentTimeMillis();
        if (delta == null || delta.isEmpty()) return;
        thinking.append(delta);
        if (streaming()) events.reasoning(delta);
    }

    void appendFallback(String reply) {
        if (!StringUtils.hasText(reply)) return;
        if (!streaming()) {
            answer.append(reply);
            return;
        }
        for (int start = 0; start < reply.length(); start += 16) {
            String chunk = reply.substring(start, Math.min(reply.length(), start + 16));
            events.delta(chunk);
            answer.append(chunk);
        }
    }

    private void finishThinking() {
        if (thinkingStartMs > 0L && thinkingEndMs == 0L) thinkingEndMs = System.currentTimeMillis();
    }

    String completeAnswer() {
        finishThinking();
        String reply = answer.toString().trim();
        if (!StringUtils.hasText(reply) && !prepared.useModel()) reply = prepared.fallbackReply();
        if (!StringUtils.hasText(reply)) throw new BusinessException("AI 返回内容为空");
        return reply;
    }

    AssistantAgentResult completed(String reply) {
        // 同步接口保留编排器上报的状态，流式结束时收拢仍在运行的步骤。
        return result(reply, reasoningJson(streaming() ? "SUCCESS" : null));
    }

    AssistantAgentResult interrupted() {
        finishThinking();
        String partial = answer.toString().trim();
        String displayed = StringUtils.hasText(partial) ? partial + "\n\n" + INTERRUPTED_REPLY_MARKER
                : INTERRUPTED_REPLY_MARKER;
        return result(displayed, reasoningJson("SKIPPED"));
    }

    AssistantAgentResult failed(String error) {
        String reply = "这次调用失败了：" + (StringUtils.hasText(error) ? error : "助手流式生成失败");
        return result(reply, prepared.reasoningJson());
    }

    private AssistantAgentResult result(String reply, String reasoningJson) {
        return new AssistantAgentResult(reply, reasoningJson, prepared.toolPlanJson(), prepared.modelName(),
                prepared.toolExecutions(), prepared.usedMemories());
    }

    private String reasoningJson(String runningFallback) {
        long duration = Math.max(0L, System.currentTimeMillis() - turnStartMs);
        String baseReasoningJson = prepared.reasoningJson();
        Map<String, Object> merged = new LinkedHashMap<>();
        if (StringUtils.hasText(baseReasoningJson)) {
            try {
                JsonNode existing = objectMapper.readTree(baseReasoningJson);
                if (existing != null && existing.isObject()) {
                    existing.fields().forEachRemaining(entry -> merged.put(entry.getKey(), entry.getValue()));
                }
            } catch (Exception ignored) {
                merged.put("raw", baseReasoningJson);
            }
        }
        String thinkingText = thinking.toString().trim();
        if (StringUtils.hasText(thinkingText)) {
            merged.put("thinkingText", thinkingText);
            merged.put("thinkingSource", "PROVIDER");
            if (thinkingStartMs > 0L) {
                merged.put("thinkingDurationMs", Math.max(0L, thinkingEndMs - thinkingStartMs));
            }
        }
        merged.put("totalDurationMs", duration);
        if (!steps.isEmpty()) {
            List<Map<String, Object>> serialized = new ArrayList<>(steps.size());
            for (ToolStepEvent step : steps.values()) {
                var fields = AssistantStreamEvents.stepFields(step);
                if (runningFallback != null && "RUNNING".equalsIgnoreCase(step.status())) {
                    fields.put("status", runningFallback);
                    if ("SKIPPED".equals(runningFallback)) fields.put("detail", "已中断");
                }
                serialized.add(fields);
            }
            merged.put("toolSteps", serialized);
        }
        try {
            return objectMapper.writeValueAsString(merged);
        } catch (Exception ignored) {
            return baseReasoningJson;
        }
    }
}
