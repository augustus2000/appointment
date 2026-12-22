package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 普通用户提交预约。
 */
public record AppointmentCreateRequest(
        @NotNull(message = "请选择服务师傅") Long workerId,
        @NotNull(message = "请选择预约日期") LocalDate appointDate,
        @NotBlank(message = "请选择预约时段") String appointTime,
        Long itemId,
        @Size(max = 200, message = "项目备注最长 200 字") String itemRemark,
        @NotBlank(message = "请填写联系人姓名") @Size(max = 32, message = "联系人姓名过长") String contactName,
        @NotBlank(message = "请填写联系电话") @Size(max = 20, message = "联系电话格式不正确") String contactPhone,
        @Size(max = 200, message = "预约备注最长 200 字") String remark
) {
}