package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.AssistantPreparedResult;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator.ToolStepEvent;
import com.aiassistant.learning.vo.assistant.AssistantChatReplyVO;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 单个 SSE 连接的事件格式与发送异常处理。 */
final class AssistantStreamEvents {
    private final SseEmitter emitter;
    private final AssistantSessionViews views;

    AssistantStreamEvents(SseEmitter emitter, AssistantSessionViews views) {
        this.emitter = emitter;
        this.views = views;
    }

    void session(AssistantSession session, AssistantMessage userMessage) {
        send(views.buildSessionEventPayload(session, userMessage));
    }

    void trace(AssistantPreparedResult prepared) {
        send(views.buildTraceEventPayload(prepared));
    }

    void step(ToolStepEvent step) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "tool_step");
        payload.putAll(stepFields(step));
        send(payload);
    }

    /** 流式步骤和历史轨迹使用相同字段，后者不携带 SSE 事件类型。 */
    static Map<String, Object> stepFields(ToolStepEvent step) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("stepId", step.stepId());
        payload.put("toolName", step.toolName());
        payload.put("label", step.label());
        payload.put("status", step.status());
        payload.put("detail", step.detail() == null ? "" : step.detail());
        payload.put("round", step.round());
        return payload;
    }

    void delta(String delta) {
        send(Map.of("type", "delta", "delta", delta));
    }

    void reasoning(String delta) {
        send(Map.of("type", "reasoning_delta", "delta", delta, "source", "PROVIDER"));
    }

    void done(AssistantChatReplyVO reply) {
        send(Map.of("type", "done", "reply", reply));
        emitter.complete();
    }

    private void send(Object payload) {
        try {
            emitter.send(SseEmitter.event().data(payload, MediaType.APPLICATION_JSON));
        } catch (Exception exception) {
            // 推送失败几乎都意味着前端已经断开（停止生成、关闭页面等），按中止处理。
            throw new AiStreamAbortedException("SSE 推送失败: " + resolveStreamErrorMessage(exception), exception);
        }
    }

    /**
     * 推送 SSE 错误事件。
     */
    void error(String message) {
        try {
            emitter.send(SseEmitter.event().data(Map.of("type", "error", "message", message), MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (Exception ignored) {
            emitter.completeWithError(new RuntimeException(message));
        }
    }

    /**
     * 提取适合展示给用户的流式错误信息。
     */
    static String resolveStreamErrorMessage(Throwable throwable) {
        if (throwable instanceof BusinessException businessException) {
            return businessException.getMessage();
        }
        if (throwable != null && StringUtils.hasText(throwable.getMessage())) {
            return throwable.getMessage().trim();
        }
        return "助手流式生成失败";
    }

    /**
     * 关闭一个可能已经被客户端断开的 emitter。
     */
    void completeQuietly() {
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // emitter 已经结束时会抛出异常，忽略即可。
        }
    }
}
