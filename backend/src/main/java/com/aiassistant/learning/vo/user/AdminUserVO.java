package com.aiassistant.learning.vo.user;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 管理员用户管理列表展示对象（不包含密码哈希等敏感字段）。
 */
@Data
@Builder
public class AdminUserVO {

    private Long id;

    private String username;

    private String nickname;

    private String email;

    private String avatarUrl;

    private String roleCode;

    /** 账号状态：1=正常启用，0=已禁用。 */
    private Integer status;

    /** 是否已设置登录密码。 */
    private Boolean hasPassword;

    /** 累计 AI 调用次数。 */
    private long totalAiCalls;

    /** 累计消耗总 Token 数。 */
    private long totalTokens;

    /** 累计预估 AI 费用（美元）。 */
    private BigDecimal estimatedAiCost;

    private LocalDateTime lastLoginTime;

    private LocalDateTime createdAt;
}
