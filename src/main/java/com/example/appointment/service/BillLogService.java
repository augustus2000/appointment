package com.example.appointment.service;

import com.example.appointment.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对账：充值/消费流水 + 区间汇总。
 *
 * 直接走 JDBC 拼查询，图的是「一次结果就把人名、项目名、操作人都带上」，
 * 免得前端为了显示一个名字再打好几个接口。所有参数都是绑定变量，没有字符串拼接。
 */
@Service
@RequiredArgsConstructor
public class BillLogService {

    private static final String BASE_FROM = """
            from quota_logs l
            join users u on u.user_id = l.user_id
            left join service_items i on i.item_id = l.item_id
            left join users op on op.user_id = l.operator_id
            """;

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> logs(String type, String from, String to, String keyword, int page, int size) {
        List<Object> args = new ArrayList<>();
        String where = where(type, from, to, keyword, args);

        Long total = jdbcTemplate.queryForObject("select count(*) " + BASE_FROM + where, Long.class, args.toArray());
        Long sum = jdbcTemplate.queryForObject(
                "select coalesce(sum(l.change_count), 0) " + BASE_FROM + where, Long.class, args.toArray());

        int safeSize = Math.min(Math.max(size, 1), 200);
        int safePage = Math.max(page, 1);
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((safePage - 1) * safeSize);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                select l.log_id, l.create_time, l.log_type, l.change_count, l.remaining_after,
                       l.remark, l.proof, l.appointment_id,
                       u.user_id, u.call_name, u.nickname, u.phone,
                       i.item_name,
                       op.call_name as op_call_name, op.real_name as op_real_name
                """ + BASE_FROM + where + " order by l.log_id desc limit ? offset ?", pageArgs.toArray());

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("logId", row.get("log_id"));
            item.put("createTime", time(row.get("create_time")));
            item.put("type", row.get("log_type"));
            item.put("changeCount", row.get("change_count"));
            item.put("remainingAfter", row.get("remaining_after"));
            item.put("remark", row.get("remark"));
            item.put("proof", row.get("proof"));
            item.put("appointmentId", row.get("appointment_id"));
            item.put("userId", row.get("user_id"));
            item.put("userName", first(row.get("call_name"), row.get("nickname")));
            item.put("phone", row.get("phone"));
            item.put("itemName", row.get("item_name"));
            item.put("operatorName", first(row.get("op_call_name"), row.get("op_real_name")));
            list.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total == null ? 0 : total);
        result.put("sumCount", sum == null ? 0 : sum);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /** 区间汇总：充值多少、消费多少、现金收了多少 */
    public Map<String, Object> summary(String from, String to) {
        List<Object> args = new ArrayList<>();
        String where = where(null, from, to, null, args);
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                select coalesce(sum(case when l.log_type = 'GRANT' then l.change_count else 0 end), 0) as grant_times,
                       coalesce(sum(case when l.log_type = 'DEDUCT' then -l.change_count else 0 end), 0) as deduct_times,
                       coalesce(count(case when l.log_type = 'GRANT' then 1 end), 0) as grant_rows,
                       coalesce(count(case when l.log_type = 'DEDUCT' then 1 end), 0) as deduct_rows
                """ + BASE_FROM + where, args.toArray());

        List<Object> cashArgs = new ArrayList<>();
        String cashWhere = cashWhere(from, to, cashArgs);
        Map<String, Object> cash = jdbcTemplate.queryForMap("""
                select coalesce(sum(a.bill_amount), 0) as cash_amount,
                       coalesce(count(*), 0) as cash_rows
                from appointments a
                """ + cashWhere, cashArgs.toArray());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("grantTimes", row.get("grant_times"));
        result.put("deductTimes", row.get("deduct_times"));
        result.put("grantRows", row.get("grant_rows"));
        result.put("deductRows", row.get("deduct_rows"));
        // 金额一律给两位小数字符串 + 整数分，别让前端接 double
        java.math.BigDecimal cashAmount = cash.get("cash_amount") instanceof java.math.BigDecimal v
                ? v : new java.math.BigDecimal(String.valueOf(cash.get("cash_amount")));
        result.put("cashAmount", com.example.appointment.common.MoneyUtils.plain(cashAmount));
        result.put("cashAmountFen", com.example.appointment.common.MoneyUtils.fen(cashAmount));
        result.put("cashRows", cash.get("cash_rows"));
        return result;
    }

    private String where(String type, String from, String to, String keyword, List<Object> args) {
        StringBuilder sb = new StringBuilder(" where 1 = 1 ");
        if (StringUtils.hasText(type)) {
            sb.append(" and l.log_type = ? ");
            args.add(type.trim().toUpperCase());
        }
        LocalDateTime start = parse(from, false);
        LocalDateTime end = parse(to, true);
        if (start != null) {
            sb.append(" and l.create_time >= ? ");
            args.add(start);
        }
        if (end != null) {
            sb.append(" and l.create_time < ? ");
            args.add(end);
        }
        if (StringUtils.hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            sb.append(" and (u.call_name like ? or u.nickname like ? or u.phone like ? ")
                    .append("or i.item_name like ? or l.remark like ?) ");
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return sb.toString();
    }

    private String cashWhere(String from, String to, List<Object> args) {
        StringBuilder sb = new StringBuilder(" where a.bill_amount is not null and a.status = 'COMPLETED' ");
        LocalDateTime start = parse(from, false);
        LocalDateTime end = parse(to, true);
        if (start != null) {
            sb.append(" and coalesce(a.complete_time, a.update_time) >= ? ");
            args.add(start);
        }
        if (end != null) {
            sb.append(" and coalesce(a.complete_time, a.update_time) < ? ");
            args.add(end);
        }
        return sb.toString();
    }

    private LocalDateTime parse(String text, boolean endOfDay) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(text.trim().substring(0, 10));
            return endOfDay ? date.plusDays(1).atStartOfDay() : date.atStartOfDay();
        } catch (Exception e) {
            throw BizException.of("日期格式应为 yyyy-MM-dd：" + text);
        }
    }

    /** DB 里带微秒，前端表格不需要，截到秒 */
    private static String time(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).replace('T', ' ');
        return text.length() > 19 ? text.substring(0, 19) : text;
    }

    private static String first(Object a, Object b) {
        if (a != null && StringUtils.hasText(String.valueOf(a))) {
            return String.valueOf(a);
        }
        return b == null ? null : String.valueOf(b);
    }
}
