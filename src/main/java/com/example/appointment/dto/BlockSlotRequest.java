package com.example.appointment.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/**
 * 师傅设置某天的不可约时段（整体覆盖该天）。
 */
public record BlockSlotRequest(
        @NotNull(message = "请选择日期") LocalDate date,
        List<String> slots
) {
}
