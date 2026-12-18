package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.ClientIpResolver;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.context.UserContext;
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
import com.aiassistant.learning.service.AuthService;
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.aiassistant.learning.vo.auth.LoginVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录注册相关接口。
 *
 * <p>这个 Controller 负责接收前端发来的注册、登录、修改密码请求。
 * 它本身不写复杂业务逻辑，而是把请求交给 {@link AuthService} 处理，
 * 这样 Controller 保持简洁，Service 专注业务规则。</p>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    /**
     * 构造方法注入认证服务。
     *
     * @param authService 处理注册和登录业务的服务
     */
    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * 用户注册接口。
     *
     * <p>{@link Valid} 会触发 RegisterRequest 中的参数校验注解，
     * 例如用户名不能为空、密码长度必须符合要求。</p>
     *
     * @param request 前端提交的注册信息
     * @return 注册成功提示
     */
    @RateLimit(key = "auth:register", maxRequests = 5, windowSeconds = 3600, scope = RateLimit.Scope.IP, message = "注册请求过于频繁")
    @PostMapping("/register")
    public ApiResponse<Void> register(@Valid @RequestBody RegisterRequest request) {
        authService.register(request);
        return ApiResponse.success("注册成功", null);
    }

    /**
     * 发送邮箱注册验证码。
     */
    @RateLimit(key = "auth:register-email-code", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.IP, message = "验证码请求过于频繁")
    @PostMapping("/register/email/send-code")
    public ApiResponse<EmailCodeSendVO> sendEmailRegisterCode(
            @Valid @RequestBody SendEmailRegisterCodeRequest request,
            HttpServletRequest httpRequest
    ) {
        String clientIp = ClientIpResolver.resolve(httpRequest);
        return ApiResponse.success("验证码已发送至邮箱，请注意查收", authService.sendEmailRegisterCode(request, clientIp));
    }

    /**
     * 校验邮箱验证码并自动创建账号直接登录。
     */
    @RateLimit(key = "auth:register-email", maxRequests = 10, windowSeconds = 3600, scope = RateLimit.Scope.IP, message = "注册请求过于频繁")
    @PostMapping("/register/email")
    public ApiResponse<LoginVO> registerByEmail(@Valid @RequestBody EmailRegisterRequest request) {
        return ApiResponse.success("注册成功", authService.registerByEmail(request));
    }

    /**
     * 用户登录接口。
     *
     * @param request 前端提交的用户名和密码
     * @return 登录成功后的用户基础信息和 token
     */
    @RateLimit(key = "auth:login", maxRequests = 20, windowSeconds = 60, scope = RateLimit.Scope.IP, message = "登录请求过于频繁")
    @PostMapping("/login")
    public ApiResponse<LoginVO> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.success(authService.login(request));
    }

    /**
     * 发送邮箱登录验证码。
     */
    @RateLimit(key = "auth:login-email-code", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.IP, message = "验证码请求过于频繁")
    @PostMapping("/login/email/send-code")
    public ApiResponse<EmailCodeSendVO> sendEmailLoginCode(
            @Valid @RequestBody SendEmailLoginCodeRequest request,
            HttpServletRequest httpRequest
    ) {
        String clientIp = ClientIpResolver.resolve(httpRequest);
        return ApiResponse.success("验证码已发送至邮箱，请注意查收", authService.sendEmailLoginCode(request, clientIp));
    }

    /**
     * 校验邮箱验证码并免密登录。
     */
    @RateLimit(key = "auth:login-email", maxRequests = 20, windowSeconds = 60, scope = RateLimit.Scope.IP, message = "登录请求过于频繁")
    @PostMapping("/login/email")
    public ApiResponse<LoginVO> loginByEmail(@Valid @RequestBody EmailLoginRequest request) {
        return ApiResponse.success(authService.loginByEmail(request));
    }

    /**
     * 发送忘记密码邮箱验证码。
     */
    @RateLimit(key = "auth:reset-code", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.IP, message = "验证码请求过于频繁")
    @PostMapping("/password-reset/send-code")
    public ApiResponse<EmailCodeSendVO> sendPasswordResetCode(
            @Valid @RequestBody SendPasswordResetCodeRequest request,
            HttpServletRequest httpRequest
    ) {
        String clientIp = ClientIpResolver.resolve(httpRequest);
        return ApiResponse.success("验证码已发送至绑定邮箱，请注意查收", authService.sendPasswordResetCode(request, clientIp));
    }

    /**
     * 校验邮箱验证码并重置密码。
     */
    @RateLimit(key = "auth:reset-submit", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.IP, message = "重置密码尝试过于频繁")
    @PostMapping("/password-reset/confirm")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ApiResponse.success("密码已重置，请使用新密码登录", null);
    }

    /**
     * 向当前登录用户的绑定邮箱发送修改密码验证码。
     */
    @RateLimit(key = "auth:change-password-code", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.USER, message = "验证码请求过于频繁")
    @PostMapping("/password/send-code")
    public ApiResponse<EmailCodeSendVO> sendChangePasswordCode(HttpServletRequest httpRequest) {
        Long userId = UserContext.getCurrentUserId();
        String clientIp = ClientIpResolver.resolve(httpRequest);
        return ApiResponse.success("验证码已发送至绑定邮箱，请注意查收", authService.sendChangePasswordCode(userId, clientIp));
    }

    /**
     * 修改当前登录用户的密码。
     *
     * <p>该接口不在拦截器白名单中，必须携带有效 token。修改成功后旧 token 全部失效，
     * 响应里返回新 token，前端用它替换本地保存的 token。</p>
     *
     * @param request 原密码、新密码、确认密码及邮箱验证码
     * @return 携带新 token 的登录信息
     */
    @RateLimit(key = "auth:change-password", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.USER, message = "修改密码过于频繁")
    @PutMapping("/password")
    public ApiResponse<LoginVO> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("密码已修改", authService.changePassword(userId, request));
    }

    /**
     * 首次设置登录密码（第三方 OAuth 或邮箱验证码注册的新用户专用）。
     */
    @RateLimit(key = "auth:init-password", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.USER, message = "设置密码过于频繁")
    @PostMapping("/password/init")
    public ApiResponse<LoginVO> initPassword(@Valid @RequestBody InitPasswordRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("密码设置成功", authService.initPassword(userId, request));
    }
}
