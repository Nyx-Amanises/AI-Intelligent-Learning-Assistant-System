package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.DefaultAdminCredentialGuard;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.dto.auth.ChangePasswordRequest;
import com.aiassistant.learning.dto.auth.LoginRequest;
import com.aiassistant.learning.dto.auth.RegisterRequest;
import com.aiassistant.learning.dto.auth.ResetPasswordRequest;
import com.aiassistant.learning.dto.auth.SendPasswordResetCodeRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.service.AuthService;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.service.security.EmailDeliveryService;
import com.aiassistant.learning.service.security.EmailVerificationCodeService;
import com.aiassistant.learning.service.security.RedisRateLimitService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.aiassistant.learning.vo.auth.LoginVO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 认证业务实现类。
 *
 * <p>负责注册、登录（含防爆破锁定与审计）、修改密码以及基于邮箱验证码的忘记密码重置。</p>
 */
@Service
public class AuthServiceImpl implements AuthService {

    private final SysUserService sysUserService;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenUtil jwtTokenUtil;
    private final RedisRateLimitService rateLimitService;
    private final EmailVerificationCodeService emailVerificationCodeService;
    private final SecurityAuditService securityAuditService;

    /**
     * 兼容历史单元测试的三参构造方法（未注入限流/邮件/审计服务时安全跳过）。
     */
    public AuthServiceImpl(
            SysUserService sysUserService,
            PasswordEncoder passwordEncoder,
            JwtTokenUtil jwtTokenUtil
    ) {
        this(sysUserService, passwordEncoder, jwtTokenUtil, null, null, null);
    }

