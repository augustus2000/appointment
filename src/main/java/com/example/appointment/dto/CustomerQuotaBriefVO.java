package com.example.appointment.dto;

import java.util.List;

/**
 * 顾客的计次余额摘要：选人页每条只显示「项目 + 剩余次数」，点进去才看明细。
 */
public record CustomerQuotaBriefVO(
        Long userId,
        List<QuotaVO> items
) {
}
