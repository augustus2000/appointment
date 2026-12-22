package com.example.appointment.domain;

/**
 * 账号状态：active 正常 / banned 封禁（师傅角色下即“禁用”）/ pending 待绑定（后台新建的师傅，还没扫码绑定微信）。
 */
public enum UserStatus {
    ACTIVE,
    BANNED,
    PENDING;

    public String code() {
        return name().toLowerCase();
    }
}
