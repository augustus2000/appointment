package com.example.appointment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 结账请求：可以一次扣多个项目的次数，也可以不扣（空数组）；
 * 账单照片可以现在传，也可以事后再补（不传的话这单会挂「待上传账单」）。
 */
public record CompleteAppointmentRequest(
        @Valid List<QuotaDeduction> deductions,
        @Size(max = 200, message = "备注最长 200 字") String remark,
        @Size(max = 255, message = "账单照片地址过长") String billProof,
        @Size(max = 200, message = "账单说明最长 200 字") String billRemark,
        /** quota = 扣次（默认）；cash = 现金收费（按项目原价算钱，不扣次） */
        String mode
) {
}
