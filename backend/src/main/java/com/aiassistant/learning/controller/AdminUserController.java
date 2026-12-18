package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.user.AdminUserStatusRequest;
import com.aiassistant.learning.service.AdminUserService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.user.AdminUserStatsVO;
import com.aiassistant.learning.vo.user.AdminUserVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员用户管理接口：分页查询用户、概览统计、账号启停、强制下线。
 */
@Validated
@RequireAdmin
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping("/page")
    public ApiResponse<PageVO<AdminUserVO>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为1") Long current,
            @RequestParam(defaultValue = "15") @Min(value = 1, message = "每页条数最小为1")
            @Max(value = 100, message = "每页条数最大为100") Long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String roleCode,
            @RequestParam(required = false) Integer status
    ) {
        return ApiResponse.success(adminUserService.pageUsers(current, size, keyword, roleCode, status));
    }

    @GetMapping("/stats")
    public ApiResponse<AdminUserStatsVO> stats() {
        return ApiResponse.success(adminUserService.getStats());
    }

    @PutMapping("/{userId}/status")
    public ApiResponse<AdminUserVO> updateStatus(
            @PathVariable @Min(value = 1, message = "用户 ID 无效") Long userId,
            @Valid @RequestBody AdminUserStatusRequest request
    ) {
        Long operatorId = UserContext.getCurrentUserId();
        AdminUserVO updated = adminUserService.updateUserStatus(operatorId, userId, request);
        String msg = Integer.valueOf(0).equals(updated.getStatus()) ? "已禁用该账号并使其历史令牌失效" : "已重新启用该账号";
        return ApiResponse.success(msg, updated);
    }

    @PostMapping("/{userId}/force-logout")
    public ApiResponse<Void> forceLogout(@PathVariable @Min(value = 1, message = "用户 ID 无效") Long userId) {
        Long operatorId = UserContext.getCurrentUserId();
        adminUserService.forceLogout(operatorId, userId);
        return ApiResponse.success("已强制该用户下线，旧登录令牌已全部失效", null);
    }
}
