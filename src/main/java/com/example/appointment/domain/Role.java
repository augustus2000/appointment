package com.example.appointment.domain;

/**
 * 角色：普通用户 / 师傅（员工） / 超级管理员。
 */
public enum Role {
    USER,
    WORKER,
    ADMIN;

    public String code() {
        return name().toLowerCase();
    }
}