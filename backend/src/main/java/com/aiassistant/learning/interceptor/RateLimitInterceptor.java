package com.aiassistant.learning.interceptor;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.ClientIpResolver;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.service.security.RedisRateLimitService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 声明式 Redis 限流拦截器。
 *
 * <p>注册顺序在 {@link AuthInterceptor} 之后，因此既能对匿名认证接口按 IP 限流，
 * 也能对已登录的 AI 生成 / 流式对话接口按用户 ID 限流。</p>
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RedisRateLimitService rateLimitService;
    private final SecurityAuditService auditService;

    public RateLimitInterceptor(
            RedisRateLimitService rateLimitService,
            SecurityAuditService auditService
    ) {
        this.rateLimitService = rateLimitService;
        this.auditService = auditService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || !(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RateLimit rateLimit = resolveAnnotation(handlerMethod);
        if (rateLimit == null) {
            return true;
        }

        String clientIp = ClientIpResolver.resolve(request);
        Long userId = UserContext.getCurrentUserId();
        String subject = resolveSubject(rateLimit.scope(), userId, clientIp);
        String bizKey = rateLimit.key() + ":" + subject;

        RedisRateLimitService.RateLimitResult result = rateLimitService.tryAcquire(
                bizKey,
                rateLimit.maxRequests(),
                rateLimit.windowSeconds()
        );
        if (!result.allowed()) {
            response.setHeader("Retry-After", String.valueOf(result.retryAfterSeconds()));
            auditService.record(
                    SecurityAuditService.EVENT_RATE_LIMIT_BLOCKED,
                    userId,
                    userId == null ? clientIp : "user#" + userId,
                    clientIp,
                    request.getRequestURI(),
                    SecurityAuditService.RESULT_BLOCKED,
                    "key=" + rateLimit.key() + " count=" + result.currentCount() + "/" + rateLimit.maxRequests()
                            + " retryAfter=" + result.retryAfterSeconds() + "s"
            );
            throw new BusinessException(429, rateLimit.message() + "（请 " + result.retryAfterSeconds() + " 秒后重试）");
        }
        return true;
    }

    private RateLimit resolveAnnotation(HandlerMethod handlerMethod) {
        RateLimit methodAnnotation = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getMethod(), RateLimit.class);
        if (methodAnnotation != null) {
            return methodAnnotation;
        }
        return AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getBeanType(), RateLimit.class);
    }

    private String resolveSubject(RateLimit.Scope scope, Long userId, String clientIp) {
        return switch (scope) {
            case IP -> "ip:" + clientIp;
            case USER -> userId != null ? "uid:" + userId : "ip:" + clientIp;
            case USER_OR_IP -> userId != null ? "uid:" + userId : "ip:" + clientIp;
        };
    }
}
