-- 笔记、打卡和公共资源操作无需绑定个人资料，已有生成任务仍由服务校验资料归属。
ALTER TABLE assistant_action MODIFY COLUMN material_id BIGINT NULL;
