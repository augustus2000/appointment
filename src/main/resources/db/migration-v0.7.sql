-- =============================================================
-- v0.7 迁移：个人资料增加「真实姓名」
-- 应用启动时 LegacySchemaMigrator 会自动补列，本脚本供手工执行兜底
-- =============================================================
USE `appointment`;

ALTER TABLE `users`
    ADD COLUMN `real_name` VARCHAR(32) DEFAULT NULL COMMENT '真实姓名' AFTER `avatar`;

-- 说明：
-- 1. nickname 仍是微信昵称，用于展示；real_name 是证件/登记用真实姓名。
-- 2. 三项都可空，顾客不填不影响预约。已存在的旧数据保持 NULL。
