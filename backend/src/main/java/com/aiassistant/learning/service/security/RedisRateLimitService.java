package com.aiassistant.learning.service.security;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.SecurityProtectionProperties;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 基于 Redis Lua 脚本的原子限流与登录防爆破服务。
 *
 * <p>优先使用 Redis 保证多实例一致性与自动过期；若本地开发/测试环境 Redis 暂不可用，
 * 自动降级为进程内内存滑动窗口（fail-safe，不放任爆破，也不因 Redis 抖动导致核心功能不可用）。</p>
 */
@Slf4j
@Service
public class RedisRateLimitService {

    private static final String RATE_LIMIT_KEY_PREFIX = "ai:sec:rl:";
    private static final String LOGIN_FAIL_KEY_PREFIX = "ai:sec:login-fail:";
    private static final String LOGIN_LOCK_KEY_PREFIX = "ai:sec:login-lock:";

    /**
     * 原子固定窗口计数脚本：首次自增时设置过期时间，返回 {当前计数, 剩余TTL秒数}。
     */
    private static final DefaultRedisScript<List> FIXED_WINDOW_SCRIPT = createFixedWindowScript();

    private final StringRedisTemplate redisTemplate;
    private final SecurityProtectionProperties properties;

    /** Redis 不可用时的内存兜底计数与锁（key -> WindowBucket）。 */
    private final Map<String, WindowBucket> fallbackBuckets = new ConcurrentHashMap<>();

