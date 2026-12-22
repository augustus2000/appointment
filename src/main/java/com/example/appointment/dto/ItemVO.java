package com.example.appointment.dto;

import com.example.appointment.common.MoneyUtils;
import com.example.appointment.entity.ServiceItem;

import java.time.LocalDateTime;

/**
 * 对外项目信息。
 * <p>
 * {@code price} 用两位小数字符串（"168.00"），{@code priceFen} 给前端做整数运算；
 * 不再直接吐 BigDecimal，避免 JSON 数字落进 JS 的 double 里把末位小数搞坏。
 */
public record ItemVO(
        Long id,
        String itemName,
        String itemDesc,
        /** 原价（元），两位小数字符串；未定价为 null */
        String price,
        /** 原价（分），未定价为 0 */
        long priceFen,
        String status,
        boolean builtin,
        LocalDateTime createTime,
        LocalDateTime updateTime
) {

    public static ItemVO from(ServiceItem item) {
        return new ItemVO(
                item.getId(),
                item.getItemName(),
                item.getItemDesc(),
                MoneyUtils.plain(item.getPrice()),
                MoneyUtils.fen(item.getPrice()),
                item.getStatus() == null ? null : item.getStatus().code(),
                item.isBuiltin(),
                item.getCreateTime(),
                item.getUpdateTime());
    }

    public static java.util.List<ItemVO> from(java.util.List<ServiceItem> items) {
        return items == null ? java.util.List.of() : items.stream().map(ItemVO::from).toList();
    }
}
