package com.aiassistant.learning.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 个人中心校验邮箱验证码并绑定邮箱请求。
 */
@Data
public class VerifyBindEmailRequest {

    @NotBlank(message = "请输入邮箱地址")
    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱长度不能超过100位")
    private String email;

    @NotBlank(message = "请输入邮箱验证码")
    @Pattern(regexp = "^\\d{6}$", message = "验证码为 6 位数字")
    private String code;

    public void setEmail(String email) {
        this.email = email == null ? null : email.trim();
    }

    public void setCode(String code) {
        this.code = code == null ? null : code.trim();
    }
}
