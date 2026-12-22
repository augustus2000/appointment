package com.example.appointment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * 师傅代客预约：service worker 固定为当前登录账号。
 * customerId 命中已有顾客时关联账号；为空表示新客，仅记录 contactName 作为名字。
 * <p>
 * 时段两种传法：appointTimes 传一串连续的半小时档（新页面走这个），
 * 或只传单个 appointTime（老调用 / 只选一档）。两者都没传则报错。
 */
public record ProxyAppointmentRequest(
        Long customerId,
        @NotNull(message = "请选择预约日期") LocalDate appointDate,
        String appointTime,
        List<String> appointTimes,
        Long itemId,
        @Size(max = 200, message = "项目备注最长 200 字") String itemRemark,
        @Size(max = 32, message = "联系人姓名过长") String contactName,
        @Size(max = 20, message = "联系电话格式不正确") String contactPhone,
        @Size(max = 200, message = "预约备注最长 200 字") String remark
) {

    /** 本次要占的半小时档：优先用数组，退回单个时段。 */
    public List<String> requestedSlots() {
        if (appointTimes != null && !appointTimes.isEmpty()) {
            return appointTimes;
        }
        return appointTime == null || appointTime.isBlank() ? List.of() : List.of(appointTime);
    }
}
