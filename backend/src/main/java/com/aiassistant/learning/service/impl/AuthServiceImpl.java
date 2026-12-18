package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.DefaultAdminCredentialGuard;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.dto.auth.ChangePasswordRequest;
import com.aiassistant.learning.dto.auth.EmailLoginRequest;
import com.aiassistant.learning.dto.auth.EmailRegisterRequest;
import com.aiassistant.learning.dto.auth.InitPasswordRequest;
import com.aiassistant.learning.dto.auth.LoginRequest;
import com.aiassistant.learning.dto.auth.RegisterRequest;
import com.aiassistant.learning.dto.auth.ResetPasswordRequest;
import com.aiassistant.learning.dto.auth.SendEmailLoginCodeRequest;
import com.aiassistant.learning.dto.auth.SendEmailRegisterCodeRequest;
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
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.UUID;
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

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String ACCOUNT_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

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
        if (request.getUsername() != null && request.getUsername().contains("@")) {
            throw new BusinessException("账号不能包含 @ 符号，请使用邮箱注册或更换账号");
        }

        SysUser existedUser = sysUserService.getByUsername(request.getUsername());
        if (existedUser != null) {
            throw new BusinessException("该账号已存在");
        }

        String resolvedNickname = StringUtils.hasText(request.getNickname())
                ? request.getNickname().trim()
                : generateDefaultNickname();

        SysUser user = new SysUser();
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setPasswordInitialized(true);
        user.setNickname(resolvedNickname);
        user.setEmail(null);
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setDeleted(0);
        sysUserService.save(user);

        recordAudit(
                SecurityAuditService.EVENT_REGISTER_SUCCESS,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "账号密码注册新用户"
        );
    }

    @Override
    public EmailCodeSendVO sendEmailRegisterCode(SendEmailRegisterCodeRequest request, String clientIp) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        String normalizedEmail = request.getEmail().trim();
        if (sysUserService.getByEmail(normalizedEmail) != null) {
            throw new BusinessException("该邮箱已被注册，请直接登录或找回密码");
        }
        EmailVerificationCodeService.SendResult result = emailVerificationCodeService.sendCode(
                EmailVerificationCodeService.Purpose.EMAIL_REGISTER,
                normalizedEmail,
                clientIp
        );
        recordAudit(
                SecurityAuditService.EVENT_EMAIL_CODE_SENT,
                null,
                normalizedEmail,
                SecurityAuditService.RESULT_SUCCESS,
                "已发送邮箱注册验证码至 " + result.maskedEmail()
        );
        return EmailCodeSendVO.builder()
                .maskedEmail(result.maskedEmail())
                .expireSeconds(result.expireSeconds())
                .cooldownSeconds(result.cooldownSeconds())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO registerByEmail(EmailRegisterRequest request) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        String normalizedEmail = request.getEmail().trim();
        if (sysUserService.getByEmail(normalizedEmail) != null) {
            throw new BusinessException("该邮箱已被注册，请直接登录或找回密码");
        }
        emailVerificationCodeService.verifyAndConsume(
                EmailVerificationCodeService.Purpose.EMAIL_REGISTER,
                normalizedEmail,
                request.getCode()
        );

        String generatedUsername = generateUniqueEmailAccount();
        SysUser user = new SysUser();
        user.setUsername(generatedUsername);
        user.setPasswordHash(passwordEncoder.encode("EmailInit!" + UUID.randomUUID()));
        user.setPasswordInitialized(false);
        user.setNickname(generateDefaultNickname());
        user.setEmail(normalizedEmail);
        user.setRoleCode("USER");
        user.setStatus(1);
        user.setDeleted(0);
        user.setLastLoginTime(LocalDateTime.now());
        sysUserService.save(user);

        int tokenVersion = tokenVersionOf(user);
        String token = jwtTokenUtil.createToken(user.getId(), user.getUsername(), tokenVersion);
        recordAudit(
                SecurityAuditService.EVENT_REGISTER_SUCCESS,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "通过邮箱验证码免密注册新用户 " + EmailDeliveryService.maskEmail(normalizedEmail)
        );
        return LoginVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .roleCode(user.getRoleCode())
                .hasPassword(false)
                .token(token)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO login(LoginRequest request) {
        String account = request.getUsername();
        if (rateLimitService != null) {
            try {
                rateLimitService.assertLoginNotLocked(account, null);
            } catch (BusinessException locked) {
                recordAudit(
                        SecurityAuditService.EVENT_LOGIN_LOCKED,
                        null,
                        account,
                        SecurityAuditService.RESULT_BLOCKED,
                        locked.getMessage()
                );
                throw locked;
            }
        }

        SysUser user = findUserByAccount(account);
        if (user != null && rateLimitService != null && !account.equals(user.getUsername())) {
            try {
                rateLimitService.assertLoginNotLocked(user.getUsername(), null);
            } catch (BusinessException locked) {
                recordAudit(
                        SecurityAuditService.EVENT_LOGIN_LOCKED,
                        user.getId(),
                        user.getUsername(),
                        SecurityAuditService.RESULT_BLOCKED,
                        locked.getMessage()
                );
                throw locked;
            }
        }

        if (user != null && Boolean.FALSE.equals(user.getPasswordInitialized())) {
            throw new BusinessException(401, "该账号尚未设置登录密码，请使用邮箱验证码登录或第三方登录");
        }

        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            String lockKey = user != null ? user.getUsername() : account;
            boolean lockedNow = rateLimitService != null && rateLimitService.recordLoginFailure(lockKey);
            recordAudit(
                    lockedNow ? SecurityAuditService.EVENT_LOGIN_LOCKED : SecurityAuditService.EVENT_LOGIN_FAILURE,
                    user == null ? null : user.getId(),
                    lockKey,
                    lockedNow ? SecurityAuditService.RESULT_BLOCKED : SecurityAuditService.RESULT_FAILURE,
                    lockedNow ? "连续输错密码达到阈值，已触发账号临时锁定" : "账号或密码错误"
            );
            if (lockedNow) {
                throw new BusinessException(429, "密码连续错误次数过多，账号已临时锁定，请稍后再试或使用忘记密码重置");
            }
            throw new BusinessException(401, "账号或密码错误");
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
            rateLimitService.clearLoginFailures(user.getUsername());
            if (!account.equals(user.getUsername())) {
                rateLimitService.clearLoginFailures(account);
            }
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
                .roleCode(user.getRoleCode())
                .hasPassword(!Boolean.FALSE.equals(user.getPasswordInitialized()))
                .token(token)
                .build();
    }

    @Override
    public EmailCodeSendVO sendEmailLoginCode(SendEmailLoginCodeRequest request, String clientIp) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        String normalizedEmail = request.getEmail().trim();
        SysUser user = sysUserService.getByEmail(normalizedEmail);
        if (user == null) {
            throw new BusinessException("该邮箱尚未注册，请先注册账号");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已被禁用，请联系管理员");
        }
        EmailVerificationCodeService.SendResult result = emailVerificationCodeService.sendCode(
                EmailVerificationCodeService.Purpose.EMAIL_LOGIN,
                normalizedEmail,
                clientIp
        );
        recordAudit(
                SecurityAuditService.EVENT_EMAIL_CODE_SENT,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "已发送邮箱登录验证码至 " + result.maskedEmail()
        );
        return EmailCodeSendVO.builder()
                .maskedEmail(result.maskedEmail())
                .expireSeconds(result.expireSeconds())
                .cooldownSeconds(result.cooldownSeconds())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO loginByEmail(EmailLoginRequest request) {
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        String normalizedEmail = request.getEmail().trim();
        SysUser user = sysUserService.getByEmail(normalizedEmail);
        if (user == null) {
            throw new BusinessException(401, "该邮箱尚未注册，请先注册账号");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已被禁用");
        }
        if (DefaultAdminCredentialGuard.isBlocked(user)) {
            throw new BusinessException(403, "管理员默认密码已停用，请联系部署者设置私人管理员密码");
        }

        emailVerificationCodeService.verifyAndConsume(
                EmailVerificationCodeService.Purpose.EMAIL_LOGIN,
                normalizedEmail,
                request.getCode()
        );

        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(user.getUsername());
            rateLimitService.clearLoginFailures(normalizedEmail);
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
                "通过邮箱验证码免密登录成功"
        );
        return LoginVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .roleCode(user.getRoleCode())
                .hasPassword(!Boolean.FALSE.equals(user.getPasswordInitialized()))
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
        if (Boolean.FALSE.equals(user.getPasswordInitialized())) {
            throw new BusinessException("当前账号尚未设置密码，请使用「设置密码」功能");
        }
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
                .roleCode(user.getRoleCode())
                .hasPassword(true)
                .token(jwtTokenUtil.createToken(user.getId(), user.getUsername(), nextVersion))
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO initPassword(Long userId, InitPasswordRequest request) {
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("两次输入的新密码不一致");
        }

        SysUser user = sysUserService.getRequiredById(userId);
        if (!Boolean.FALSE.equals(user.getPasswordInitialized())) {
            throw new BusinessException("当前账号已设置密码，请使用修改密码功能");
        }
        if (UserRoles.isAdmin(user) && DefaultAdminCredentialGuard.isRetiredPassword(request.getNewPassword())) {
            throw new BusinessException("管理员不能使用已公开的默认密码");
        }

        int currentVersion = tokenVersionOf(user);
        int nextVersion = currentVersion + 1;
        boolean updated = sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .eq(SysUser::getTokenVersion, currentVersion)
                .set(SysUser::getPasswordHash, passwordEncoder.encode(request.getNewPassword()))
                .set(SysUser::getPasswordInitialized, true)
                .set(SysUser::getTokenVersion, nextVersion));
        if (!updated) {
            throw new BusinessException(409, "密码状态刚刚发生变化，请重试");
        }

        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(user.getUsername());
        }
        recordAudit(
                SecurityAuditService.EVENT_PASSWORD_CHANGED,
                user.getId(),
                user.getUsername(),
                SecurityAuditService.RESULT_SUCCESS,
                "第三方或邮箱免密用户首次设置登录密码"
        );

        return LoginVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .roleCode(user.getRoleCode())
                .hasPassword(true)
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
                .set(SysUser::getPasswordInitialized, true)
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

    private String generateDefaultNickname() {
        return "学习者" + String.format("%04d", SECURE_RANDOM.nextInt(10_000));
    }

    private String generateUniqueEmailAccount() {
        for (int attempt = 0; attempt < 16; attempt++) {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(ACCOUNT_ALPHABET.charAt(SECURE_RANDOM.nextInt(ACCOUNT_ALPHABET.length())));
            }
            String candidate = "stu_" + suffix;
            if (sysUserService.getByUsername(candidate) == null) {
                return candidate;
            }
        }
        return "stu_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
