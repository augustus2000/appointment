package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 状态变更：预约用 pending / completed / cancelled。
 * 师傅驳回待审核预约时，rejectReason 必填。
 */
public record StatusUpdateRequest(
        @NotBlank(message = "状态不能为空") String status,
        @Size(max = 200, message = "驳回原因最长 200 字") String rejectReason
) {
}
