package com.example.appointment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 顾客在某个服务项目上的剩余次数（计次卡）。
 * 一个顾客 + 一个项目只有一行，充值加、完成扣，所有变动都写 quota_logs。
 */
@Getter
@Setter
@Entity
@Table(name = "item_quotas",
        uniqueConstraints = @UniqueConstraint(name = "uk_item_quota_user_item",
                columnNames = {"user_id", "item_id"}),
        indexes = @Index(name = "idx_item_quota_user", columnList = "user_id"))
public class ItemQuota {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "quota_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /** 剩余次数，不会小于 0 */
    @Column(name = "remaining", nullable = false)
    private int remaining = 0;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    @Column(name = "update_time")
    private LocalDateTime updateTime;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createTime = now;
        updateTime = now;
    }

    @PreUpdate
    void onUpdate() {
        updateTime = LocalDateTime.now();
    }
}
