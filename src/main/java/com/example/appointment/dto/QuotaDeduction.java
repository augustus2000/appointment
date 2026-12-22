package com.example.appointment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 完成服务时，对某个项目扣几次。
 */
public record QuotaDeduction(
        @NotNull(message = "请选择扣次项目") Long itemId,
        @Min(value = 1, message = "每次至少扣 1 次")
        @Max(value = 99, message = "单次最多扣 99 次") int count
) {
}
