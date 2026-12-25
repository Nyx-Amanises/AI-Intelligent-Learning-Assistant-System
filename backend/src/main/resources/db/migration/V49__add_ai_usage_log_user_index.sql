-- V49: 为 ai_usage_log 补充 (user_id, created_at) 联合索引，加速管理员用户汇总与按用户用量统计聚合查询。
CREATE INDEX idx_ai_usage_user_created ON ai_usage_log (user_id, created_at);
