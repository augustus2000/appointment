-- =============================================================
-- v0.6 迁移：登录标识由「手机号」改为「微信 openid」
-- 适用于已有 v0.5 数据库（users 表有 phone NOT NULL + uk_users_phone_role）
-- 应用启动时 LegacySchemaMigrator 会自动做这些事，本脚本供手工执行兜底
-- =============================================================
USE `appointment`;

-- 1. 新增 openid 与性别字段
ALTER TABLE `users`
    ADD COLUMN `open_id` VARCHAR(128) DEFAULT NULL COMMENT '微信 openid，登录标识' AFTER `status`,
    ADD COLUMN `gender` INT DEFAULT NULL COMMENT '微信性别：0未知 1男 2女';

-- 2. 手机号不再是登录标识：去掉 (phone, role) 唯一约束，允许为空
ALTER TABLE `users` DROP INDEX `uk_users_phone_role`;
ALTER TABLE `users` MODIFY `phone` VARCHAR(20) NULL COMMENT '联系号码，可为空';

-- 3. 新增 openid + 角色 唯一
ALTER TABLE `users` ADD UNIQUE KEY `uk_users_open_id_role` (`open_id`, `role`);
ALTER TABLE `users` ADD KEY `idx_users_open_id` (`open_id`);

-- 4. 老数据：同一个微信号下既有顾客又有师傅时，用同一个 openid 写两条记录即可
--    老记录 open_id 为空时不影响登录（不会被任何 openid 匹配到），
--    管理员老记录会在配置 ADMIN_OPEN_ID 后由 DataInitializer 自动绑定。
