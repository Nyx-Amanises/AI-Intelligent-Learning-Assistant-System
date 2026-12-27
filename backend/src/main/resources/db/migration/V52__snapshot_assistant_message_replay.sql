-- 仅新用户消息保存发送时的原文和上下文，旧消息不从展示文本猜测附件。
ALTER TABLE assistant_message ADD COLUMN replay_json TEXT NULL;
