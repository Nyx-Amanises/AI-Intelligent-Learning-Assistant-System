-- 每日学习打卡记录表：支持首页每日一键打卡、连续打卡统计与学习心得记录。
CREATE TABLE IF NOT EXISTS study_daily_checkin (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL COMMENT '所属用户 ID',
    checkin_date DATE NOT NULL COMMENT '打卡日期（Asia/Shanghai）',
    mood_tag VARCHAR(32) NOT NULL DEFAULT '专注' COMMENT '今日学习状态标签',
    study_note VARCHAR(200) NULL COMMENT '今日目标或打卡心得',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_study_daily_checkin_user_date (user_id, checkin_date),
    INDEX idx_study_daily_checkin_user_date (user_id, checkin_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日学习打卡记录';
