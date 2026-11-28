-- AI 驱动的个性化学习计划主表
CREATE TABLE study_plan (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL COMMENT '所属用户 ID',
    title VARCHAR(160) NOT NULL COMMENT '计划标题，如：数据结构期末冲刺计划',
    goal_description VARCHAR(500) NULL COMMENT '个人学习目标或备考说明',
    material_id BIGINT NULL COMMENT '关联主学习资料 ID',
    material_title VARCHAR(200) NULL COMMENT '关联资料标题快照',
    target_exam_date DATE NOT NULL COMMENT '目标考试或截止日期',
    start_date DATE NOT NULL COMMENT '计划开始日期',
    daily_minutes INT NOT NULL DEFAULT 60 COMMENT '每日目标学习时长（分钟）',
    generation_mode VARCHAR(20) NOT NULL DEFAULT 'MOCK' COMMENT '生成模式：LIVE / MOCK',
    strategy_summary VARCHAR(1000) NULL COMMENT 'AI 或系统生成的阶段学习策略说明',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE / COMPLETED / ARCHIVED',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_study_plan_user_status (user_id, deleted, status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个性化学习计划';

-- 个性化学习计划任务表（按周/按天拆解，与首页日历联动打卡）
CREATE TABLE study_plan_task (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL COMMENT '所属学习计划 ID',
    user_id BIGINT NOT NULL COMMENT '所属用户 ID',
    week_no INT NOT NULL DEFAULT 1 COMMENT '第几周（从 1 开始）',
    plan_date DATE NOT NULL COMMENT '计划执行日期',
    sort_order INT NOT NULL DEFAULT 1 COMMENT '当日排序序号',
    task_type VARCHAR(30) NOT NULL COMMENT '任务类型：READ_CHAPTER / WRONG_REVIEW / FLASHCARD_REVIEW / TOPIC_QUIZ / SUMMARY_REVIEW',
    title VARCHAR(200) NOT NULL COMMENT '任务标题',
    detail VARCHAR(600) NULL COMMENT '任务执行说明或章节要点',
    estimated_minutes INT NOT NULL DEFAULT 20 COMMENT '预计耗时（分钟）',
    material_id BIGINT NULL COMMENT '关联资料 ID',
    knowledge_point VARCHAR(120) NULL COMMENT '关联知识点',
    target_route VARCHAR(255) NULL COMMENT '前端一键直达路由',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING / COMPLETED / SKIPPED',
    completed_at DATETIME(3) NULL COMMENT '实际打卡完成时间',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_plan_task_plan_date (plan_id, deleted, plan_date, sort_order),
    INDEX idx_plan_task_user_date (user_id, deleted, plan_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习计划每日任务';