    public RedisRateLimitService(
            StringRedisTemplate redisTemplate,
            SecurityProtectionProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    /**
     * 尝试获取一次限流配额。
     *
     * @param bizKey 业务限流键（例如 auth:login:ip:1.2.3.4）
     * @param maxRequests 窗口内最大允许次数
     * @param windowSeconds 窗口时长（秒）
     * @return 判定结果（包含是否放行、剩余重试秒数）
     */
    public RateLimitResult tryAcquire(String bizKey, int maxRequests, int windowSeconds) {
        if (!properties.isRateLimitEnabled() || maxRequests <= 0 || windowSeconds <= 0) {
            return RateLimitResult.allow();
        }
        String redisKey = RATE_LIMIT_KEY_PREFIX + bizKey;
        try {
            @SuppressWarnings("unchecked")
            List<Long> response = redisTemplate.execute(
                    FIXED_WINDOW_SCRIPT,
                    List.of(redisKey),
                    String.valueOf(windowSeconds)
            );
            if (response != null && response.size() >= 2) {
                long count = response.get(0);
                long ttl = Math.max(1L, response.get(1));
                if (count > maxRequests) {
                    return RateLimitResult.block(ttl, count);
                }
                return RateLimitResult.allow();
            }
        } catch (Exception exception) {
            log.warn("Redis 限流执行异常，降级为本地内存计数 key={} reason={}", bizKey, exception.getMessage());
        }
        return tryAcquireInMemory(redisKey, maxRequests, windowSeconds);
    }

    /**
     * 登录前检查账号是否因连续输错密码处于锁定状态。
     */
    public void assertLoginNotLocked(String username, String clientIp) {
        if (!properties.isRateLimitEnabled() || !StringUtils.hasText(username)) {
            return;
        }
        String lockKey = loginLockKey(username);
        long remainSeconds = remainingLockSeconds(lockKey);
        if (remainSeconds > 0) {
            long remainMinutes = Math.max(1L, (remainSeconds + 59L) / 60L);
            throw new BusinessException(429, "密码连续错误次数过多，账号已临时锁定，请 " + remainMinutes + " 分钟后再试");
        }
    }

    /**
     * 记录一次登录密码错误；达到阈值时自动锁定账号并返回 true。
     */
    public boolean recordLoginFailure(String username) {
        if (!properties.isRateLimitEnabled() || !StringUtils.hasText(username)) {
            return false;
        }
        int maxFailures = Math.max(1, properties.getLoginMaxFailures());
        int lockSeconds = Math.max(60, properties.getLoginLockMinutes() * 60);
        String failKey = loginFailKey(username);
        String lockKey = loginLockKey(username);

        long count = incrementWithTtl(failKey, lockSeconds);
        if (count >= maxFailures) {
            setWithTtl(lockKey, "1", lockSeconds);
            deleteKey(failKey);
            return true;
        }
        return false;
    }

    /**
     * 登录成功或重置密码成功后，清除该账号的失败计数与锁定标记。
     */
    public void clearLoginFailures(String username) {
        if (!StringUtils.hasText(username)) {
            return;
        }
        deleteKey(loginFailKey(username));
        deleteKey(loginLockKey(username));
    }

    /**
     * 清除本地内存兜底状态（主要用于测试隔离）。
     */
    void clearFallbackState() {
        fallbackBuckets.clear();
    }

    private long remainingLockSeconds(String lockKey) {
        try {
            Long ttl = redisTemplate.getExpire(lockKey);
            if (ttl != null && ttl > 0) {
                return ttl;
            }
            if (Boolean.TRUE.equals(redisTemplate.hasKey(lockKey))) {
                return Math.max(60L, properties.getLoginLockMinutes() * 60L);
            }
            return 0L;
        } catch (Exception exception) {
            log.warn("Redis 查询登录锁定状态异常，降级检查本地内存 key={} reason={}", lockKey, exception.getMessage());
            WindowBucket bucket = fallbackBuckets.get(lockKey);
            if (bucket == null) {
                return 0L;
            }
            long remainMs = bucket.expiresAtMs - System.currentTimeMillis();
            if (remainMs <= 0) {
                fallbackBuckets.remove(lockKey);
                return 0L;
            }
            return Math.max(1L, (remainMs + 999L) / 1000L);
        }
    }

    private long incrementWithTtl(String key, int ttlSeconds) {
        try {
            @SuppressWarnings("unchecked")
            List<Long> response = redisTemplate.execute(
                    FIXED_WINDOW_SCRIPT,
                    List.of(key),
                    String.valueOf(ttlSeconds)
            );
            if (response != null && !response.isEmpty()) {
                return response.get(0);
            }
        } catch (Exception exception) {
            log.warn("Redis 写入登录失败计数异常，降级本地内存 key={} reason={}", key, exception.getMessage());
        }
        return incrementInMemory(key, ttlSeconds).count;
    }

    private void setWithTtl(String key, String value, int ttlSeconds) {
        try {
            redisTemplate.opsForValue().set(key, value, java.time.Duration.ofSeconds(ttlSeconds));
            return;
        } catch (Exception exception) {
            log.warn("Redis 写入锁定标记异常，降级本地内存 key={} reason={}", key, exception.getMessage());
        }
        fallbackBuckets.put(key, new WindowBucket(1L, System.currentTimeMillis() + ttlSeconds * 1000L));
    }

    private void deleteKey(String key) {
        fallbackBuckets.remove(key);
        try {
            redisTemplate.delete(key);
        } catch (Exception exception) {
            log.debug("Redis 清理键失败 key={} reason={}", key, exception.getMessage());
        }
    }

    private RateLimitResult tryAcquireInMemory(String key, int maxRequests, int windowSeconds) {
        WindowBucket bucket = incrementInMemory(key, windowSeconds);
        if (bucket.count > maxRequests) {
            long remainSec = Math.max(1L, (bucket.expiresAtMs - System.currentTimeMillis() + 999L) / 1000L);
            return RateLimitResult.block(remainSec, bucket.count);
        }
        return RateLimitResult.allow();
    }

    private WindowBucket incrementInMemory(String key, int windowSeconds) {
        long now = System.currentTimeMillis();
        if (fallbackBuckets.size() > 4096) {
            fallbackBuckets.entrySet().removeIf(entry -> entry.getValue().expiresAtMs <= now);
        }
        return fallbackBuckets.compute(key, (k, existing) -> {
            if (existing == null || existing.expiresAtMs <= now) {
                return new WindowBucket(1L, now + windowSeconds * 1000L);
            }
            return new WindowBucket(existing.count + 1L, existing.expiresAtMs);
        });
    }

    private String loginFailKey(String username) {
        return LOGIN_FAIL_KEY_PREFIX + normalizePrincipal(username);
    }

    private String loginLockKey(String username) {
        return LOGIN_LOCK_KEY_PREFIX + normalizePrincipal(username);
    }

    private String normalizePrincipal(String principal) {
        return principal.trim().toLowerCase(Locale.ROOT);
    }

    @SuppressWarnings("rawtypes")
    private static DefaultRedisScript<List> createFixedWindowScript() {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setResultType(List.class);
        script.setScriptText(
                "local current = redis.call('INCR', KEYS[1])\n"
                        + "if current == 1 then\n"
                        + "  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))\n"
                        + "end\n"
                        + "local ttl = redis.call('TTL', KEYS[1])\n"
                        + "if ttl < 0 then\n"
                        + "  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))\n"
                        + "  ttl = tonumber(ARGV[1])\n"
                        + "end\n"
                        + "return {current, ttl}"
        );
        return script;
    }

    private record WindowBucket(long count, long expiresAtMs) {
    }

    public record RateLimitResult(boolean allowed, long retryAfterSeconds, long currentCount) {
        public static RateLimitResult allow() {
            return new RateLimitResult(true, 0L, 0L);
        }

        public static RateLimitResult block(long retryAfterSeconds, long currentCount) {
            return new RateLimitResult(false, retryAfterSeconds, currentCount);
        }
    }
}
