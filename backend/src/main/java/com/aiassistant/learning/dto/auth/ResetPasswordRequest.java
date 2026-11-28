package com.aiassistant.learning.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 通过邮箱验证码重置密码请求。
 */
@Data
public class ResetPasswordRequest {

    @NotBlank(message = "请输入用户名或绑定邮箱")
    @Size(max = 100, message = "账号或邮箱长度不能超过100位")
    private String account;

    @NotBlank(message = "请输入邮箱验证码")
    @Pattern(regexp = "^\\d{6}$", message = "验证码为 6 位数字")
    private String code;

    @NotBlank(message = "请输入新密码")
    @Size(min = 8, max = 20, message = "新密码长度需在8到20位之间")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*[0-9]).+$", message = "新密码需同时包含字母和数字")
    private String newPassword;

    @NotBlank(message = "请再次输入新密码")
    private String confirmPassword;

    public void setAccount(String account) {
        this.account = account == null ? null : account.trim();
    }

    public void setCode(String code) {
        this.code = code == null ? null : code.trim();
    }
}
