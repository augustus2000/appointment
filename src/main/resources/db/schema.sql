-- =============================================================
-- 预约小程序数据库脚本（MySQL 8.0+）
-- 说明：应用默认 ddl-auto=update 会自动建表，本脚本用于手工初始化 / 生产环境核对
-- =============================================================
CREATE DATABASE IF NOT EXISTS `appointment`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

USE `appointment`;

-- 用户表：统一存储 user / worker / admin
-- 唯一登录方式是微信 openid：没有 account / password_hash / 手机号登录，openid + 角色 唯一
-- phone 只是联系号码，可为空；顾客下单时自行填写联系电话
CREATE TABLE IF NOT EXISTS `users` (
    `user_id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `role`            VARCHAR(16)  NOT NULL DEFAULT 'USER' COMMENT '角色：USER/WORKER/ADMIN',
    `status`          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/BANNED/PENDING（待绑定）',
    `open_id`         VARCHAR(128) DEFAULT NULL COMMENT '微信 openid，登录标识',
    `nickname`        VARCHAR(64)  DEFAULT NULL COMMENT '昵称/姓名',
    `avatar`          VARCHAR(500) DEFAULT NULL COMMENT '头像地址',
    `real_name`       VARCHAR(32)  DEFAULT NULL COMMENT '真实姓名',
    `gender`          INT          DEFAULT NULL COMMENT '微信性别：0未知 1男 2女',
    `expertise_field` VARCHAR(100) DEFAULT NULL COMMENT '擅长领域（师傅）',
    `expertise_intro` VARCHAR(500) DEFAULT NULL COMMENT '擅长简介（师傅）',
    `phone`           VARCHAR(20)  DEFAULT NULL COMMENT '联系号码，可为空',
    `bind_token`      VARCHAR(32)  DEFAULT NULL COMMENT '师傅绑定用一次性绑定码，绑定后清空',
    `bind_expire`     DATETIME     DEFAULT NULL COMMENT '绑定码过期时间（30 分钟）',
    `create_time`     DATETIME     DEFAULT NULL,
    `update_time`     DATETIME     DEFAULT NULL,
    PRIMARY KEY (`user_id`),
    UNIQUE KEY `uk_users_open_id_role` (`open_id`, `role`),
    KEY `idx_users_role` (`role`),
    KEY `idx_users_open_id` (`open_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用户表';

-- 预约表
CREATE TABLE IF NOT EXISTS `appointments` (
    `appointment_id` BIGINT       NOT NULL AUTO_INCREMENT COMMENT '预约ID',
    `user_id`        BIGINT       NULL COMMENT '预约用户ID；代客预约的新客为空',
    `worker_id`      BIGINT       NOT NULL COMMENT '服务师傅ID',
    `appoint_date`   DATE         NOT NULL COMMENT '预约日期',
    `appoint_time`   VARCHAR(32)  NOT NULL COMMENT '预约时段',
    `item_id`        BIGINT       DEFAULT NULL COMMENT '服务项目ID',
    `item_remark`    VARCHAR(255) DEFAULT NULL COMMENT '项目备注（选「其他」必填）',
    `status`         VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING(待服务)/COMPLETED(已完成)/REJECTED(已驳回)/CANCELLED(已取消)',
    `need_review`    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '待服务子状态：1=等师傅审核（延展时段下单）',
    `contact_name`   VARCHAR(64)  DEFAULT NULL COMMENT '联系人姓名',
    `contact_phone`  VARCHAR(32)  DEFAULT NULL COMMENT '联系电话',
    `remark`         VARCHAR(255) DEFAULT NULL COMMENT '预约备注',
    `reject_reason`  VARCHAR(255) DEFAULT NULL COMMENT '驳回原因',
    `cancel_reason`  VARCHAR(255) DEFAULT NULL COMMENT '取消原因',
    `review_time`    DATETIME     DEFAULT NULL COMMENT '审核通过时间',
    `reject_time`    DATETIME     DEFAULT NULL COMMENT '驳回时间',
    `cancel_time`    DATETIME     DEFAULT NULL COMMENT '取消时间',
    `complete_time`  DATETIME     DEFAULT NULL COMMENT '服务完成（结账）时间',
    `bill_proof`     VARCHAR(1000) DEFAULT NULL COMMENT '账单照片（多张英文逗号分隔）',
    `bill_state`     VARCHAR(16)  DEFAULT NULL COMMENT 'pending=待上传账单 / uploaded=已上传',
    `create_time`    DATETIME     DEFAULT NULL,
    `update_time`    DATETIME     DEFAULT NULL,
    PRIMARY KEY (`appointment_id`),
    KEY `idx_appointments_user` (`user_id`),
    KEY `idx_appointments_worker` (`worker_id`),
    KEY `idx_appointments_date` (`appoint_date`),
    KEY `idx_appointments_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='预约记录表';

-- 服务项目字典
CREATE TABLE IF NOT EXISTS `service_items` (
    `item_id`     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '项目ID',
    `item_name`   VARCHAR(64)  NOT NULL COMMENT '项目名称',
    `item_desc`   VARCHAR(255) DEFAULT NULL COMMENT '项目描述',
    `status`      VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/DISABLED',
    `is_builtin`  BIT(1)       NOT NULL DEFAULT b'0' COMMENT '是否内置（1=是，不可删除）',
    `create_time` DATETIME     DEFAULT NULL,
    `update_time` DATETIME     DEFAULT NULL,
    PRIMARY KEY (`item_id`),
    UNIQUE KEY `uk_items_name` (`item_name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='服务项目表';

-- 师傅不可约时段（按天 + 时段，由各师傅自己维护）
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

-- 内置服务项目「其他」
INSERT INTO `service_items` (`item_name`, `item_desc`, `status`, `is_builtin`, `create_time`, `update_time`)
SELECT '其他', '未在上方列出的服务，请在备注中说明', 'ACTIVE', b'1', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `service_items` WHERE `item_name` = '其他');

-- 管理员由应用启动时按 app.admin.open-id 自动创建（系统无密码，只能用该微信号登录）
-- 获取 openid：用微信打开小程序登录一次 → 「我的」页点「复制 openid」
-- 手工写入示例：
-- INSERT INTO `users` (`role`, `status`, `open_id`, `nickname`, `create_time`, `update_time`)
-- VALUES ('ADMIN', 'ACTIVE', '你的openid', '超级管理员', NOW(), NOW());
-- 计次卡：顾客在某个服务项目上的剩余次数（一个顾客 + 一个项目一行）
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

-- 计次流水（主表）：一次充值 / 扣次就是一条，change_count 充值为正、扣次为负；
-- 具体动了哪些项目、各几次在 quota_log_items 子表里
CREATE TABLE IF NOT EXISTS `quota_logs` (
    `log_id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`         BIGINT       NOT NULL COMMENT '顾客ID',
    `item_id`         BIGINT       DEFAULT NULL COMMENT '服务项目ID，一次操作涉及多个项目时为空（明细见 quota_log_items）',
    `change_count`    INT          NOT NULL COMMENT '本次操作总变动次数：充值 +N，扣次 -N',
    `remaining_after` INT          DEFAULT NULL COMMENT '变动后的剩余次数，多项目时为空（明细见 quota_log_items）',
    `log_type`        VARCHAR(16)  NOT NULL COMMENT 'GRANT 充值 / DEDUCT 扣次',
    `appointment_id`  BIGINT       DEFAULT NULL COMMENT '扣次来源预约，充值为空',
    `operator_id`     BIGINT       DEFAULT NULL COMMENT '操作师傅ID',
    `remark`          VARCHAR(200) DEFAULT NULL COMMENT '备注',
    `proof`           VARCHAR(1000) DEFAULT NULL COMMENT '充值凭据图片（/uploads/xxx），多张用英文逗号分隔，扣次为空',
    `create_time`     DATETIME     DEFAULT NULL,
    PRIMARY KEY (`log_id`),
    KEY `idx_quota_log_user` (`user_id`),
    KEY `idx_quota_log_item` (`user_id`, `item_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='计次流水表';

-- 计次流水明细（子表）：一条流水可能涉及多个项目，每个项目一行
CREATE TABLE IF NOT EXISTS `quota_log_items` (
    `log_item_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `log_id`          BIGINT NOT NULL COMMENT '所属流水ID',
    `item_id`         BIGINT NOT NULL COMMENT '服务项目ID',
    `item_count`      INT    NOT NULL COMMENT '该项目本次变动次数：充值 +N，扣次 -N',
    `remaining_after` INT    NOT NULL COMMENT '该项目变动后的剩余次数',
    PRIMARY KEY (`log_item_id`),
    KEY `idx_quota_log_item_log` (`log_id`),
    KEY `idx_quota_log_item_item` (`item_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='计次流水明细表';
