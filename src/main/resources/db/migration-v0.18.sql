-- v0.18：预约加账单照片 + 账单状态，支撑「结账」流程。
--   bill_state = pending  → 待上传账单（结账时没传照片），挂在师傅「待处理单」tab 里
--   bill_state = uploaded → 账单照片已传
-- 老的已完成单 bill_state 为空，表示「完成服务」时代的单，不欠账单，不会进待处理单。
ALTER TABLE `appointments`
    ADD COLUMN `bill_proof` VARCHAR(255) DEFAULT NULL COMMENT '账单照片' AFTER `complete_time`,
    ADD COLUMN `bill_state` VARCHAR(16) DEFAULT NULL COMMENT 'pending=待上传账单 / uploaded=已上传' AFTER `bill_proof`;
