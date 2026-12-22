package com.example.appointment.entity;

import com.example.appointment.domain.QuotaLogType;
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
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 计次流水（主表）：一次充值 / 扣次就是一条，changeCount 充值为正、扣次为负。
 * 具体动了哪些项目、各几次，在 quota_log_items（子表）里。
 */
@Getter
@Setter
@Entity
@Table(name = "quota_logs",
        indexes = {
                @Index(name = "idx_quota_log_user", columnList = "user_id"),
                @Index(name = "idx_quota_log_item", columnList = "user_id,item_id")
        })
public class QuotaLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 只涉及一个项目时直接记在这里，多项目为空（明细看 quota_log_items） */
    @Column(name = "item_id")
    private Long itemId;

    /** 变动次数：充值 +N，扣次 -N */
    @Column(name = "change_count", nullable = false)
    private int changeCount;

    /** 变动后的剩余次数：多项目时为空，每个项目的余次看明细 */
    @Column(name = "remaining_after")
    private Integer remainingAfter;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "log_type", nullable = false, length = 16)
    private QuotaLogType logType;

    /** 扣次来自哪条预约，充值为空 */
    @Column(name = "appointment_id")
    private Long appointmentId;

    /** 操作人（师傅）ID */
    @Column(name = "operator_id")
    private Long operatorId;

    @Column(name = "remark", length = 200)
    private String remark;

    /**
     * 充值凭据图片（/uploads/xxx），多张时用英文逗号拼在一起；扣次为空；可以先充值后补。
     * 对外统一用 {@link #proofList()} 和 {@link #applyProofs(List)} 读写。
     */
    @Column(name = "proof", length = 1000)
    private String proof;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    /** 凭据地址列表，单张时就是长度为 1 的列表 */
    public List<String> proofList() {
        if (proof == null || proof.isBlank()) {
            return List.of();
        }
        return Arrays.stream(proof.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .toList();
    }

    /** 写回凭据地址列表：空列表存 null，重复地址去掉，最多 9 张 */
    public void applyProofs(List<String> proofs) {
        if (proofs == null || proofs.isEmpty()) {
            this.proof = null;
            return;
        }
        this.proof = proofs.stream()
                .map(item -> item == null ? "" : item.trim())
                .filter(item -> !item.isEmpty())
                .distinct()
                .limit(9)
                .collect(Collectors.joining(","));
    }

    @PrePersist
    void onCreate() {
        createTime = LocalDateTime.now();
    }
}
