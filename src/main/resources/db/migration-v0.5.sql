-- =============================================================
-- v0.5 迁移：取消账号密码，改为「微信手机号 + 角色」唯一
-- 适用于从带有 account / password_hash / must_change_pwd 的旧表升级
-- 执行前请备份数据库；执行完再启动应用（ddl-auto=update 会补齐其余差异）
-- =============================================================
USE `appointment`;

-- 1. 老数据里 account 就是手机号的，补到 phone 上（顾客 / 微信登录用户）
UPDATE `users`
SET `phone` = `account`
WHERE (`phone` IS NULL OR `phone` = '')
  AND `account` REGEXP '^1[0-9]{10}$';

-- 2. 老的管理员 / 师傅如果没有手机号，先占一个唯一值避免非空约束失败，
--    启动后到后台把手机号改成真实号码（或直接改这几行）
UPDATE `users`
SET `phone` = CONCAT('0000000', LPAD(`user_id`, 4, '0'))
WHERE `phone` IS NULL OR `phone` = '';

-- 3. 删除旧索引与旧字段
ALTER TABLE `users` DROP INDEX `uk_users_account`;
ALTER TABLE `users` DROP COLUMN `account`;
ALTER TABLE `users` DROP COLUMN `password_hash`;
ALTER TABLE `users` DROP COLUMN `must_change_pwd`;

-- 4. 手机号收紧为 20 位非空，并加「手机号 + 角色」唯一
ALTER TABLE `users` MODIFY `phone` VARCHAR(20) NOT NULL COMMENT '微信手机号，同时是登录标识';
ALTER TABLE `users` ADD UNIQUE KEY `uk_users_phone_role` (`phone`, `role`);

-- 5. 管理员手机号：直接把 app.admin.phone 配成你的号码，应用启动会自动建/修复 ADMIN 记录
