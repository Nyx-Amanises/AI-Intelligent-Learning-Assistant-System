CREATE TABLE IF NOT EXISTS user_oauth_binding (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL COMMENT '关联 sys_user.id',
    provider VARCHAR(32) NOT NULL COMMENT '第三方登录平台：GOOGLE / GITHUB',
    provider_user_id VARCHAR(128) NOT NULL COMMENT '平台侧唯一用户标识',
    provider_username VARCHAR(128) NULL COMMENT '平台侧用户名或显示名',
    provider_email VARCHAR(160) NULL COMMENT '平台侧邮箱',
    provider_avatar VARCHAR(512) NULL COMMENT '平台侧头像地址',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_oauth_provider_uid (provider, provider_user_id),
    UNIQUE KEY uk_oauth_user_provider (user_id, provider),
    KEY idx_oauth_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户第三方 OAuth 账号绑定表';
