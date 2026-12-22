-- v0.22 数据库备份
-- ddl-auto=update 也会自动建这两张表；这里留一份给手工执行/线上 validate 模式的库。

CREATE TABLE IF NOT EXISTS `backup_records` (
  `backup_id`      BIGINT       NOT NULL AUTO_INCREMENT,
  `file_name`      VARCHAR(120) NOT NULL COMMENT 'uploads/backup 下的文件名，如 appointment-20261222-020000.sql.gz',
  `backup_date`    DATE         NOT NULL COMMENT '备份归属日期，客户端判断当天是否已下载',
  `size_bytes`     BIGINT       DEFAULT NULL,
  `status`         VARCHAR(16)  NOT NULL COMMENT 'RUNNING / OK / FAIL',
  `message`        VARCHAR(500) DEFAULT NULL COMMENT '失败原因或耗时',
  `trigger_type`   VARCHAR(16)  NOT NULL DEFAULT 'SCHEDULE' COMMENT 'SCHEDULE / MANUAL',
  `started_at`     DATETIME     NOT NULL,
  `finished_at`    DATETIME     DEFAULT NULL,
  `download_count` INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`backup_id`),
  KEY `idx_backup_records_date` (`backup_date`),
  KEY `idx_backup_records_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据库备份记录';

CREATE TABLE IF NOT EXISTS `backup_settings` (
  `setting_id`        BIGINT      NOT NULL COMMENT '固定 1',
  `enabled`           TINYINT(1)  NOT NULL DEFAULT 1,
  `backup_time`       VARCHAR(5)  NOT NULL DEFAULT '02:00' COMMENT '每天几点备份 HH:mm',
  `keep_days`         INT         NOT NULL DEFAULT 14,
  `download_password` VARCHAR(64) NOT NULL COMMENT '打印客户端下载备份的密码',
  `updated_at`        DATETIME    DEFAULT NULL,
  PRIMARY KEY (`setting_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据库备份设置（单行）';

INSERT INTO `backup_settings` (`setting_id`, `enabled`, `backup_time`, `keep_days`, `download_password`, `updated_at`)
SELECT 1, 1, '02:00', 14, 'augustus-backup', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `backup_settings` WHERE `setting_id` = 1);
