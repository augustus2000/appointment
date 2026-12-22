package com.example.appointment.domain;

/** 备份记录状态 */
public enum BackupStatus {
    /** 正在跑 mysqldump */
    RUNNING,
    /** 成功，文件可用 */
    OK,
    /** 失败，原因写在 message */
    FAIL
}
