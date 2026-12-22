package com.example.appointment.dto;

/**
 * 顾客在某个项目上的剩余次数。
 */
public record QuotaVO(
        Long itemId,
        String itemName,
        int remaining
) {
}
