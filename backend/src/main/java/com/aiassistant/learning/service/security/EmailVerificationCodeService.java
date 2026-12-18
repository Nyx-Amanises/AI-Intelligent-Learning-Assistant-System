package com.aiassistant.learning.service.security;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.SecurityProtectionProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 邮箱验证码生命周期管理（生成、发送冷却、IP 频控、Redis 存储、错误次数熔断、一次性消费）。
 */
@Slf4j
@Service
public class EmailVerificationCodeService {

    public enum Purpose {
        PASSWORD_RESET("password-reset", "重置登录密码"),
        PASSWORD_CHANGE("password-change", "修改登录密码"),
        BIND_EMAIL("bind-email", "绑定联系邮箱"),
        EMAIL_REGISTER("email-register", "邮箱注册账号"),
        EMAIL_LOGIN("email-login", "邮箱验证码登录");

        private final String key;
        private final String label;

        Purpose(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public String key() {
            return key;
        }

        public String label() {
            return label;
        }
    }

    private static final String CODE_KEY_PREFIX = "ai:sec:email-code:";
    private static final String COOLDOWN_KEY_PREFIX = "ai:sec:email-cooldown:";
    private static final String ATTEMPTS_KEY_PREFIX = "ai:sec:email-attempts:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final SecurityProtectionProperties properties;
    private final RedisRateLimitService rateLimitService;
    private final EmailDeliveryService emailDeliveryService;

    /** Redis 不可用时的内存兜底存储，保证测试与单机降级时仍能正常走完验证码校验。 */
    private final Map<String, FallbackEntry> fallbackStore = new ConcurrentHashMap<>();

    public EmailVerificationCodeService(
            StringRedisTemplate redisTemplate,
            SecurityProtectionProperties properties,
            RedisRateLimitService rateLimitService,
            EmailDeliveryService emailDeliveryService
    ) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.rateLimitService = rateLimitService;
        this.emailDeliveryService = emailDeliveryService;
    }

    /**
     * 向目标邮箱发送 6 位数字验证码。
     *
     * @param purpose 用途
     * @param email 目标邮箱
     * @param clientIp 请求 IP（用于按小时限频防轰炸）
     * @return 发送结果（包含掩码邮箱、有效期和冷却秒数）
     */
    public SendResult sendCode(Purpose purpose, String email, String clientIp) {
        String normalizedEmail = normalizeEmail(email);
        int cooldownSeconds = Math.max(10, properties.getEmailCodeCooldownSeconds());
        int expireMinutes = Math.max(1, properties.getEmailCodeExpireMinutes());
        int ipHourlyLimit = Math.max(1, properties.getEmailCodeIpHourlyLimit());

        // 1. 按 IP 每小时总量频控，防止邮箱轰炸
        if (StringUtils.hasText(clientIp)) {
            RedisRateLimitService.RateLimitResult ipLimit = rateLimitService.tryAcquire(
                    "email-send:" + purpose.key() + ":ip:" + clientIp,
                    ipHourlyLimit,
                    3600
            );
            if (!ipLimit.allowed()) {
                throw new BusinessException(429, "发送验证码过于频繁，请稍后再试");
            }
        }

        // 2. 同一邮箱 60 秒冷却校验
        String cooldownKey = COOLDOWN_KEY_PREFIX + purpose.key() + ":" + normalizedEmail;
        long remainCooldown = remainingSeconds(cooldownKey);
        if (remainCooldown > 0) {
            throw new BusinessException(429, "验证码发送过于频繁，请 " + remainCooldown + " 秒后再试");
        }

        // 3. 生成 6 位随机验证码并发送
        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        emailDeliveryService.sendVerificationCode(normalizedEmail, purpose.label(), code, expireMinutes);

        // 4. 发送成功后再写入 Redis（避免发信失败却锁死冷却时间）
        String codeKey = CODE_KEY_PREFIX + purpose.key() + ":" + normalizedEmail;
        String attemptsKey = ATTEMPTS_KEY_PREFIX + purpose.key() + ":" + normalizedEmail;
        setValue(codeKey, code, expireMinutes * 60);
        setValue(cooldownKey, "1", cooldownSeconds);
        deleteKey(attemptsKey);

        return new SendResult(
                EmailDeliveryService.maskEmail(normalizedEmail),
                expireMinutes * 60,
                cooldownSeconds,
                emailDeliveryService.isRealMailEnabled()
        );
    }

