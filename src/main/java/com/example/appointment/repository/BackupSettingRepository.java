package com.example.appointment.repository;

import com.example.appointment.entity.BackupSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BackupSettingRepository extends JpaRepository<BackupSetting, Long> {
}
