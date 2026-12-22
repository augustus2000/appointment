package com.example.appointment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 账单打印模板：一段带 {{占位符}} 的 HTML/CSS，服务端按账单字段渲染成完整 HTML 后
 * 随打印任务下发，客户端只负责把 HTML 变成点阵/文本，不参与排版。
 *
 * 多版本共存：每次保存都是新版本，code 相同、version 递增，取版本号最大的那条生效。
 * 这样改错了能回滚，也能看出「这张单是哪版模板打的」。
 */
@Getter
@Setter
@Entity
@Table(name = "bill_templates")
public class BillTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "template_id")
    private Long id;

    /** 纸型/用途标识，58mm 小票固定 bill-58 */
    @Column(name = "code", nullable = false, length = 32)
    private String code;

    @Column(name = "name", length = 64)
    private String name;

    @Column(name = "version", nullable = false)
    private int version = 1;

    /**
     * 用这份模板需要的最低客户端版本，如 0.3.0。
     * 客户端版本低于它的会退回自己内置的模板，避免打出认不出的版式。
     */
    @Column(name = "min_client_version", length = 16)
    private String minClientVersion;

    /** 模板 HTML，含 {{shopName}} {{serviceRows}} 等占位符 */
    @Column(name = "html", columnDefinition = "MEDIUMTEXT")
    private String html;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
