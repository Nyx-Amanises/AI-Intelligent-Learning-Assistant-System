package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.ai.AiConfigUpdateRequest;
import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.dto.ai.SummaryGenerateRequest;
import com.aiassistant.learning.dto.ai.SummaryUpdateRequest;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiQuestionService;
import com.aiassistant.learning.service.AiSummaryService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.aiassistant.learning.vo.ai.SummaryHistoryVO;
import com.aiassistant.learning.vo.ai.SummaryResultVO;
import com.aiassistant.learning.vo.question.QuestionScopeMetadataVO;
import com.aiassistant.learning.vo.question.QuestionSetDetailVO;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 同步能力接口。
 *
 * <p>这里提供 AI 配置读取/更新，以及直接生成资料摘要、题集等能力。
 * 和任务中心不同，这里的生成接口会在当前请求中直接执行并返回结果。</p>
 */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiQuestionService aiQuestionService;
    private final AiSummaryService aiSummaryService;
    private final AiConfigService aiConfigService;
    private final SecurityAuditService securityAuditService;
    private final AiChatService aiChatService;

    /**
     * 兼容历史测试的三参构造方法。
     */
    public AiController(
            AiQuestionService aiQuestionService,
            AiSummaryService aiSummaryService,
            AiConfigService aiConfigService
    ) {
        this(aiQuestionService, aiSummaryService, aiConfigService, null, null);
    }

    public AiController(
            AiQuestionService aiQuestionService,
            AiSummaryService aiSummaryService,
            AiConfigService aiConfigService,
            SecurityAuditService securityAuditService
    ) {
        this(aiQuestionService, aiSummaryService, aiConfigService, securityAuditService, null);
    }

    @Autowired
    public AiController(
            AiQuestionService aiQuestionService,
            AiSummaryService aiSummaryService,
            AiConfigService aiConfigService,
            SecurityAuditService securityAuditService,
            AiChatService aiChatService
    ) {
        this.aiQuestionService = aiQuestionService;
        this.aiSummaryService = aiSummaryService;
        this.aiConfigService = aiConfigService;
        this.securityAuditService = securityAuditService;
        this.aiChatService = aiChatService;
    }

    /**
     * 获取当前 AI 配置。
     *
     * @return AI 配置展示对象
     */
    @GetMapping("/config")
    public ApiResponse<AiConfigVO> getConfig() {
        return ApiResponse.success(aiConfigService.getConfig(UserContext.getCurrentUserId()));
    }

    /**
     * 更新全局共享 AI 配置（仅管理员可用）。
     *
     * @param request 前端提交的 AI 配置
     * @return 更新后的配置
     */
    @RequireAdmin
    @PutMapping("/config")
    public ApiResponse<AiConfigVO> updateConfig(@Valid @RequestBody AiConfigUpdateRequest request) {
        Long userId = UserContext.getCurrentUserId();
        AiConfigVO updated = aiConfigService.updateConfig(userId, request);
        if (securityAuditService != null) {
            securityAuditService.record(
                    SecurityAuditService.EVENT_GLOBAL_AI_CONFIG_UPDATED,
                    userId,
                    "user#" + userId,
                    SecurityAuditService.RESULT_SUCCESS,
                    "管理员更新共享 AI 配置 mockMode=" + updated.getMockMode() + " model=" + updated.getDefaultModel()
            );
        }
        return ApiResponse.success("AI 配置已更新", updated);
    }

    @RequireAdmin
    @DeleteMapping("/config")
    public ApiResponse<AiConfigVO> clearConfig() {
        return ApiResponse.success("已重置个人残留 AI 配置", aiConfigService.clearUserConfig(UserContext.getCurrentUserId()));
    }

    @RequireAdmin
    @GetMapping("/config/global")
    public ApiResponse<AiConfigVO> getGlobalConfig() {
        return ApiResponse.success(aiConfigService.getGlobalConfig(UserContext.getCurrentUserId()));
    }

    @RequireAdmin
    @PutMapping("/config/global")
    public ApiResponse<AiConfigVO> updateGlobalConfig(@Valid @RequestBody AiConfigUpdateRequest request) {
        Long userId = UserContext.getCurrentUserId();
        AiConfigVO updated = aiConfigService.updateGlobalConfig(userId, request);
        if (securityAuditService != null) {
            securityAuditService.record(
                    SecurityAuditService.EVENT_GLOBAL_AI_CONFIG_UPDATED,
                    userId,
                    "user#" + userId,
                    SecurityAuditService.RESULT_SUCCESS,
                    "管理员更新共享 AI 配置 mockMode=" + updated.getMockMode() + " model=" + updated.getDefaultModel()
            );
        }
        return ApiResponse.success("共享 AI 配置已更新", updated);
    }

    /**
     * 管理员使用当前已保存的共享对话配置执行一次轻量连通性测试，便于快速定位 404/401/模型名问题。
     */
    @RequireAdmin
    @RateLimit(key = "ai:config-test", maxRequests = 10, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "测试过于频繁，请稍后再试")
    @PostMapping("/config/test-chat")
    public ApiResponse<Map<String, Object>> testGlobalChatConnection() {
        if (aiChatService == null) {
            throw new BusinessException(500, "对话测试服务不可用");
        }
        Long userId = UserContext.getCurrentUserId();
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig(userId);
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能当前已关闭，请先在基础设置中切换为「真实模型」并保存");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            throw new BusinessException("当前处于演示模式，请先切换为「真实模型」并保存后再测试连接");
        }
        if (!StringUtils.hasText(config.defaultModel())) {
            throw new BusinessException("尚未配置对话模型名称");
        }
        URI target = OutboundUrlGuard.joinUrl(config.baseUrl(), config.chatPath(), "对话服务地址");
        long startedAt = System.currentTimeMillis();
        String reply = aiChatService.chat(
                "你是一个连通性测试助手，请仅回复 OK。",
                "ping",
                config.defaultModel(),
                0.0
        );
        long latencyMs = Math.max(1L, System.currentTimeMillis() - startedAt);
        String preview = reply == null ? "" : reply.trim();
        if (preview.length() > 80) {
            preview = preview.substring(0, 80) + "…";
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("endpoint", target.toString());
        result.put("model", config.defaultModel());
        result.put("latencyMs", latencyMs);
        result.put("replyPreview", preview);
        return ApiResponse.success("对话模型连接成功", result);
    }

    /**
     * 为指定资料生成摘要。
     *
     * @param id 资料 ID
     * @param request 摘要生成参数
     * @return 摘要生成结果
     */
    @RateLimit(key = "ai:summary-sync", maxRequests = 10, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "AI 总结请求过于频繁，请稍后再试")
    @PostMapping("/material/{id}/summary")
    public ApiResponse<SummaryResultVO> generateSummary(
            @PathVariable Long id,
            @Valid @RequestBody SummaryGenerateRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(aiSummaryService.generateMaterialSummary(userId, id, request));
    }

    /**
     * 获取指定资料最近一次摘要。
     *
     * @param id 资料 ID
     * @return 最近一次摘要结果
     */
    @GetMapping("/material/{id}/latest-summary")
    public ApiResponse<SummaryResultVO> latestSummary(@PathVariable Long id) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(aiSummaryService.getLatestMaterialSummary(userId, id));
    }

    /**
     * 获取指定资料的摘要历史。
     *
     * @param id 资料 ID
     * @return 摘要历史列表
     */
    @GetMapping("/material/{id}/summary-history")
    public ApiResponse<List<SummaryHistoryVO>> summaryHistory(@PathVariable Long id) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(aiSummaryService.listMaterialSummaries(userId, id));
    }

    /**
     * 获取当前用户所有资料的摘要历史。
     *
     * @return 摘要历史列表
     */
    @GetMapping("/summary-history")
    public ApiResponse<List<SummaryHistoryVO>> allSummaryHistory() {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(aiSummaryService.listAllSummaries(userId));
    }

    @PutMapping("/summaries/{id}")
    public ApiResponse<Void> updateSummary(@PathVariable Long id, @Valid @RequestBody SummaryUpdateRequest request) {
        aiSummaryService.updateSummary(UserContext.getCurrentUserId(), id, request);
        return ApiResponse.success(null);
    }

    @DeleteMapping("/summaries/{id}")
    public ApiResponse<Void> deleteSummary(@PathVariable Long id) {
        aiSummaryService.deleteSummary(UserContext.getCurrentUserId(), id);
        return ApiResponse.success(null);
    }

    /** 获取当前用户资料中的候选出题知识点。 */
    @GetMapping("/material/{id}/knowledge-points")
    public ApiResponse<List<String>> knowledgePoints(@PathVariable Long id) {
        return ApiResponse.success(aiQuestionService.listKnowledgePoints(UserContext.getCurrentUserId(), id));
    }

    /** 获取当前用户资料的出题范围元数据（页码区间与章节目录）。 */
    @GetMapping("/material/{id}/question-scope")
    public ApiResponse<QuestionScopeMetadataVO> questionScope(@PathVariable Long id) {
        return ApiResponse.success(aiQuestionService.getQuestionScopeMetadata(UserContext.getCurrentUserId(), id));
    }

    /** 为指定资料生成题集。 */
    @RateLimit(key = "ai:question-set-sync", maxRequests = 10, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "AI 出题请求过于频繁，请稍后再试")
    @PostMapping("/material/{id}/question-set")
    public ApiResponse<QuestionSetDetailVO> generateQuestionSet(
            @PathVariable Long id,
            @Valid @RequestBody QuestionGenerateRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(aiQuestionService.generateQuestionSet(userId, id, request));
    }
}