    /**
     * 校验并一次性消费验证码；校验错误达到上限会立即作废该验证码。
     */
    public void verifyAndConsume(Purpose purpose, String email, String inputCode) {
        if (!StringUtils.hasText(inputCode) || !inputCode.trim().matches("\\d{6}")) {
            throw new BusinessException("请输入 6 位数字验证码");
        }
        String normalizedEmail = normalizeEmail(email);
        String codeKey = CODE_KEY_PREFIX + purpose.key() + ":" + normalizedEmail;
        String attemptsKey = ATTEMPTS_KEY_PREFIX + purpose.key() + ":" + normalizedEmail;

        String expectedCode = getValue(codeKey);
        if (!StringUtils.hasText(expectedCode)) {
            throw new BusinessException("验证码已过期或不存在，请重新获取");
        }

        boolean matched = MessageDigest.isEqual(
                expectedCode.getBytes(StandardCharsets.UTF_8),
                inputCode.trim().getBytes(StandardCharsets.UTF_8)
        );
        if (!matched) {
            int maxAttempts = Math.max(1, properties.getEmailCodeMaxVerifyAttempts());
            long failed = incrementAttempts(attemptsKey, Math.max(1, properties.getEmailCodeExpireMinutes()) * 60);
            if (failed >= maxAttempts) {
                deleteKey(codeKey);
                deleteKey(attemptsKey);
                throw new BusinessException("验证码错误次数过多已失效，请重新获取");
            }
            throw new BusinessException("验证码不正确，请检查后重试");
        }

        // 校验通过后立即删除，确保一次性使用
        deleteKey(codeKey);
        deleteKey(attemptsKey);
    }

    private String normalizeEmail(String email) {
        if (!StringUtils.hasText(email)) {
            throw new BusinessException("邮箱地址不能为空");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void setValue(String key, String value, int ttlSeconds) {
        try {
            redisTemplate.opsForValue().set(key, value, Duration.ofSeconds(ttlSeconds));
            return;
        } catch (Exception exception) {
            log.warn("Redis 写入验证码异常，降级本地内存 key={} reason={}", key, exception.getMessage());
        }
        fallbackStore.put(key, new FallbackEntry(value, System.currentTimeMillis() + ttlSeconds * 1000L));
    }

    private String getValue(String key) {
        try {
            return redisTemplate.opsForValue().get(key);
        } catch (Exception exception) {
            log.warn("Redis 读取验证码异常，降级本地内存 key={} reason={}", key, exception.getMessage());
            FallbackEntry entry = fallbackStore.get(key);
            if (entry == null) {
                return null;
            }
            if (entry.expiresAtMs <= System.currentTimeMillis()) {
                fallbackStore.remove(key);
                return null;
            }
            return entry.value;
        }
    }

    private long remainingSeconds(String key) {
        try {
            Long ttl = redisTemplate.getExpire(key);
            return ttl != null && ttl > 0 ? ttl : 0L;
        } catch (Exception exception) {
            FallbackEntry entry = fallbackStore.get(key);
            if (entry == null) {
                return 0L;
            }
            long remainMs = entry.expiresAtMs - System.currentTimeMillis();
            if (remainMs <= 0) {
                fallbackStore.remove(key);
                return 0L;
            }
            return Math.max(1L, (remainMs + 999L) / 1000L);
        }
    }

    private long incrementAttempts(String key, int ttlSeconds) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, Duration.ofSeconds(ttlSeconds));
            }
            return count == null ? 1L : count;
        } catch (Exception exception) {
            long now = System.currentTimeMillis();
            FallbackEntry updated = fallbackStore.compute(key, (k, existing) -> {
                if (existing == null || existing.expiresAtMs <= now) {
                    return new FallbackEntry("1", now + ttlSeconds * 1000L);
                }
                long next = Long.parseLong(existing.value) + 1L;
                return new FallbackEntry(String.valueOf(next), existing.expiresAtMs);
            });
            return Long.parseLong(updated.value);
        }
    }

    private void deleteKey(String key) {
        fallbackStore.remove(key);
        try {
            redisTemplate.delete(key);
        } catch (Exception exception) {
            log.debug("Redis 清理验证码键失败 key={} reason={}", key, exception.getMessage());
        }
    }

    private record FallbackEntry(String value, long expiresAtMs) {
    }

    public record SendResult(
            String maskedEmail,
            int expireSeconds,
            int cooldownSeconds,
            boolean realMailDelivered
    ) {
    }
}
