package com.example.appointment.domain;

/**
 * 预约状态只有四个：待服务 / 已完成 / 已驳回 / 已取消。
 * <p>
 * 两个子状态不再单独占一个状态值：
 * <ul>
 *   <li>「待审核」（延展时段下单，等师傅通过）是 PENDING 的子状态，看 appointment.needReview；</li>
 *   <li>「待上传账单」（已结账但没传账单照片）是 COMPLETED 的子状态，看 appointment.billState。</li>
 * </ul>
 * 状态流转：下单直接落 PENDING（needReview 决定要不要师傅先审）；
 * 审核通过 = 清掉 needReview 且记 review_time，驳回转 REJECTED 并记理由；
 * PENDING 结账转 COMPLETED；师傅或用户取消转 CANCELLED 并记取消理由。
 */
public enum AppointmentStatus {
    PENDING("待服务"),
    COMPLETED("已完成"),
    /** 师傅驳回待审核预约，原因必填 */
    REJECTED("已驳回"),
    CANCELLED("已取消");

    private final String text;

    AppointmentStatus(String text) {
        this.text = text;
    }

    public String code() {
        return name().toLowerCase();
    }

    public String text() {
        return text;
    }
}
