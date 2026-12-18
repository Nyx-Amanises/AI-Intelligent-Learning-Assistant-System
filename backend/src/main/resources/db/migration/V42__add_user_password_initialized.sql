ALTER TABLE sys_user
    ADD COLUMN password_initialized TINYINT(1) NOT NULL DEFAULT 1
    COMMENT '是否已初始化登录密码：1=已设置，0=第三方或邮箱免密创建尚未设置'
    AFTER password_hash;
