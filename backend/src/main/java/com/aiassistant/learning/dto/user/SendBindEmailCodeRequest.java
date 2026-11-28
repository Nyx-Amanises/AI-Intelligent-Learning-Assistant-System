package com.aiassistant.learning.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 个人中心发送绑定邮箱验证码请求。
 */
@Data
public class SendBindEmailCodeRequest {

    @NotBlank(message = "请输入邮箱地址")
    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱长度不能超过100位")
    private String email;

    public void setEmail(String email) {
        this.email = email == null ? null : email.trim();
    }
}
