package com.example.appointment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 师傅不可约时段：一个师傅在某天的某个时段不可被预约。
 */
@Getter
@Setter
@Entity
@Table(name = "worker_block_slots",
        uniqueConstraints = @UniqueConstraint(name = "uk_worker_block_slot",
                columnNames = {"worker_id", "block_date", "time_slot"}),
        indexes = @Index(name = "idx_worker_block_date", columnList = "worker_id,block_date"))
public class WorkerBlockSlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "block_id")
    private Long id;

    @Column(name = "worker_id", nullable = false)
    private Long workerId;

    @Column(name = "block_date", nullable = false)
    private LocalDate blockDate;

    /** 时段，如 "09:00-10:00" */
    @Column(name = "time_slot", nullable = false, length = 32)
    private String timeSlot;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    @PrePersist
    void onCreate() {
        createTime = LocalDateTime.now();
    }
}
