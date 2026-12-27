-- 单资料仍使用原外键。多附件保留选择顺序，每次检索重新校验归属与解析状态。
ALTER TABLE assistant_session ADD COLUMN current_material_ids VARCHAR(128) NULL;
