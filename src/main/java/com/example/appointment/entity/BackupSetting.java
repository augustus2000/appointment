package com.example.appointment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 备份设置：全表只有一行（id = 1），管理员在 Web 后台改。
 * 没这行时按 application.yml 的 app.backup.* 兜底，启动后由 DataInitializer 建出来。
 */
@Getter
@Setter
@Entity
@Table(name = "backup_settings")
public class BackupSetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "setting_id")
    private Long id = SINGLETON_ID;

    /** 每天自动备份开关 */
    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** 每天几点跑，HH:mm */
    @Column(name = "backup_time", nullable = false, length = 5)
    private String backupTime = "02:00";

    /** 备份文件保留天数，超期删除（含记录） */
    @Column(name = "keep_days", nullable = false)
    private int keepDays = 14;

    /** 打印客户端下载备份时要输入的密码 */
    @Column(name = "download_password", nullable = false, length = 64)
    private String downloadPassword = "";

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