    @Autowired
    public AuthServiceImpl(
            SysUserService sysUserService,
            PasswordEncoder passwordEncoder,
            JwtTokenUtil jwtTokenUtil,
            RedisRateLimitService rateLimitService,
            EmailVerificationCodeService emailVerificationCodeService,
            SecurityAuditService securityAuditService
    ) {
        this.sysUserService = sysUserService;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenUtil = jwtTokenUtil;
        this.rateLimitService = rateLimitService;
        this.emailVerificationCodeService = emailVerificationCodeService;
        this.securityAuditService = securityAuditService;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterRequest request) {
        if (request.getPassword() == null || !request.getPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("两次输入的密码不一致");
        }

        SysUser existedUser = sysUserService.getByUsername(request.getUsername());
        if (existedUser != null) {
            throw new BusinessException("用户名已存在");
        }

        String normalizedEmail = StringUtils.hasText(request.getEmail()) ? request.getEmail().trim() : null;
        if (normalizedEmail != null && sysUserService.getByEmail(normalizedEmail) != null) {
            throw new BusinessException("该邮箱已被其他账号绑定");
        }

        SysUser user = new SysUser();
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setNickname(request.getNickname());
        user.setEmail(normalizedEmail);
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setDeleted(0);
        sysUserService.save(user);

        recordAudit(
                SecurityAuditService.EVENT_REGISTER_SUCCESS,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                normalizedEmail != null
                        ? "注册新用户并绑定邮箱 " + EmailDeliveryService.maskEmail(normalizedEmail)
                        : "注册新用户"
        );
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO login(LoginRequest request) {
        String username = request.getUsername();
        if (rateLimitService != null) {
            try {
                rateLimitService.assertLoginNotLocked(username, null);
            } catch (BusinessException locked) {
                recordAudit(
                        SecurityAuditService.EVENT_LOGIN_LOCKED,
                        null,
                        username,
                        SecurityAuditService.RESULT_BLOCKED,
                        locked.getMessage()
                );
                throw locked;
            }
        }

        SysUser user = sysUserService.getByUsername(username);
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            boolean lockedNow = rateLimitService != null && rateLimitService.recordLoginFailure(username);
            recordAudit(
                    lockedNow ? SecurityAuditService.EVENT_LOGIN_LOCKED : SecurityAuditService.EVENT_LOGIN_FAILURE,
                    user == null ? null : user.getId(),
                    username,
                    lockedNow ? SecurityAuditService.RESULT_BLOCKED : SecurityAuditService.RESULT_FAILURE,
                    lockedNow ? "连续输错密码达到阈值，已触发账号临时锁定" : "用户名或密码错误"
            );
            if (lockedNow) {
                throw new BusinessException(429, "密码连续错误次数过多，账号已临时锁定，请稍后再试或使用忘记密码重置");
            }
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (DefaultAdminCredentialGuard.isBlocked(user)) {
            recordAudit(
                    SecurityAuditService.EVENT_LOGIN_FAILURE,
                    user.getId(),
                    user.getUsername(),
                    SecurityAuditService.RESULT_BLOCKED,
                    "管理员历史默认密码被拦截"
            );
            throw new BusinessException(403, "管理员默认密码已停用，请联系部署者设置私人管理员密码");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            recordAudit(
                    SecurityAuditService.EVENT_LOGIN_FAILURE,
                    user.getId(),
                    user.getUsername(),
                    SecurityAuditService.RESULT_BLOCKED,
                    "账号已禁用或处于锁定状态"
            );
            throw new BusinessException(403, "账号已被禁用");
        }

        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(username);
        }

        sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLastLoginTime, LocalDateTime.now()));

        String token = jwtTokenUtil.createToken(user.getId(), user.getUsername(), tokenVersionOf(user));
        recordAudit(
                SecurityAuditService.EVENT_LOGIN_SUCCESS,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "登录成功"
        );
        return LoginVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .token(token)
                .build();
    }

    @Override
    public EmailCodeSendVO sendChangePasswordCode(Long userId, String clientIp) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        SysUser user = sysUserService.getRequiredById(userId);
        if (!StringUtils.hasText(user.getEmail())) {
            throw new BusinessException("请先在基本信息中绑定邮箱后再修改密码");
        }
        EmailVerificationCodeService.SendResult result = emailVerificationCodeService.sendCode(
                EmailVerificationCodeService.Purpose.PASSWORD_CHANGE,
                user.getEmail(),
                clientIp
        );
        recordAudit(
                SecurityAuditService.EVENT_EMAIL_CODE_SENT,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "已发送修改密码验证码至 " + result.maskedEmail()
        );
        return EmailCodeSendVO.builder()
                .maskedEmail(result.maskedEmail())
                .expireSeconds(result.expireSeconds())
                .cooldownSeconds(result.cooldownSeconds())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO changePassword(Long userId, ChangePasswordRequest request) {
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("两次输入的新密码不一致");
        }

        SysUser user = sysUserService.getRequiredById(userId);
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            // 这里不能返回 401：前端收到 401 会当作登录失效直接退出。
            throw new BusinessException("原密码不正确");
        }
        if (UserRoles.isAdmin(user) && DefaultAdminCredentialGuard.isRetiredPassword(request.getNewPassword())) {
            throw new BusinessException("管理员不能使用已公开的默认密码");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new BusinessException("新密码不能与原密码相同");
        }
        // 已绑定邮箱的账号修改密码时必须校验邮箱验证码；未绑定邮箱的账号校验原密码即可直接修改。
        if (emailVerificationCodeService != null && StringUtils.hasText(user.getEmail())) {
            if (!StringUtils.hasText(request.getEmailCode())) {
                throw new BusinessException("请先获取并输入绑定邮箱的 6 位验证码");
            }
            emailVerificationCodeService.verifyAndConsume(
                    EmailVerificationCodeService.Purpose.PASSWORD_CHANGE,
                    user.getEmail(),
                    request.getEmailCode()
            );
        }

        int currentVersion = tokenVersionOf(user);
        int nextVersion = currentVersion + 1;
        boolean updated = sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .eq(SysUser::getTokenVersion, currentVersion)
                .set(SysUser::getPasswordHash, passwordEncoder.encode(request.getNewPassword()))
                .set(SysUser::getTokenVersion, nextVersion));
        if (!updated) {
            throw new BusinessException(409, "密码刚刚已被修改，请重新登录后再试");
        }

        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(user.getUsername());
        }
        recordAudit(
                SecurityAuditService.EVENT_PASSWORD_CHANGED,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "用户主动修改密码，旧令牌已全部失效"
        );

        return LoginVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .token(jwtTokenUtil.createToken(user.getId(), user.getUsername(), nextVersion))
                .build();
    }

    @Override
    public EmailCodeSendVO sendPasswordResetCode(SendPasswordResetCodeRequest request, String clientIp) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        SysUser user = findUserByAccount(request.getAccount());
        if (user == null) {
            throw new BusinessException("未找到对应的账号，请检查用户名或绑定邮箱");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "该账号当前不可重置密码，请联系管理员");
        }
        if (!StringUtils.hasText(user.getEmail())) {
            throw new BusinessException("该账号尚未绑定邮箱，请先在个人中心绑定邮箱或联系管理员");
        }

        EmailVerificationCodeService.SendResult result = emailVerificationCodeService.sendCode(
                EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                user.getEmail(),
                clientIp
        );
        recordAudit(
                SecurityAuditService.EVENT_PASSWORD_RESET_CODE_SENT,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "已发送重置密码验证码至 " + result.maskedEmail()
        );
        return EmailCodeSendVO.builder()
                .maskedEmail(result.maskedEmail())
                .expireSeconds(result.expireSeconds())
                .cooldownSeconds(result.cooldownSeconds())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(ResetPasswordRequest request) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("两次输入的新密码不一致");
        }

        SysUser user = findUserByAccount(request.getAccount());
        if (user == null || !StringUtils.hasText(user.getEmail())) {
            throw new BusinessException("未找到绑定了邮箱的账号");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "该账号当前不可重置密码，请联系管理员");
        }
        if (UserRoles.isAdmin(user) && DefaultAdminCredentialGuard.isRetiredPassword(request.getNewPassword())) {
            throw new BusinessException("管理员不能使用已公开的默认密码");
        }

        emailVerificationCodeService.verifyAndConsume(
                EmailVerificationCodeService.Purpose.PASSWORD_RESET,
                user.getEmail(),
                request.getCode()
        );

        int currentVersion = tokenVersionOf(user);
        int nextVersion = currentVersion + 1;
        boolean updated = sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .eq(SysUser::getTokenVersion, currentVersion)
                .set(SysUser::getPasswordHash, passwordEncoder.encode(request.getNewPassword()))
                .set(SysUser::getTokenVersion, nextVersion));
        if (!updated) {
            throw new BusinessException(409, "账号密码状态刚刚发生变化，请重新获取验证码后再试");
        }

        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(user.getUsername());
        }
        recordAudit(
                SecurityAuditService.EVENT_PASSWORD_RESET_SUCCESS,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "通过邮箱验证码重置密码，旧令牌已失效并解除登录锁定"
        );
    }

    private SysUser findUserByAccount(String account) {
        if (!StringUtils.hasText(account)) {
            return null;
        }
        String trimmed = account.trim();
        if (trimmed.contains("@")) {
            SysUser byEmail = sysUserService.getByEmail(trimmed);
            if (byEmail != null) {
                return byEmail;
            }
        }
        return sysUserService.getByUsername(trimmed);
    }

    private void recordAudit(String eventType, Long userId, String username, String result, String detail) {
        if (securityAuditService != null) {
            securityAuditService.record(eventType, userId, username, result, detail);
        }
    }

    private int tokenVersionOf(SysUser user) {
        return user.getTokenVersion() == null ? 0 : user.getTokenVersion();
    }
}
