-- v0.21 打印客户端改成 WebSocket 长连接：服务端主动下发小票任务
CREATE TABLE IF NOT EXISTS `print_jobs` (
    `print_job_id`   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `appointment_id` BIGINT       DEFAULT NULL COMMENT '关联预约；测试单为空',
    `bill_no`        VARCHAR(40)  NOT NULL COMMENT '账单号，如 P20261220-00025',
    `device_id`      VARCHAR(64)  DEFAULT NULL COMMENT '打印设备；空=广播给所有在线客户端',
    `payload`        TEXT COMMENT '账单内容 JSON（店名/顾客/师傅/预约项目/服务项目/扣费明细）',
    `status`         VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT/PRINTED/FAILED',
    `attempts`       INT          NOT NULL DEFAULT 0 COMMENT '下发次数',
    `error`          VARCHAR(255) DEFAULT NULL COMMENT '失败原因（客户端回执）',
    `created_at`     DATETIME     NOT NULL COMMENT '生成时间',
    `sent_at`        DATETIME     DEFAULT NULL COMMENT '推送给客户端的时间',
    `printed_at`     DATETIME     DEFAULT NULL COMMENT '客户端回执时间',
    PRIMARY KEY (`print_job_id`),
    UNIQUE KEY `uk_print_jobs_bill` (`bill_no`),
    KEY `idx_print_jobs_status` (`status`),
    KEY `idx_print_jobs_appointment` (`appointment_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='打印任务（小票）';
