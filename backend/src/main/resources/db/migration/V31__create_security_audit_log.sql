-- 安全审计日志表：记录登录成功/失败、触发限流、邮箱验证、重置密码、管理员修改共享 AI 配置等关键安全事件。
CREATE TABLE security_audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_type VARCHAR(50) NOT NULL COMMENT '事件类型，如 LOGIN_SUCCESS/LOGIN_FAILURE/LOGIN_LOCKED/RATE_LIMIT_BLOCKED/PASSWORD_RESET/EMAIL_VERIFIED/GLOBAL_AI_CONFIG_UPDATED',
    user_id BIGINT NULL COMMENT '关联用户 ID，匿名或未识别用户时为空',
    username VARCHAR(100) NULL COMMENT '触发账号名或邮箱标识',
    client_ip VARCHAR(64) NULL COMMENT '客户端 IP',
    request_path VARCHAR(255) NULL COMMENT '请求路径',
    result VARCHAR(20) NOT NULL COMMENT '结果：SUCCESS / FAILURE / BLOCKED',
    detail VARCHAR(500) NULL COMMENT '脱敏后的简要说明，不记录密码、验证码、API Key',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_audit_event_time (event_type, created_at),
    INDEX idx_audit_user_time (user_id, created_at),
    INDEX idx_audit_ip_time (client_ip, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='安全审计日志';
