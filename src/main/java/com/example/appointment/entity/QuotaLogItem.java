package com.example.appointment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * 一次计次变动的明细：这条流水动了哪个项目、几次、动完剩多少。
 * 一次充值 / 扣次可能涉及多个项目，流水（quota_logs）是主表、这里是子表。
 */
@Getter
@Setter
@Entity
@Table(name = "quota_log_items",
        indexes = {
                @Index(name = "idx_quota_log_item_log", columnList = "log_id"),
                @Index(name = "idx_quota_log_item_item", columnList = "item_id")
        })
public class QuotaLogItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_item_id")
    private Long id;

    @Column(name = "log_id", nullable = false)
    private Long logId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /** 这个项目本次变动：充值 +N，扣次 -N */
    @Column(name = "item_count", nullable = false)
    private int itemCount;

    /** 这个项目变动后的剩余次数 */
    @Column(name = "remaining_after", nullable = false)
    private int remainingAfter;
}
