package com.aiassistant.learning.service;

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
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.aiassistant.learning.vo.auth.LoginVO;

/**
 * 认证业务接口。
 *
 * <p>接口只声明“能做什么”，具体怎么做由实现类负责。
 * 这样 Controller 依赖接口即可，后续更换实现或做测试会更方便。</p>
 */
public interface AuthService {

    /**
     * 账号密码注册新用户。
     */
    void register(RegisterRequest request);

    /**
     * 发送邮箱注册验证码。
     */
    EmailCodeSendVO sendEmailRegisterCode(SendEmailRegisterCodeRequest request, String clientIp);

    /**
     * 通过邮箱验证码注册新用户（自动生成账号和默认昵称并直接登录）。
     */
    LoginVO registerByEmail(EmailRegisterRequest request);

    /**
     * 用户登录（支持账号或已绑定邮箱 + 密码）。
     */
    LoginVO login(LoginRequest request);

    /**
     * 发送邮箱验证码登录码。
     */
    EmailCodeSendVO sendEmailLoginCode(SendEmailLoginCodeRequest request, String clientIp);

    /**
     * 校验邮箱验证码并登录。
     */
    LoginVO loginByEmail(EmailLoginRequest request);

    /**
     * 向当前登录用户已绑定的邮箱发送修改密码验证码。
     */
    EmailCodeSendVO sendChangePasswordCode(Long userId, String clientIp);

    /**
     * 修改当前用户的密码（需校验原密码）。
     */
    LoginVO changePassword(Long userId, ChangePasswordRequest request);

    /**
     * 首次设置登录密码（仅适用于尚未初始化密码的第三方或邮箱验证码注册用户）。
     */
    LoginVO initPassword(Long userId, InitPasswordRequest request);

    /**
     * 发送忘记密码邮箱验证码。
     */
    EmailCodeSendVO sendPasswordResetCode(SendPasswordResetCodeRequest request, String clientIp);

    /**
     * 校验邮箱验证码并重置密码（递增 tokenVersion 使所有旧令牌失效，并解除登录锁定）。
     */
    void resetPassword(ResetPasswordRequest request);
}
