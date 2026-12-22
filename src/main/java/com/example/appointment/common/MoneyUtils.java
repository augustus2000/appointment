package com.example.appointment.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 金额工具：库里一律 DECIMAL(10,2)、Java 一律 BigDecimal，对外一律两位小数字符串。
 * <p>
 * 为什么不在接口里直接给 number：JSON 数字到了浏览器 / 小程序就是 IEEE double，
 * 168.1 这种值一加就出 168.09999999999998，末位小数会漂。字符串给出去，
 * 前端要算就用 {@link #fen(String)} 转成整数分再算，别再碰浮点。
 */
public final class MoneyUtils {

    private MoneyUtils() {
    }

    /** 统一两位小数；null 原样返回 null（「未定价」，不是 0 元） */
    public static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    /** 两位小数字符串：1 -> "1.00"、168.5 -> "168.50"、null -> null */
    public static String plain(BigDecimal value) {
        return value == null ? null : scale(value).toPlainString();
    }

    /** 转整数分，前端拿去做加减乘；null 当 0 */
    public static long fen(BigDecimal value) {
        return value == null ? 0L : scale(value).movePointRight(2).longValueExact();
    }

    /** 字符串（"168.00" / "168" / "" / null）-> BigDecimal，非法值抛 IllegalArgumentException */
    public static BigDecimal parse(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        return scale(new BigDecimal(text.trim()));
    }
}
