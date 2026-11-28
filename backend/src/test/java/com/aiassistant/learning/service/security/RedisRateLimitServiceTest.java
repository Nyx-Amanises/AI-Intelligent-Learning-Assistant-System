package com.aiassistant.learning.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.SecurityProtectionProperties;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

class RedisRateLimitServiceTest {

    private StringRedisTemplate redisTemplate;
    private SecurityProtectionProperties properties;
    private RedisRateLimitService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        properties = new SecurityProtectionProperties();
        properties.setRateLimitEnabled(true);
        properties.setLoginMaxFailures(3);
        properties.setLoginLockMinutes(15);
        service = new RedisRateLimitService(redisTemplate, properties);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquireAllowsWithinLimitAndBlocksWhenExceededViaRedisLua() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenReturn(List.of(1L, 60L))
                .thenReturn(List.of(2L, 58L))
                .thenReturn(List.of(3L, 55L));

        assertTrue(service.tryAcquire("ai:summary:uid:7", 2, 60).allowed());
        assertTrue(service.tryAcquire("ai:summary:uid:7", 2, 60).allowed());

        RedisRateLimitService.RateLimitResult blocked = service.tryAcquire("ai:summary:uid:7", 2, 60);
        assertFalse(blocked.allowed());
        assertEquals(55L, blocked.retryAfterSeconds());
        assertEquals(3L, blocked.currentCount());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToInMemoryLimiterAndLoginLockWhenRedisIsUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RuntimeException("Redis down"));
        when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("Redis down"));
        when(redisTemplate.getExpire(anyString())).thenThrow(new RuntimeException("Redis down"));

        assertTrue(service.tryAcquire("auth:login:ip:1.2.3.4", 2, 60).allowed());
        assertTrue(service.tryAcquire("auth:login:ip:1.2.3.4", 2, 60).allowed());
        assertFalse(service.tryAcquire("auth:login:ip:1.2.3.4", 2, 60).allowed());

        // 连续 3 次密码错误后触发锁定
        assertFalse(service.recordLoginFailure("Alice"));
        assertFalse(service.recordLoginFailure("alice"));
        assertTrue(service.recordLoginFailure("ALICE"));

        BusinessException locked = assertThrows(BusinessException.class,
                () -> service.assertLoginNotLocked("alice", "1.2.3.4"));
        assertEquals(429, locked.getCode());

        // 清除失败计数后解除锁定
        service.clearLoginFailures("alice");
        service.assertLoginNotLocked("alice", "1.2.3.4");
    }
}
