package com.example.appointment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 一次给顾客充多个项目的次数：备注、凭据是整单共用的，项目 + 次数是明细。
 * 每个明细落一条独立的「充值」流水（流水本来就按项目记），备注与凭据挂在每条上。
 */
public record QuotaGrantBatchRequest(
        @NotNull(message = "请选择顾客") Long userId,
        @Size(max = 200, message = "备注最长 200 字") String remark,
        /** 收款凭据，整单共用，最多 9 张，可以先不传 */
        @Size(max = 9, message = "凭据最多 9 张") List<String> proofs,
        @NotEmpty(message = "请至少充一个项目")
        @Size(max = 20, message = "一次最多充 20 个项目")
        @Valid List<Item> items
) {

    public record Item(
            @NotNull(message = "请选择项目") Long itemId,
            @Min(value = 1, message = "充值次数至少 1 次")
            @Max(value = 999, message = "单个项目最多充值 999 次") int count
    ) {
    }
}
