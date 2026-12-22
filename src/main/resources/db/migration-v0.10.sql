-- v0.10：非核心时段预约需要师傅审核
-- 08:00-09:00、17:00-21:00 的预约落库为 REVIEW（待师傅审核）
-- 仅当早期 Hibernate 建表生成过 appointments_chk_1 时需要执行；没有约束可忽略

ALTER TABLE `appointments` DROP CHECK `appointments_chk_1`;
ALTER TABLE `appointments` ADD CONSTRAINT `appointments_chk_1`
    CHECK (`status` IN ('PENDING', 'REVIEW', 'CONFIRMED', 'COMPLETED', 'CANCELLED'));
