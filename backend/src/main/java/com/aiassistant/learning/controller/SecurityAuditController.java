package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.entity.SecurityAuditLog;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.vo.page.PageVO;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员安全审计日志查询接口。
 */
@Validated
@RequireAdmin
@RestController
@RequestMapping("/api/admin/security-audit")
public class SecurityAuditController {

    private final SecurityAuditService securityAuditService;

    public SecurityAuditController(SecurityAuditService securityAuditService) {
        this.securityAuditService = securityAuditService;
    }

    @GetMapping("/page")
    public ApiResponse<PageVO<SecurityAuditLog>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为1") Long current,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页条数最小为1")
            @Max(value = 100, message = "每页条数最大为100") Long size,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String keyword
    ) {
        return ApiResponse.success(securityAuditService.pageLogs(current, size, eventType, result, keyword));
    }
}
