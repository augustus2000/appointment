package com.example.appointment.entity;

import com.example.appointment.domain.BackupStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 数据库备份记录：每跑一次 mysqldump 落一条。
 * 文件本身在 {@code uploads/backup/} 下，这里只存文件名和大小，方便后台和客户端列表 + 下载。
 */
@Getter
@Setter
@Entity
@Table(name = "backup_records", indexes = {
        @Index(name = "idx_backup_records_date", columnList = "backup_date"),
        @Index(name = "idx_backup_records_status", columnList = "status")
})
public class BackupRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "backup_id")
    private Long id;

    /** 落在 uploads/backup 下的文件名，如 appointment-20261222-020000.sql.gz */
    @Column(name = "file_name", nullable = false, length = 120)
    private String fileName;

    /** 备份归属日期，客户端用它判断"今天凌晨那份下了没" */
    @Column(name = "backup_date", nullable = false)
    private LocalDate backupDate;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private BackupStatus status = BackupStatus.RUNNING;

    /** 失败原因 / 成功时的耗时说明 */
    @Column(name = "message", length = 500)
    private String message;

    /** SCHEDULE：定时触发；MANUAL：后台点「立即备份」 */
    @Column(name = "trigger_type", nullable = false, length = 16)
    private String triggerType = "SCHEDULE";

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    /** 被客户端下载过几次（只做参考，不做权限） */
    @Column(name = "download_count", nullable = false)
    private int downloadCount = 0;
}
