package com.example.appointment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 师傅给顾客某个项目充次数。
 */
public record QuotaGrantRequest(
        @NotNull(message = "请选择顾客") Long userId,
        @NotNull(message = "请选择项目") Long itemId,
        @Min(value = 1, message = "充值次数至少 1 次")
        @Max(value = 999, message = "单次最多充值 999 次") int count,
        @Size(max = 200, message = "备注最长 200 字") String remark,
        /** 收款凭据图片地址（/uploads/xxx），可以传多张、也可以不传，之后在流水里补 */
        @Size(max = 9, message = "凭据最多 9 张") List<String> proofs
) {
}
