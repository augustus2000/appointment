-- v0.13：拆分「已驳回(REJECTED)」与「已取消(CANCELLED)」；取消也记录理由。
-- 旧的驳回记录是 CANCELLED + reject_reason，这里改回 REJECTED。

ALTER TABLE `appointments`
    ADD COLUMN `cancel_reason` VARCHAR(255) NULL COMMENT '取消原因';

UPDATE `appointments` SET `status` = 'REJECTED'
WHERE `status` = 'CANCELLED' AND `reject_reason` IS NOT NULL;

ALTER TABLE `appointments` DROP CHECK `appointments_chk_1`;
ALTER TABLE `appointments`
    ADD CONSTRAINT `appointments_chk_1`
    CHECK (`status` IN ('PENDING', 'REVIEW', 'COMPLETED', 'REJECTED', 'CANCELLED'));
