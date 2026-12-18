package com.aiassistant.learning.service.security;

import com.aiassistant.learning.common.security.ClientIpResolver;
import com.aiassistant.learning.entity.SecurityAuditLog;
import com.aiassistant.learning.mapper.SecurityAuditLogMapper;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 安全审计服务：负责结构化记录并持久化关键安全事件（登录、锁定、限流、改密、重置密码、邮箱验证、全局 AI 配置变更）。
 * 审计落库失败时仅记告警日志，绝不阻断主业务流程。
 */
@Slf4j
@Service
public class SecurityAuditService {

    public static final String EVENT_LOGIN_SUCCESS = "LOGIN_SUCCESS";
    public static final String EVENT_LOGIN_FAILURE = "LOGIN_FAILURE";
    public static final String EVENT_LOGIN_LOCKED = "LOGIN_LOCKED";
    public static final String EVENT_REGISTER_SUCCESS = "REGISTER_SUCCESS";
    public static final String EVENT_PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String EVENT_PASSWORD_RESET_CODE_SENT = "PASSWORD_RESET_CODE_SENT";
    public static final String EVENT_PASSWORD_RESET_SUCCESS = "PASSWORD_RESET_SUCCESS";
    public static final String EVENT_EMAIL_CODE_SENT = "EMAIL_CODE_SENT";
    public static final String EVENT_EMAIL_VERIFIED = "EMAIL_VERIFIED";
    public static final String EVENT_RATE_LIMIT_BLOCKED = "RATE_LIMIT_BLOCKED";
    public static final String EVENT_GLOBAL_AI_CONFIG_UPDATED = "GLOBAL_AI_CONFIG_UPDATED";
    public static final String EVENT_ADMIN_USER_STATUS_UPDATED = "ADMIN_USER_STATUS_UPDATED";
    public static final String EVENT_ADMIN_USER_TOKENS_REVOKED = "ADMIN_USER_TOKENS_REVOKED";

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_FAILURE = "FAILURE";
    public static final String RESULT_BLOCKED = "BLOCKED";

    private static final int MAX_DETAIL_LENGTH = 500;
    private static final int MAX_USERNAME_LENGTH = 100;
    private static final int MAX_PATH_LENGTH = 255;

    private final SecurityAuditLogMapper auditLogMapper;

    public SecurityAuditService(SecurityAuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    public void record(String eventType, Long userId, String username, String result, String detail) {
        HttpServletRequest request = currentRequest();
        String clientIp = request != null ? ClientIpResolver.resolve(request) : null;
        String requestPath = request != null ? request.getRequestURI() : null;
        record(eventType, userId, username, clientIp, requestPath, result, detail);
    }

    public void record(
            String eventType,
            Long userId,
            String username,
            String clientIp,
            String requestPath,
            String result,
            String detail
    ) {
        String safeEvent = truncate(eventType, 50);
        String safeUser = truncate(username, MAX_USERNAME_LENGTH);
        String safeIp = truncate(clientIp, 64);
        String safePath = truncate(requestPath, MAX_PATH_LENGTH);
        String safeResult = truncate(result, 20);
        String safeDetail = truncate(detail, MAX_DETAIL_LENGTH);

        log.info(
                "[SECURITY_AUDIT] event={} result={} userId={} user={} ip={} path={} detail={}",
                safeEvent,
                safeResult,
                userId,
                safeUser,
                safeIp,
                safePath,
                safeDetail
        );

        try {
            SecurityAuditLog record = SecurityAuditLog.builder()
                    .eventType(safeEvent)
                    .userId(userId)
                    .username(safeUser)
                    .clientIp(safeIp)
                    .requestPath(safePath)
                    .result(safeResult)
                    .detail(safeDetail)
                    .createdAt(LocalDateTime.now())
                    .build();
            auditLogMapper.insert(record);
        } catch (Exception exception) {
            log.warn("安全审计日志持久化失败 event={} reason={}", safeEvent, exception.getMessage());
        }
    }

    public PageVO<SecurityAuditLog> pageLogs(long current, long size, String eventType, String result) {
        return pageLogs(current, size, eventType, result, null);
    }

    public PageVO<SecurityAuditLog> pageLogs(long current, long size, String eventType, String result, String keyword) {
        Page<SecurityAuditLog> page = new Page<>(Math.max(1L, current), Math.min(100L, Math.max(1L, size)));
        String trimmedKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        LambdaQueryWrapper<SecurityAuditLog> wrapper = new LambdaQueryWrapper<SecurityAuditLog>()
                .eq(StringUtils.hasText(eventType), SecurityAuditLog::getEventType, eventType == null ? null : eventType.trim())
                .eq(StringUtils.hasText(result), SecurityAuditLog::getResult, result == null ? null : result.trim())
                .and(trimmedKeyword != null, q -> q
                        .like(SecurityAuditLog::getUsername, trimmedKeyword)
                        .or()
                        .like(SecurityAuditLog::getClientIp, trimmedKeyword)
                        .or()
                        .like(SecurityAuditLog::getRequestPath, trimmedKeyword)
                        .or()
                        .like(SecurityAuditLog::getDetail, trimmedKeyword))
                .orderByDesc(SecurityAuditLog::getId);
        Page<SecurityAuditLog> resultPage = auditLogMapper.selectPage(page, wrapper);
        return PageVO.<SecurityAuditLog>builder()
                .current(resultPage.getCurrent())
                .size(resultPage.getSize())
                .total(resultPage.getTotal())
                .pages(resultPage.getPages())
                .records(resultPage.getRecords())
                .build();
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String sanitized = value.replace('\r', ' ').replace('\n', ' ').trim();
        return sanitized.length() <= maxLen ? sanitized : sanitized.substring(0, maxLen);
    }
}
