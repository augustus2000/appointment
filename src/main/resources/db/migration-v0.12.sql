-- v0.12：预约状态机简化为 待服务(PENDING) / 待审核(REVIEW) / 已完成(COMPLETED) / 已取消(CANCELLED)
-- 「已确认(CONFIRMED)」并入待服务；同时记录审核、驳回、取消、完成时间与驳回原因。

UPDATE `appointments` SET `status` = 'PENDING' WHERE `status` = 'CONFIRMED';

ALTER TABLE `appointments`
    ADD COLUMN `reject_reason` VARCHAR(255) NULL COMMENT '驳回原因',
    ADD COLUMN `review_time`   DATETIME     NULL COMMENT '审核通过时间',
    ADD COLUMN `reject_time`   DATETIME     NULL COMMENT '驳回时间',
    ADD COLUMN `cancel_time`   DATETIME     NULL COMMENT '取消时间',
    ADD COLUMN `complete_time` DATETIME     NULL COMMENT '服务完成时间';

ALTER TABLE `appointments` DROP CHECK `appointments_chk_1`;
ALTER TABLE `appointments`
    ADD CONSTRAINT `appointments_chk_1`
    CHECK (`status` IN ('PENDING', 'REVIEW', 'COMPLETED', 'CANCELLED'));
