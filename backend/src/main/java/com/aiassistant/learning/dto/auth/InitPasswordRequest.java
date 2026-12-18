package com.aiassistant.learning.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 首次设置登录密码请求（仅适用于第三方登录或邮箱验证码注册且尚未设置密码的用户）。
 */
@Data
public class InitPasswordRequest {

    @NotBlank(message = "请输入新密码")
    @Size(min = 8, max = 20, message = "新密码长度需在8到20位之间")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*[0-9]).+$", message = "新密码需同时包含字母和数字")
    private String newPassword;

    @NotBlank(message = "请再次输入新密码")
    @Size(min = 8, max = 20, message = "确认密码长度需在8到20位之间")
    private String confirmPassword;
}
