package com.example.appointment.dto;

import com.example.appointment.entity.QuotaLog;
import com.example.appointment.entity.QuotaLogItem;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 计次流水返回体：一条 = 一次操作（可能涉及多个项目）。
 * changeCount 是这次操作的总次数（充值为正、扣次为负）；具体项目与各自次数在 items 里。
 */
public record QuotaLogVO(
        Long id,
        Long itemId,
        String itemName,
        int changeCount,
        Integer remainingAfter,
        String type,
        String typeText,
        Long appointmentId,
        String remark,
        List<String> proofs,
        String createTime,
        List<Item> items
) {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 明细行：这个项目这次动了多少次、动完剩多少 */
    public record Item(Long itemId, String itemName, int count, int remainingAfter) {
    }

    public static QuotaLogVO from(QuotaLog log, List<QuotaLogItem> details, Map<Long, String> itemNames) {
        List<Item> items;
        if (details != null && !details.isEmpty()) {
            items = details.stream()
                    .map(detail -> new Item(detail.getItemId(), nameOf(detail.getItemId(), itemNames),
                            detail.getItemCount(), detail.getRemainingAfter()))
                    .toList();
        } else if (log.getItemId() != null) {
            // 老数据（明细表还没有记录的行）用主表字段兜一条明细
            items = List.of(new Item(log.getItemId(), nameOf(log.getItemId(), itemNames),
                    log.getChangeCount(), log.getRemainingAfter() == null ? 0 : log.getRemainingAfter()));
        } else {
            items = List.of();
        }
        String mainName = items.size() == 1
                ? items.get(0).itemName()
                : (items.isEmpty() ? "已删除项目" : items.size() + " 个项目");
        return new QuotaLogVO(
                log.getId(),
                log.getItemId(),
                mainName,
                log.getChangeCount(),
                log.getRemainingAfter(),
                log.getLogType() == null ? "" : log.getLogType().name().toLowerCase(),
                log.getLogType() == null ? "" : log.getLogType().text(),
                log.getAppointmentId(),
                log.getRemark(),
                log.proofList(),
                log.getCreateTime() == null ? "" : log.getCreateTime().format(FMT),
                items
        );
    }

    private static String nameOf(Long itemId, Map<Long, String> itemNames) {
        if (itemId == null) {
            return "已删除项目";
        }
        return itemNames.getOrDefault(itemId, "已删除项目");
    }
}
