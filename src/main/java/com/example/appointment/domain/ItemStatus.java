package com.example.appointment.domain;

/**
 * 服务项目状态：active 启用 / disabled 停用。
 */
public enum ItemStatus {
    ACTIVE,
    DISABLED;

    public String code() {
        return name().toLowerCase();
    }
}