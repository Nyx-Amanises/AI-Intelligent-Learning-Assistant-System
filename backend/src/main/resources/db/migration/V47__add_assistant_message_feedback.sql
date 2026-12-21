ALTER TABLE assistant_message
    ADD COLUMN feedback VARCHAR(16) NULL COMMENT '用户反馈：UP=点赞，DOWN=点踩' AFTER token_output,
    ADD COLUMN feedback_at DATETIME NULL COMMENT '用户反馈时间' AFTER feedback;
