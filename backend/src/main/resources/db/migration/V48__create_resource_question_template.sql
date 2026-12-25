CREATE TABLE IF NOT EXISTS study_resource_question_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    resource_id BIGINT NOT NULL COMMENT '关联公共学习资源 study_resource.id',
    scope_key VARCHAR(128) NOT NULL COMMENT '范围指纹（整份/页码/章节/答案材料 SHA-256 前 32 位）',
    scope_label VARCHAR(200) DEFAULT NULL COMMENT '可读范围描述，如整份资料或第1-15页',
    title VARCHAR(200) NOT NULL COMMENT '模板题集标题',
    question_count INT NOT NULL DEFAULT 0 COMMENT '题目数量',
    total_score INT NOT NULL DEFAULT 0 COMMENT '总分',
    difficulty_level INT NOT NULL DEFAULT 3 COMMENT '难度等级',
    generation_mode VARCHAR(32) NOT NULL DEFAULT 'LIVE' COMMENT '生成模式：LIVE / MOCK',
    questions_json LONGTEXT NOT NULL COMMENT '标准化题目列表 JSON 快照',
    source_segments_json LONGTEXT DEFAULT NULL COMMENT '来源片段快照 JSON',
    created_by BIGINT DEFAULT NULL COMMENT '首人提取或管理员预提取用户 ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_resource_scope (resource_id, scope_key),
    INDEX idx_resource_id (resource_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公共习题集原题提取共享缓存模板表';
