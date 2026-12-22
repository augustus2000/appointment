package com.example.appointment.entity;

import com.example.appointment.domain.PrintJobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 打印任务：结账时生成一条，payload 是账单内容（JSON），
 * 由 WebSocket 推给在线的打印客户端，客户端打完回执改状态。
 */
@Getter
@Setter
@Entity
@Table(name = "print_jobs", indexes = {
        @Index(name = "idx_print_jobs_status", columnList = "status"),
        @Index(name = "idx_print_jobs_appointment", columnList = "appointment_id")
})
public class PrintJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "print_job_id")
    private Long id;

    @Column(name = "appointment_id")
    private Long appointmentId;

    /** 账单号，如 P20261220-00025；测试单为 TEST-时间戳 */
    @Column(name = "bill_no", nullable = false, length = 40)
    private String billNo;

    /** 目标设备；为空表示广播给所有在线客户端 */
    @Column(name = "device_id", length = 64)
    private String deviceId;

    /** 账单内容 JSON（店名、顾客、师傅、预约项目、服务项目、扣费明细等） */
    @Column(name = "payload", columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private PrintJobStatus status = PrintJobStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    @Column(name = "error", length = 255)
    private String error;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "printed_at")
    private LocalDateTime printedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
