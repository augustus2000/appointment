-- v0.19：预约状态统一成四个（待服务 / 已完成 / 已驳回 / 已取消）。
-- 「待审核」降级为待服务的子状态：need_review=1 表示等师傅通过或驳回；
-- 「待上传账单」本来就是已完成的子状态（bill_state=pending），无需改。
ALTER TABLE `appointments`
    ADD COLUMN `need_review` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '待服务子状态：1=等师傅审核' AFTER `status`;

UPDATE `appointments` SET `need_review` = 1 WHERE `status` = 'REVIEW';
UPDATE `appointments` SET `status` = 'PENDING' WHERE `status` = 'REVIEW';
