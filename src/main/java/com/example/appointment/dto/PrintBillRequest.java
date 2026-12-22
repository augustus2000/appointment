package com.example.appointment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 手动打印账单请求：带上页面当前的扣次明细，打印内容和屏幕上一致。
 * 不传 deductions 就打「纯结账」的小票；已结账的单再点打印就是补打。
 */
public record PrintBillRequest(
        @Valid List<QuotaDeduction> deductions,
        @Size(max = 200, message = "备注最长 200 字") String remark,
        /**
         * 结算方式：quota = 扣次（默认）；cash = 现金收费（按项目原价算钱，不扣次）。
         * 不传时按「有没有绑定账号」自动判断，兼容老版本小程序。
         */
        String mode
) {
}
