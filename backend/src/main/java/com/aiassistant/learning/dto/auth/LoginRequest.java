package com.aiassistant.learning.dto.auth;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 登录请求参数。
 *
 * <p>DTO 用于接收前端提交的数据。这里的校验注解会在 Controller 使用 @Valid 时生效。</p>
 */
@Data
public class LoginRequest {

    /**
     * 登录账号或已绑定邮箱，不能为空。
     */
    @NotBlank(message = "账号或邮箱不能为空")
    private String username;

    /**
     * 登录密码，不能为空。
     */
    @NotBlank(message = "密码不能为空")
    private String password;

    /**
     * 与注册保持一致，去掉用户名首尾空白。
     */
    public void setUsername(String username) {
        this.username = username == null ? null : username.trim();
    }
}
