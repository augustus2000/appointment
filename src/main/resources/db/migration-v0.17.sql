-- v0.17 计次流水改主子表：一次充值 / 扣次只记一条 quota_logs，涉及多个项目时明细进 quota_log_items
-- 本地库执行：mysql -uroot -p appointment < migration-v0.17.sql

-- 主表的项目 / 余次列改可空：多项目时留空，总数记 change_count
ALTER TABLE `quota_logs`
    MODIFY COLUMN `item_id` BIGINT DEFAULT NULL COMMENT '服务项目ID，一次操作涉及多个项目时为空（明细见 quota_log_items）',
    MODIFY COLUMN `remaining_after` INT DEFAULT NULL COMMENT '变动后的剩余次数，多项目时为空（明细见 quota_log_items）',
    MODIFY COLUMN `change_count` INT NOT NULL COMMENT '本次操作总变动次数：充值 +N，扣次 -N';

-- 明细子表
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

-- 老数据回填：每条旧流水只有一个项目，直接生成一行明细
INSERT INTO `quota_log_items` (`log_id`, `item_id`, `item_count`, `remaining_after`)
SELECT l.`log_id`, l.`item_id`, l.`change_count`, l.`remaining_after`
FROM `quota_logs` l
WHERE l.`item_id` IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM `quota_log_items` i WHERE i.`log_id` = l.`log_id`);
