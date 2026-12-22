package com.example.appointment.repository;

import com.example.appointment.domain.QuotaLogType;
import com.example.appointment.entity.QuotaLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface QuotaLogRepository extends JpaRepository<QuotaLog, Long> {

    List<QuotaLog> findTop50ByUserIdOrderByIdDesc(Long userId);

    /** 某师傅操作过的某一类流水（师傅端「扣费服务」查自己扣过的所有记录） */
    List<QuotaLog> findByOperatorIdAndLogTypeOrderByIdDesc(Long operatorId, QuotaLogType logType);

    /** 某条预约产生的扣次流水（补打小票时还原当时扣了什么、扣完剩几次） */
    List<QuotaLog> findByAppointmentIdOrderByIdAsc(Long appointmentId);
}
