package com.example.appointment.repository;

import com.example.appointment.domain.BackupStatus;
import com.example.appointment.entity.BackupRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BackupRecordRepository extends JpaRepository<BackupRecord, Long> {

    List<BackupRecord> findTop60ByOrderByIdDesc();

    /** 某天最近一次成功的备份：客户端启动补下时用 */
    Optional<BackupRecord> findFirstByBackupDateAndStatusOrderByIdDesc(LocalDate backupDate, BackupStatus status);

    boolean existsByBackupDateAndStatus(LocalDate backupDate, BackupStatus status);

    /** 今天是否已经跑过（成功或还在跑），避免定时任务一分钟内重复触发 */
    boolean existsByBackupDateAndStatusIn(LocalDate backupDate, List<BackupStatus> statuses);

    List<BackupRecord> findByStatusAndStartedAtBefore(BackupStatus status, LocalDateTime time);

    List<BackupRecord> findByBackupDateBefore(LocalDate date);

    void deleteByBackupDateBefore(LocalDate date);
}
