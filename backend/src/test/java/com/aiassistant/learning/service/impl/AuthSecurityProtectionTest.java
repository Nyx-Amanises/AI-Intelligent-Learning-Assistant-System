package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.auth.ChangePasswordRequest;
import com.aiassistant.learning.dto.auth.EmailLoginRequest;
import com.aiassistant.learning.dto.auth.EmailRegisterRequest;
import com.aiassistant.learning.dto.auth.InitPasswordRequest;
import com.aiassistant.learning.dto.auth.LoginRequest;
import com.aiassistant.learning.dto.auth.ResetPasswordRequest;
import com.aiassistant.learning.dto.auth.SendEmailLoginCodeRequest;
import com.aiassistant.learning.dto.auth.SendEmailRegisterCodeRequest;
import com.aiassistant.learning.dto.auth.SendPasswordResetCodeRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.service.security.EmailVerificationCodeService;
import com.aiassistant.learning.service.security.RedisRateLimitService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthSecurityProtectionTest {

    @BeforeAll
    static void initMeta() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "auth-sec-test"), SysUser.class);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void passwordResetVerifiesCodeBumpsTokenVersionAndClearsLoginLock() {
        SysUserService users = mock(SysUserService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        RedisRateLimitService rateLimit = mock(RedisRateLimitService.class);
        EmailVerificationCodeService emailCode = mock(EmailVerificationCodeService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);

        AuthServiceImpl auth = new AuthServiceImpl(users, encoder, jwt, rateLimit, emailCode, audit);

        SysUser user = new SysUser();
        user.setId(9L);
        user.setUsername("student1");
        user.setEmail("3111471949@qq.com");
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setTokenVersion(4);
        user.setPasswordHash(encoder.encode("OldPass123"));
        when(users.getByEmail("3111471949@qq.com")).thenReturn(user);
        when(users.update(any(Wrapper.class))).thenReturn(true);
        when(emailCode.sendCode(EmailVerificationCodeService.Purpose.PASSWORD_RESET, "3111471949@qq.com", "8.8.8.8"))
                .thenReturn(new EmailVerificationCodeService.SendResult("31***9@qq.com", 300, 60, true));

        SendPasswordResetCodeRequest sendReq = new SendPasswordResetCodeRequest();
        sendReq.setAccount("3111471949@qq.com");
        EmailCodeSendVO sendVO = auth.sendPasswordResetCode(sendReq, "8.8.8.8");
        assertEquals("31***9@qq.com", sendVO.getMaskedEmail());

        ResetPasswordRequest resetReq = new ResetPasswordRequest();
        resetReq.setAccount("3111471949@qq.com");
        resetReq.setCode("654321");
        resetReq.setNewPassword("NewPass2026");
        resetReq.setConfirmPassword("NewPass2026");
        auth.resetPassword(resetReq);

        verify(emailCode).verifyAndConsume(EmailVerificationCodeService.Purpose.PASSWORD_RESET, "3111471949@qq.com", "654321");
        verify(users).update(any(Wrapper.class));
        verify(rateLimit).clearLoginFailures("student1");
        verify(audit).record(eq(SecurityAuditService.EVENT_PASSWORD_RESET_SUCCESS), eq(9L), eq("student1"), eq("SUCCESS"), anyString());
    }

    @Test
    void loginLockTriggers429AndAuditsBlockedEvent() {
        SysUserService users = mock(SysUserService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        RedisRateLimitService rateLimit = mock(RedisRateLimitService.class);
        EmailVerificationCodeService emailCode = mock(EmailVerificationCodeService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);

        AuthServiceImpl auth = new AuthServiceImpl(users, encoder, jwt, rateLimit, emailCode, audit);

        SysUser user = new SysUser();
        user.setId(9L);
        user.setUsername("student1");
        user.setStatus(1);
        user.setPasswordHash(encoder.encode("Correct123"));
        when(users.getByUsername("student1")).thenReturn(user);
        when(rateLimit.recordLoginFailure("student1")).thenReturn(true);

        LoginRequest req = new LoginRequest();
        req.setUsername("student1");
        req.setPassword("WrongPass1");

        BusinessException ex = assertThrows(BusinessException.class, () -> auth.login(req));
        assertEquals(429, ex.getCode());
        verify(audit).record(eq(SecurityAuditService.EVENT_LOGIN_LOCKED), eq(9L), eq("student1"), eq("BLOCKED"), anyString());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void changePasswordRequiresEmailVerificationCode() {
        SysUserService users = mock(SysUserService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        RedisRateLimitService rateLimit = mock(RedisRateLimitService.class);
        EmailVerificationCodeService emailCode = mock(EmailVerificationCodeService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);

        AuthServiceImpl auth = new AuthServiceImpl(users, encoder, jwt, rateLimit, emailCode, audit);

        SysUser user = new SysUser();
        user.setId(9L);
        user.setUsername("student1");
        user.setEmail("3111471949@qq.com");
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setTokenVersion(1);
        user.setPasswordHash(encoder.encode("OldPass123"));
        when(users.getRequiredById(9L)).thenReturn(user);
        when(users.update(any(Wrapper.class))).thenReturn(true);
        when(jwt.createToken(9L, "student1", 2)).thenReturn("new-token");
        when(emailCode.sendCode(EmailVerificationCodeService.Purpose.PASSWORD_CHANGE, "3111471949@qq.com", "8.8.8.8"))
                .thenReturn(new EmailVerificationCodeService.SendResult("31***9@qq.com", 300, 60, true));

        EmailCodeSendVO sendVO = auth.sendChangePasswordCode(9L, "8.8.8.8");
        assertEquals("31***9@qq.com", sendVO.getMaskedEmail());

        ChangePasswordRequest missingCode = new ChangePasswordRequest();
        missingCode.setOldPassword("OldPass123");
        missingCode.setNewPassword("NewPass2026");
        missingCode.setConfirmPassword("NewPass2026");
        assertThrows(BusinessException.class, () -> auth.changePassword(9L, missingCode));

        ChangePasswordRequest req = new ChangePasswordRequest();
        req.setOldPassword("OldPass123");
        req.setNewPassword("NewPass2026");
        req.setConfirmPassword("NewPass2026");
        req.setEmailCode("123456");

        assertEquals("new-token", auth.changePassword(9L, req).getToken());
        verify(emailCode).verifyAndConsume(EmailVerificationCodeService.Purpose.PASSWORD_CHANGE, "3111471949@qq.com", "123456");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void changePasswordSucceedsWithoutBoundEmail() {
        SysUserService users = mock(SysUserService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        RedisRateLimitService rateLimit = mock(RedisRateLimitService.class);
        EmailVerificationCodeService emailCode = mock(EmailVerificationCodeService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);

        AuthServiceImpl auth = new AuthServiceImpl(users, encoder, jwt, rateLimit, emailCode, audit);

        SysUser user = new SysUser();
        user.setId(10L);
        user.setUsername("student2");
        user.setEmail(null);
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setTokenVersion(1);
        user.setPasswordHash(encoder.encode("OldPass123"));
        when(users.getRequiredById(10L)).thenReturn(user);
        when(users.update(any(Wrapper.class))).thenReturn(true);
        when(jwt.createToken(10L, "student2", 2)).thenReturn("direct-token");

        ChangePasswordRequest req = new ChangePasswordRequest();
        req.setOldPassword("OldPass123");
        req.setNewPassword("NewPass2026");
        req.setConfirmPassword("NewPass2026");

        assertEquals("direct-token", auth.changePassword(10L, req).getToken());
        verify(users).update(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void emailRegisterAutoGeneratesAccountAndInitPasswordEnablesPasswordLogin() {
        SysUserService users = mock(SysUserService.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        RedisRateLimitService rateLimit = mock(RedisRateLimitService.class);
        EmailVerificationCodeService emailCode = mock(EmailVerificationCodeService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);

        AuthServiceImpl auth = new AuthServiceImpl(users, encoder, jwt, rateLimit, emailCode, audit);

        when(users.getByEmail("newuser@qq.com")).thenReturn(null);
        when(users.getByUsername(anyString())).thenReturn(null);
        when(emailCode.sendCode(EmailVerificationCodeService.Purpose.EMAIL_REGISTER, "newuser@qq.com", "1.2.3.4"))
                .thenReturn(new EmailVerificationCodeService.SendResult("ne***r@qq.com", 300, 60, true));

        SendEmailRegisterCodeRequest sendReq = new SendEmailRegisterCodeRequest();
        sendReq.setEmail("newuser@qq.com");
        assertEquals("ne***r@qq.com", auth.sendEmailRegisterCode(sendReq, "1.2.3.4").getMaskedEmail());

        org.mockito.ArgumentCaptor<SysUser> savedCaptor = org.mockito.ArgumentCaptor.forClass(SysUser.class);
        when(users.save(savedCaptor.capture())).thenAnswer(inv -> {
            SysUser u = inv.getArgument(0);
            u.setId(55L);
            return true;
        });
        when(jwt.createToken(eq(55L), anyString(), eq(0))).thenReturn("reg-token");

        EmailRegisterRequest regReq = new EmailRegisterRequest();
        regReq.setEmail("newuser@qq.com");
        regReq.setCode("123456");
        var regVO = auth.registerByEmail(regReq);

        assertEquals("reg-token", regVO.getToken());
        assertEquals(false, regVO.getHasPassword());
        assertEquals(true, regVO.getUsername().startsWith("stu_"));
        assertEquals(false, savedCaptor.getValue().getPasswordInitialized());
        verify(emailCode).verifyAndConsume(EmailVerificationCodeService.Purpose.EMAIL_REGISTER, "newuser@qq.com", "123456");

        // 未设置密码前尝试邮箱+密码登录会被友好拦截，但支持邮箱验证码免密登录
        SysUser created = savedCaptor.getValue();
        created.setTokenVersion(0);
        when(users.getByEmail("newuser@qq.com")).thenReturn(created);
        LoginRequest earlyLogin = new LoginRequest();
        earlyLogin.setUsername("newuser@qq.com");
        earlyLogin.setPassword("InitPass2026");
        assertEquals(401, assertThrows(BusinessException.class, () -> auth.login(earlyLogin)).getCode());

        when(emailCode.sendCode(EmailVerificationCodeService.Purpose.EMAIL_LOGIN, "newuser@qq.com", "1.2.3.4"))
                .thenReturn(new EmailVerificationCodeService.SendResult("ne***r@qq.com", 300, 60, true));
        SendEmailLoginCodeRequest sendLoginCodeReq = new SendEmailLoginCodeRequest();
        sendLoginCodeReq.setEmail("newuser@qq.com");
        assertEquals("ne***r@qq.com", auth.sendEmailLoginCode(sendLoginCodeReq, "1.2.3.4").getMaskedEmail());

        when(users.update(any(Wrapper.class))).thenReturn(true);
        EmailLoginRequest emailCodeLogin = new EmailLoginRequest();
        emailCodeLogin.setEmail("newuser@qq.com");
        emailCodeLogin.setCode("654321");
        var codeLoginVO = auth.loginByEmail(emailCodeLogin);
        assertEquals("reg-token", codeLoginVO.getToken());
        assertEquals(false, codeLoginVO.getHasPassword());
        verify(emailCode).verifyAndConsume(EmailVerificationCodeService.Purpose.EMAIL_LOGIN, "newuser@qq.com", "654321");

        // 首次设置密码（无需原密码）
        when(users.getRequiredById(55L)).thenReturn(created);
        when(users.update(any(Wrapper.class))).thenReturn(true);
        when(jwt.createToken(eq(55L), eq(created.getUsername()), eq(1))).thenReturn("init-pass-token");

        InitPasswordRequest initReq = new InitPasswordRequest();
        initReq.setNewPassword("InitPass2026");
        initReq.setConfirmPassword("InitPass2026");
        var initVO = auth.initPassword(55L, initReq);
        assertEquals("init-pass-token", initVO.getToken());
        assertEquals(true, initVO.getHasPassword());

        // 设置密码后可以用邮箱 + 密码登录
        created.setPasswordHash(encoder.encode("InitPass2026"));
        created.setPasswordInitialized(true);
        created.setTokenVersion(1);
        LoginRequest emailLogin = new LoginRequest();
        emailLogin.setUsername("newuser@qq.com");
        emailLogin.setPassword("InitPass2026");
        assertEquals("init-pass-token", auth.login(emailLogin).getToken());
    }
}
