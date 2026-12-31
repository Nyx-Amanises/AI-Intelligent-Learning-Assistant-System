package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RateLimit;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.assistant.AssistantMessageFeedbackRequest;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.dto.assistant.AssistantSessionCreateRequest;
import com.aiassistant.learning.dto.assistant.AssistantSessionPinRequest;
import com.aiassistant.learning.dto.assistant.AssistantSessionRenameRequest;
import com.aiassistant.learning.service.AssistantService;
import com.aiassistant.learning.vo.assistant.AssistantChatReplyVO;
import com.aiassistant.learning.vo.assistant.AssistantMessageVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionDetailVO;
import com.aiassistant.learning.vo.assistant.AssistantSessionPageVO;
import com.aiassistant.learning.vo.page.PageVO;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 智能助手会话接口。
 *
 * <p>前端和智能助手的所有聊天操作都从这里进入，包括创建会话、发送消息、流式回复和删除会话。</p>
 */
@Validated
@RestController
@RequestMapping("/api/assistant/sessions")
public class AssistantController {

    /** 单页最大条数，避免通过 size 参数一次拉取全表。 */
    private static final long MAX_PAGE_SIZE = 100;

    /** 智能助手业务服务。 */
    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    /**
     * 创建一个新的助手会话。
     */
    @PostMapping
    public ApiResponse<AssistantSessionDetailVO> createSession(@Valid @RequestBody AssistantSessionCreateRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("创建会话成功", assistantService.createSession(userId, request));
    }

    /**
     * 分页查询当前用户的助手会话列表。
     */
    @GetMapping("/page")
    public ApiResponse<PageVO<AssistantSessionPageVO>> pageSessions(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为1") Long current,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数最小为1")
            @Max(value = MAX_PAGE_SIZE, message = "每页条数最大为" + MAX_PAGE_SIZE) Long size
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(assistantService.pageSessions(userId, current, size));
    }

    @GetMapping("/reader-latest")
    public ApiResponse<AssistantSessionDetailVO> getLatestReaderSession(
            @RequestParam(required = false) Long materialId,
            @RequestParam(required = false) Long resourceId
    ) {
        return ApiResponse.success(assistantService.getLatestReaderSession(UserContext.getCurrentUserId(), materialId, resourceId));
    }

    /**
     * 查询会话详情，包含最近若干条消息。
     */
    @GetMapping("/{sessionId}")
    public ApiResponse<AssistantSessionDetailVO> getSessionDetail(
            @PathVariable Long sessionId,
            @RequestParam(defaultValue = "30") Integer messageLimit,
            @RequestParam(required = false) @jakarta.validation.constraints.Positive Long beforeMessageId
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(beforeMessageId == null
                ? assistantService.getSessionDetail(userId, sessionId, messageLimit)
                : assistantService.getSessionDetail(userId, sessionId, messageLimit, beforeMessageId));
    }

    /**
     * 修改当前用户自己的助手会话标题。
     */
    @PutMapping("/{sessionId}/title")
    public ApiResponse<AssistantSessionDetailVO> renameSession(
            @PathVariable Long sessionId,
            @Valid @RequestBody AssistantSessionRenameRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("修改会话名称成功", assistantService.renameSession(userId, sessionId, request.getTitle()));
    }

    /**
     * 修改当前用户自己的助手会话置顶状态。
     */
    @PutMapping("/{sessionId}/pinned")
    public ApiResponse<AssistantSessionDetailVO> updateSessionPinned(
            @PathVariable Long sessionId,
            @Valid @RequestBody AssistantSessionPinRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        boolean pinned = Boolean.TRUE.equals(request.getPinned());
        String message = pinned ? "会话已置顶" : "已取消置顶";
        return ApiResponse.success(message, assistantService.updateSessionPinned(userId, sessionId, pinned));
    }

    /**
     * 发送一条普通非流式消息，等待助手完整回复后返回。
     */
    @RateLimit(key = "ai:assistant-chat", maxRequests = 20, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "助手提问过于频繁，请稍后再试")
    @PostMapping("/{sessionId}/messages")
    public ApiResponse<AssistantChatReplyVO> sendMessage(
            @PathVariable Long sessionId,
            @Valid @RequestBody AssistantMessageSendRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(assistantService.sendMessage(userId, sessionId, request));
    }

    /**
     * 发送流式消息，后端通过 SSE 持续推送助手回复片段。
     */
    @RateLimit(key = "ai:assistant-stream", maxRequests = 20, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "助手流式对话过于频繁，请稍后再试")
    @PostMapping(path = "/{sessionId}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamMessage(
            @PathVariable Long sessionId,
            @Valid @RequestBody AssistantMessageSendRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        SseEmitter emitter = assistantService.streamMessage(userId, sessionId, request);
        // 直连后端或经其他反向代理时，也明确要求逐事件转发，避免缓存或压缩合并消息。
        return ResponseEntity.ok()
                .header("X-Accel-Buffering", "no")
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
                .body(emitter);
    }

    /**
     * 更新当前用户指定助手消息的点赞/点踩反馈。
     */
    @PutMapping("/{sessionId}/messages/{messageId}/feedback")
    public ApiResponse<AssistantMessageVO> updateMessageFeedback(
            @PathVariable Long sessionId,
            @PathVariable Long messageId,
            @Valid @RequestBody AssistantMessageFeedbackRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        AssistantMessageVO updated = assistantService.updateMessageFeedback(
                userId, sessionId, messageId, request.getFeedback());
        String msg = "UP".equals(updated.getFeedback())
                ? "感谢点赞反馈"
                : "DOWN".equals(updated.getFeedback()) ? "已记录反馈，我们会继续优化" : "已取消反馈";
        return ApiResponse.success(msg, updated);
    }

    /**
     * 删除当前用户自己的助手会话。
     */
    @DeleteMapping("/{sessionId}")
    public ApiResponse<Void> deleteSession(@PathVariable Long sessionId) {
        Long userId = UserContext.getCurrentUserId();
        assistantService.deleteSession(userId, sessionId);
        return ApiResponse.success("删除会话成功", null);
    }
}
