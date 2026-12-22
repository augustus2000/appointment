package com.example.appointment.entity;

import com.example.appointment.domain.AppointmentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约记录表。
 */
@Getter
@Setter
@Entity
@Table(name = "appointments", indexes = {
        @Index(name = "idx_appointments_user", columnList = "user_id"),
        @Index(name = "idx_appointments_worker", columnList = "worker_id"),
        @Index(name = "idx_appointments_date", columnList = "appoint_date"),
        @Index(name = "idx_appointments_status", columnList = "status")
})
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "appointment_id")
    private Long id;

    /** 归属顾客；代客预约的「新客」没有系统账号，此列为空 */
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "worker_id", nullable = false)
    private Long workerId;

    @Column(name = "appoint_date", nullable = false)
    private LocalDate appointDate;

    /** 预约时段，如 "09:00-10:00" */
    @Column(name = "appoint_time", nullable = false, length = 32)
    private String appointTime;

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "item_remark", length = 255)
    private String itemRemark;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private AppointmentStatus status = AppointmentStatus.PENDING;

    /**
     * 「待审核」子状态：08:00 之前、17:00 及以后开场的时段的预约，下单时为 true，
     * 师傅通过后清掉；状态本身仍是 PENDING（待服务）。
     */
    @Column(name = "need_review", nullable = false)
    private boolean needReview = false;

    @Column(name = "contact_name", length = 64)
    private String contactName;

    @Column(name = "contact_phone", length = 32)
    private String contactPhone;

    @Column(name = "remark", length = 255)
    private String remark;

    /** 驳回原因（师傅驳回非核心时段时必填） */
    @Column(name = "reject_reason", length = 255)
    private String rejectReason;

    /** 审核通过时间 */
    @Column(name = "review_time")
    private LocalDateTime reviewTime;

    /** 驳回时间 */
    @Column(name = "reject_time")
    private LocalDateTime rejectTime;

    /** 取消原因（师傅取消待服务预约时必填） */
    @Column(name = "cancel_reason", length = 255)
    private String cancelReason;

    /** 取消时间（用户或师傅取消） */
    @Column(name = "cancel_time")
    private LocalDateTime cancelTime;

    /** 服务完成时间 */
    @Column(name = "complete_time")
    private LocalDateTime completeTime;

    /**
     * 账单照片（/uploads/bill/xxx），结账时可传也可事后补。
     * 已完成但这里为空 = 待上传账单，会挂在师傅的待处理单里催。
     * 允许一次传多张（小票 + 支付截图 + 聊天记录），多张用英文逗号拼在一起。
     */
    @Column(name = "bill_proof", length = 1000)
    private String billProof;

    /**
     * 账单状态：pending=待上传账单（结账时没传照片） / uploaded=已上传。
     * 老系统「完成服务」时代的已完成单这里是空，不算欠账单，不会进待处理单。
     */
    @Column(name = "bill_state", length = 16)
    private String billState;

    /** 账单照片上传（或结账时随手上传）的时间，老数据可能为空 */
    @Column(name = "bill_upload_time")
    private LocalDateTime billUploadTime;

    /** 账单文字说明（和照片一起传）：口头约定、分次付款、退款协商之类，写清楚以后不用翻聊天记录 */
    @Column(name = "bill_remark", length = 255)
    private String billRemark;

    /** 现金收费单的合计金额（元）；扣次单为空 */
    @Column(name = "bill_amount", precision = 10, scale = 2)
    private BigDecimal billAmount;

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