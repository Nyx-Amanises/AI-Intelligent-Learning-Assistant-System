package com.aiassistant.learning.vo.auth;

import lombok.Builder;
import lombok.Data;

/**
 * 邮箱验证码发送响应。
 */
@Data
@Builder
public class EmailCodeSendVO {

    /** 掩码后的目标邮箱（如 31***9@qq.com）。 */
    private String maskedEmail;

    /** 验证码有效秒数。 */
    private Integer expireSeconds;

    /** 下次允许重发的冷却秒数。 */
    private Integer cooldownSeconds;
}
