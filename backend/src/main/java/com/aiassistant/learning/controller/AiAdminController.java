package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.ai.AiModelProfileRequest;
import com.aiassistant.learning.service.AiModelProfileService;
import com.aiassistant.learning.service.AiUsageAnalyticsService;
import com.aiassistant.learning.vo.ai.AiModelProfileVO;
import com.aiassistant.learning.vo.ai.AiUsageLogVO;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.aiassistant.learning.vo.ai.AiUserUsageVO;
import com.aiassistant.learning.vo.page.PageVO;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员专属 AI 配置中心接口：多套模型/API Key 档案管理、全站真实 AI 用量看板与分页调用日志。
 */
@RequireAdmin
@RestController
@RequestMapping("/api/ai/admin")
@RequiredArgsConstructor
public class AiAdminController {

    private final AiModelProfileService profileService;
    private final AiUsageAnalyticsService usageAnalyticsService;

    @GetMapping("/profiles")
    public ApiResponse<List<AiModelProfileVO>> listProfiles(
            @RequestParam(required = false) String profileType
    ) {
        return ApiResponse.success(profileService.listProfiles(UserContext.getCurrentUserId(), profileType));
    }

    @PostMapping("/profiles")
    public ApiResponse<AiModelProfileVO> createProfile(@Valid @RequestBody AiModelProfileRequest request) {
        return ApiResponse.success("配置档案已创建", profileService.createProfile(UserContext.getCurrentUserId(), request));
    }

    @PutMapping("/profiles/{id}")
    public ApiResponse<AiModelProfileVO> updateProfile(
            @PathVariable Long id,
            @Valid @RequestBody AiModelProfileRequest request
    ) {
        return ApiResponse.success("配置档案已更新", profileService.updateProfile(UserContext.getCurrentUserId(), id, request));
    }

    @PutMapping("/profiles/{id}/toggle")
    public ApiResponse<AiModelProfileVO> toggleProfile(
            @PathVariable Long id,
            @RequestBody Map<String, Boolean> body
    ) {
        boolean enabled = body != null && Boolean.TRUE.equals(body.get("enabled"));
        return ApiResponse.success(enabled ? "已启用配置" : "已停用配置",
                profileService.toggleProfile(UserContext.getCurrentUserId(), id, enabled));
    }

    @PostMapping("/profiles/{id}/activate")
    public ApiResponse<AiModelProfileVO> activateProfile(@PathVariable Long id) {
        return ApiResponse.success("已切换为当前生效配置", profileService.activateProfile(UserContext.getCurrentUserId(), id));
    }

    @DeleteMapping("/profiles/{id}")
    public ApiResponse<Void> deleteProfile(@PathVariable Long id) {
        profileService.deleteProfile(UserContext.getCurrentUserId(), id);
        return ApiResponse.success("配置档案已删除", null);
    }

    @RateLimit(key = "ai:profile-test", maxRequests = 12, windowSeconds = 60, scope = RateLimit.Scope.USER, message = "测试过于频繁，请稍后再试")
    @PostMapping("/profiles/{id}/test")
    public ApiResponse<Map<String, Object>> testProfile(@PathVariable Long id) {
        return ApiResponse.success("连通性测试成功", profileService.testProfileConnection(UserContext.getCurrentUserId(), id));
    }

    @GetMapping("/usage/overview")
    public ApiResponse<AiUsageOverviewVO> getUsageOverview(
            @RequestParam(required = false) Integer days,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String bizScene,
            @RequestParam(required = false) String callType,
            @RequestParam(required = false) String status
    ) {
        return ApiResponse.success(usageAnalyticsService.getOverview(
                days, startDate, endDate, modelName, bizScene, callType, status));
    }

    @GetMapping("/usage/logs")
    public ApiResponse<PageVO<AiUsageLogVO>> pageUsageLogs(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "15") long size,
            @RequestParam(required = false) Integer days,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String bizScene,
            @RequestParam(required = false) String callType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long userId
    ) {
        return ApiResponse.success(usageAnalyticsService.pageLogs(
                current, size, days, startDate, endDate, modelName, bizScene, callType, status, keyword, userId));
    }

    @GetMapping("/usage/users")
    public ApiResponse<PageVO<AiUserUsageVO>> pageUserUsage(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "15") long size,
            @RequestParam(required = false) Integer days,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String bizScene,
            @RequestParam(required = false) String callType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "tokens") String sortBy
    ) {
        return ApiResponse.success(usageAnalyticsService.pageUserUsage(
                current, size, days, startDate, endDate, modelName, bizScene, callType, status, keyword, sortBy));
    }
}
