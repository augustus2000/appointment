-- 充值凭据支持多张：一列存多个地址（英文逗号分隔），长度扩到 1000
ALTER TABLE `quota_logs`
    MODIFY COLUMN `proof` VARCHAR(1000) DEFAULT NULL COMMENT '充值凭据图片（/uploads/xxx），多张用英文逗号分隔，扣次为空';
