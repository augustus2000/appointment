package com.example.appointment.dto;

/**
 * 单个时段的可约状态。
 */
public record SlotVO(String slot, boolean available, String reason, boolean review) {
}
