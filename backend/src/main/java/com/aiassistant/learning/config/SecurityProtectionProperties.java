package com.aiassistant.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 安全与限流、邮箱发信配置属性。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.security")
public class SecurityProtectionProperties {

    /** 是否启用基于 Redis 的接口限流与登录防爆破。 */
    private boolean rateLimitEnabled = true;

    /** 连续登录失败触发锁定的最大次数。 */
    private int loginMaxFailures = 5;

    /** 登录失败计数与锁定时长（分钟）。 */
    private int loginLockMinutes = 15;

    /** 邮箱验证码有效期（分钟）。 */
    private int emailCodeExpireMinutes = 5;

    /** 同一邮箱发送验证码的冷却时间（秒）。 */
    private int emailCodeCooldownSeconds = 60;

    /** 同一 IP 每小时最多发送验证码次数。 */
    private int emailCodeIpHourlyLimit = 20;

    /** 单条验证码允许的最大校验错误次数，超过后立即作废。 */
    private int emailCodeMaxVerifyAttempts = 5;

    /**
     * 是否信任反向代理透传的 X-Real-IP / X-Forwarded-For 请求头。
     * 即使开启，也仅在直连 remoteAddr 属于本机或内网代理网段时才采信代理头，防止公网直连伪造 IP 绕过限流。
     */
    private boolean trustProxyHeaders = true;

    /** 邮件配置。 */
    private Mail mail = new Mail();

    @Data
    public static class Mail {
        /** 是否开启真实 SMTP 发信；false 时仅记录日志（便于本地开发与测试）。 */
        private boolean enabled = false;
        /** 发件人邮箱地址。 */
        private String from = "";
        /** 发件人显示名称。 */
        private String fromName = "星阅 · AI 智能学习助手";
    }
}
