-- v0.11：代客预约支持「新客」
-- 师傅给没有小程序账号的客人代下单时，预约不关联 users，user_id 必须允许为空。
ALTER TABLE `appointments`
    MODIFY COLUMN `user_id` BIGINT NULL COMMENT '预约用户ID；代客预约的新客为空';
