-- V40: 多套 AI 模型/API Key 档案表与全站真实 AI 调用用量日志表

CREATE TABLE IF NOT EXISTS ai_model_profile (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL COMMENT '配置档案名称',
    profile_type VARCHAR(20) NOT NULL COMMENT 'CHAT 或 EMBEDDING',
    provider_type VARCHAR(40) NOT NULL COMMENT 'OPENAI_COMPATIBLE / DEEPSEEK / DOUBAO_ARK / ARK_MULTIMODAL_TEXT',
    base_url VARCHAR(500) NOT NULL COMMENT '上游服务 Base URL',
    api_path VARCHAR(200) NOT NULL COMMENT '接口路径',
    model_name VARCHAR(120) NOT NULL COMMENT '模型名称',
    api_key_encrypted TEXT NOT NULL COMMENT '加密后的 API Key',
    api_key_preview VARCHAR(64) NOT NULL COMMENT '首尾字符脱敏预览，例如 sk-12ab••••••89cd',
    enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用',
    is_active BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否为当前生效配置',
    input_price_per_million DECIMAL(12, 6) NOT NULL DEFAULT 0 COMMENT '输入单价（USD / 1M tokens）',
    output_price_per_million DECIMAL(12, 6) NOT NULL DEFAULT 0 COMMENT '输出单价（USD / 1M tokens）',
    remark VARCHAR(255) NULL COMMENT '备注',
    created_by BIGINT NULL COMMENT '创建人 ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_profile_type_active (profile_type, is_active, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员维护的多套 AI 模型与密钥档案';

CREATE TABLE IF NOT EXISTS ai_usage_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NULL COMMENT '触发调用的用户 ID',
    profile_id BIGINT NULL COMMENT '命中的模型档案 ID',
    profile_name VARCHAR(100) NULL COMMENT '命中的模型档案名称快照',
    call_type VARCHAR(20) NOT NULL COMMENT 'CHAT 或 EMBEDDING',
    biz_scene VARCHAR(40) NOT NULL COMMENT '业务场景：ASSISTANT_CHAT / SUMMARY / QUIZ_GENERATE / PRACTICE_GRADE / EMBEDDING / STUDY_PLAN / CONNECTION_TEST / OTHER',
    provider_type VARCHAR(40) NULL COMMENT '供应商类型',
    model_name VARCHAR(120) NOT NULL COMMENT '实际调用的模型名称',
    status VARCHAR(20) NOT NULL COMMENT 'SUCCESS 或 FAILED',
    input_tokens INT NOT NULL DEFAULT 0 COMMENT '输入 Token 数',
    output_tokens INT NOT NULL DEFAULT 0 COMMENT '输出 Token 数',
    cached_tokens INT NOT NULL DEFAULT 0 COMMENT '缓存命中 Token 数',
    total_tokens INT NOT NULL DEFAULT 0 COMMENT '总 Token 数',
    estimated_cost DECIMAL(14, 6) NOT NULL DEFAULT 0 COMMENT '预估费用（USD）',
    latency_ms INT NOT NULL DEFAULT 0 COMMENT '调用耗时（毫秒）',
    http_status INT NULL COMMENT '上游 HTTP 状态码',
    error_message VARCHAR(500) NULL COMMENT '失败原因摘要',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_usage_created (created_at),
    KEY idx_ai_usage_scene_status (biz_scene, status, created_at),
    KEY idx_ai_usage_model (model_name, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='全站真实 AI 模型调用用量与审计日志';
