-- v0.14：新增计次卡。师傅可给顾客某个项目充次数，完成服务时按项目扣次，全部写流水。
-- 应用 ddl-auto=update 会自动建表，本脚本用于已有库手工执行 / 生产核对。

CREATE TABLE IF NOT EXISTS `item_quotas` (
    `quota_id`    BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT   NOT NULL COMMENT '顾客ID',
    `item_id`     BIGINT   NOT NULL COMMENT '服务项目ID',
    `remaining`   INT      NOT NULL DEFAULT 0 COMMENT '剩余次数，不会小于 0',
    `create_time` DATETIME DEFAULT NULL,
    `update_time` DATETIME DEFAULT NULL,
    PRIMARY KEY (`quota_id`),
    UNIQUE KEY `uk_item_quota_user_item` (`user_id`, `item_id`),
    KEY `idx_item_quota_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='顾客项目计次余额表';

CREATE TABLE IF NOT EXISTS `quota_logs` (
    `log_id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`         BIGINT       NOT NULL COMMENT '顾客ID',
    `item_id`         BIGINT       NOT NULL COMMENT '服务项目ID',
    `change_count`    INT          NOT NULL COMMENT '变动次数：充值 +N，扣次 -N',
    `remaining_after` INT          NOT NULL COMMENT '变动后的剩余次数',
    `log_type`        VARCHAR(16)  NOT NULL COMMENT 'GRANT 充值 / DEDUCT 扣次',
    `appointment_id`  BIGINT       DEFAULT NULL COMMENT '扣次来源预约，充值为空',
    `operator_id`     BIGINT       DEFAULT NULL COMMENT '操作师傅ID',
    `remark`          VARCHAR(200) DEFAULT NULL COMMENT '备注',
    `create_time`     DATETIME     DEFAULT NULL,
    PRIMARY KEY (`log_id`),
    KEY `idx_quota_log_user` (`user_id`),
    KEY `idx_quota_log_item` (`user_id`, `item_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='计次流水表';
