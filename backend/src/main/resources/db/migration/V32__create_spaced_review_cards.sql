-- 间隔重复复习 / 记忆闪卡表：基于 SM-2 艾宾浩斯遗忘曲线调度错题、薄弱知识点与闪卡复习。
CREATE TABLE spaced_review_card (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL COMMENT '所属用户 ID',
    source_type VARCHAR(30) NOT NULL COMMENT '来源类型：WRONG_QUESTION / KNOWLEDGE_POINT / SUMMARY / NOTE / MANUAL',
    source_id BIGINT NULL COMMENT '来源业务 ID（如 practice_answer.id、ai_generation_record.id、personal_note.id）',
    source_key VARCHAR(160) NULL COMMENT '去重键，同一用户同来源幂等同步',
    material_id BIGINT NULL COMMENT '关联资料 ID',
    material_title VARCHAR(200) NULL COMMENT '关联资料标题快照',
    knowledge_point VARCHAR(120) NULL COMMENT '关联知识点标签',
    front_text TEXT NOT NULL COMMENT '卡片正面（问题 / 提示 / 题干）',
    back_text MEDIUMTEXT NOT NULL COMMENT '卡片背面（答案 / 解析 / 要点）',
    hint_text VARCHAR(500) NULL COMMENT '补充提示（如错因、选项、来源摘录）',
    ease_factor DECIMAL(4, 2) NOT NULL DEFAULT 2.50 COMMENT 'SM-2 难易度系数 EF（最小 1.30）',
    interval_days INT NOT NULL DEFAULT 0 COMMENT '当前复习间隔天数',
    repetitions INT NOT NULL DEFAULT 0 COMMENT '连续有效回忆次数',
    lapses INT NOT NULL DEFAULT 0 COMMENT '遗忘/重来次数',
    last_quality TINYINT NULL COMMENT '上次评分：1=重来 2=困难 3=一般 4=简单',
    last_reviewed_at DATETIME(3) NULL COMMENT '最近一次复习时间',
    next_review_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '下次应复习时间',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE / SUSPENDED / MASTERED',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_review_card_due (user_id, deleted, status, next_review_at),
    INDEX idx_review_card_source (user_id, source_type, source_id, deleted),
    INDEX idx_review_card_key (user_id, source_key, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='间隔重复记忆卡片';

-- 复习评分日志表：用于追踪每日复习完成量与遗忘曲线留存率。
CREATE TABLE spaced_review_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL COMMENT '所属用户 ID',
    card_id BIGINT NOT NULL COMMENT '记忆卡片 ID',
    quality TINYINT NOT NULL COMMENT '评分：1=重来 2=困难 3=一般 4=简单',
    previous_interval_days INT NOT NULL DEFAULT 0 COMMENT '复习前间隔天数',
    next_interval_days INT NOT NULL DEFAULT 0 COMMENT '复习后间隔天数',
    ease_factor_after DECIMAL(4, 2) NOT NULL DEFAULT 2.50 COMMENT '复习后 EF 值',
    reviewed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '复习时间',
    INDEX idx_review_log_user_time (user_id, reviewed_at),
    INDEX idx_review_log_card (card_id, reviewed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='间隔重复复习日志';
