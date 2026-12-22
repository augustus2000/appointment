package com.example.appointment.dto;

import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 管理员调整预约（师傅 / 日期 / 时段 / 项目 / 状态），只传需要变更的字段。
 */
public record AppointmentUpdateRequest(
        Long workerId,
        LocalDate appointDate,
        String appointTime,
        Long itemId,
        @Size(max = 200, message = "项目备注最长 200 字") String itemRemark,
        String status
) {
}