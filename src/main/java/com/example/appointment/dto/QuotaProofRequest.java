package com.example.appointment.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 给某条充值流水补凭据图片（充值当时没拍 / 没传的情况）。
 */
public record QuotaProofRequest(
        @NotEmpty(message = "请先上传凭据图片")
        @Size(max = 9, message = "凭据最多 9 张") List<String> proofs
) {
}
