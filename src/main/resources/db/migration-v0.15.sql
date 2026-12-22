-- v0.15：充值凭据。师傅充次数时可以拍 / 传一张收款凭据图，当时没传的后面在流水里补。
-- 应用 ddl-auto=update 会在启动时自动加列，本脚本用于已有库手工执行 / 生产核对。

ALTER TABLE `quota_logs`
    ADD COLUMN `proof` VARCHAR(255) DEFAULT NULL COMMENT '充值凭据图片（/uploads/xxx），扣次为空' AFTER `remark`;
