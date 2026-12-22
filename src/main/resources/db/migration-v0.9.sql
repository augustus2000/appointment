-- v0.9：禁约日期（管理员按天）→ 师傅不可约时段（师傅自己按天 + 时段）
-- 1. 新建师傅不可约时段表
CREATE TABLE IF NOT EXISTS `worker_block_slots` (
    `block_id`    BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `worker_id`   BIGINT      NOT NULL COMMENT '师傅ID',
    `block_date`  DATE        NOT NULL COMMENT '日期',
    `time_slot`   VARCHAR(32) NOT NULL COMMENT '时段，如 09:00-10:00',
    `create_time` DATETIME    DEFAULT NULL,
    PRIMARY KEY (`block_id`),
    UNIQUE KEY `uk_worker_block_slot` (`worker_id`, `block_date`, `time_slot`),
    KEY `idx_worker_block_date` (`worker_id`, `block_date`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='师傅不可约时段表';

-- 2. 旧的全站禁约日期表已停用：代码不再读写，保留数据不自动删除。
--    确认无需回溯后，可手工执行：DROP TABLE IF EXISTS `block_dates`;
