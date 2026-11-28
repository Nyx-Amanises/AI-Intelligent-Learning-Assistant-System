package com.aiassistant.learning.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.SecurityProtectionProperties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class EmailVerificationCodeServiceTest {

    private SecurityProtectionProperties properties;
    private EmailDeliveryService deliveryService;
    private EmailVerificationCodeService codeService;
    private AtomicReference<String> deliveredCode;

    @BeforeEach
    void setUp() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("Redis offline in unit test"));
        when(redisTemplate.getExpire(anyString())).thenThrow(new RuntimeException("Redis offline in unit test"));

        properties = new SecurityProtectionProperties();
        properties.setEmailCodeCooldownSeconds(60);
        properties.setEmailCodeExpireMinutes(5);
        properties.setEmailCodeIpHourlyLimit(10);
        properties.setEmailCodeMaxVerifyAttempts(3);

        RedisRateLimitService rateLimitService = new RedisRateLimitService(redisTemplate, properties);
        deliveryService = mock(EmailDeliveryService.class);
        deliveredCode = new AtomicReference<>();
        doAnswer(invocation -> {
            deliveredCode.set(invocation.getArgument(2));
            return null;
        }).when(deliveryService).sendVerificationCode(anyString(), anyString(), anyString(), anyInt());

        codeService = new EmailVerificationCodeService(redisTemplate, properties, rateLimitService, deliveryService);
    }

    @Test
    void enforcesCooldownAndOneTimeConsumption() {
        EmailVerificationCodeService.SendResult result = codeService.sendCode(
                EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                "3111471949@qq.com",
                "127.0.0.1"
        );
        assertEquals("31***9@qq.com", result.maskedEmail());
        assertEquals(60, result.cooldownSeconds());
        assertTrue(deliveredCode.get().matches("\\d{6}"));

        // 冷却期内不能重复发送
        BusinessException cooldownErr = assertThrows(BusinessException.class,
                () -> codeService.sendCode(
                        EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                        "3111471949@qq.com",
                        "127.0.0.1"
                ));
        assertEquals(429, cooldownErr.getCode());

        // 正确验证码一次性消费成功
        codeService.verifyAndConsume(
                EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                "3111471949@qq.com",
                deliveredCode.get()
        );

        // 再次使用同一验证码必须被拒绝
        assertThrows(BusinessException.class,
                () -> codeService.verifyAndConsume(
                        EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                        "3111471949@qq.com",
                        deliveredCode.get()
                ));
    }

    @Test
    void invalidatesCodeAfterTooManyWrongAttempts() {
        codeService.sendCode(EmailVerificationCodeService.Purpose.BIND_EMAIL, "test@example.com", "10.0.0.1");
        String correctCode = deliveredCode.get();
        String wrongCode = "000000".equals(correctCode) ? "111111" : "000000";

        assertThrows(BusinessException.class,
                () -> codeService.verifyAndConsume(EmailVerificationCodeService.Purpose.BIND_EMAIL, "test@example.com", wrongCode));
        assertThrows(BusinessException.class,
                () -> codeService.verifyAndConsume(EmailVerificationCodeService.Purpose.BIND_EMAIL, "test@example.com", wrongCode));
        BusinessException exhausted = assertThrows(BusinessException.class,
                () -> codeService.verifyAndConsume(EmailVerificationCodeService.Purpose.BIND_EMAIL, "test@example.com", wrongCode));
        assertTrue(exhausted.getMessage().contains("错误次数过多"));

        // 熔断后即使再输入正确验证码也会提示已失效
        assertThrows(BusinessException.class,
                () -> codeService.verifyAndConsume(EmailVerificationCodeService.Purpose.BIND_EMAIL, "test@example.com", correctCode));
    }
}
