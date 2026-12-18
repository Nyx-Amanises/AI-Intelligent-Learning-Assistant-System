package com.aiassistant.learning.vo.user;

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

    private LocalDateTime lastLoginTime;

    private LocalDateTime createdAt;
}
