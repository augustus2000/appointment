package com.example.appointment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ItemRequest(
        @NotBlank(message = "请填写项目名称") @Size(max = 32, message = "项目名称最长 32 字") String itemName,
        @Size(max = 200, message = "项目描述最长 200 字") String itemDesc,
        @DecimalMin(value = "0", message = "原价不能为负数") BigDecimal price
) {
}