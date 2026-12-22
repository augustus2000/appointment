package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 事后补账单照片：{ proof: "/uploads/bill/xxx.jpg", remark: "顾客说下次补付 50" } */
public record BillProofRequest(
        @NotBlank(message = "账单照片不能为空")
        @Size(max = 255, message = "账单照片地址过长") String proof,
        @Size(max = 200, message = "账单说明最长 200 字") String remark
) {
}
