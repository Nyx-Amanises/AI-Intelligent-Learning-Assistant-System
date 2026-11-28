package com.aiassistant.learning.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明式接口限流注解，由 {@link com.aiassistant.learning.interceptor.RateLimitInterceptor} 基于 Redis 执行固定窗口频控。
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /** 业务限流场景标识（用于 Redis key 前缀与审计日志）。 */
    String key();

    /** 窗口期内允许的最大请求次数。 */
    int maxRequests();

    /** 限流窗口时长（秒）。 */
    int windowSeconds();

    /** 限流维度：按客户端 IP、按已登录用户、或同时按用户与 IP 限流。 */
    Scope scope() default Scope.IP;

    /** 触发限流时返回给前端的友好提示。 */
    String message() default "操作过于频繁，请稍后再试";

    enum Scope {
        IP,
        USER,
        USER_OR_IP
    }
}
