package com.aiassistant.learning.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发送重置密码邮箱验证码请求（支持输入用户名或已绑定邮箱）。
 */
@Data
public class SendPasswordResetCodeRequest {

    @NotBlank(message = "请输入用户名或绑定邮箱")
    @Size(max = 100, message = "账号或邮箱长度不能超过100位")
    private String account;

    public void setAccount(String account) {
        this.account = account == null ? null : account.trim();
    }
}
