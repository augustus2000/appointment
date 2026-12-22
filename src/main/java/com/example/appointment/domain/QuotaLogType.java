package com.example.appointment.domain;

/**
 * 计次流水类型：GRANT 充值（师傅给顾客加次数），DEDUCT 扣次（服务完成后扣减）。
 */
public enum QuotaLogType {

    GRANT("充值"),
    DEDUCT("扣次");

    private final String text;

    QuotaLogType(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }
}
