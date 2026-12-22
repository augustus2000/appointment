package com.example.appointment.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Code 39 条码 → 一串 HTML 色块，直接交给浏览器渲染进位图。
 *
 * 为什么不用打印机原生的 GS k / ESC *：小票是整张位图（HTML 渲染 → 二值化），
 * 中间插不进原生命令，只能在页面里画出来。Code 39 比 Code 128 好在不用算校验位、
 * 表也短，单号这种「字母数字 + 连字符」的串正好全覆盖，老扫枪都认。
 *
 * 每个字符 9 个元素（宽/窄交替，从色块开始），窄 = 1 单位、宽 = 2 单位，字符间空 1 单位。
 */
public final class BarcodeBars {

    /** 字符 → 9 个元素宽度（1 = 窄，2 = 宽） */
    private static final Map<Character, String> TABLE = new LinkedHashMap<>();

    static {
        String[] rows = {
                "0", "111221211", "1", "211211112", "2", "112211112", "3", "212211111",
                "4", "111221112", "5", "211221111", "6", "112221111", "7", "111211212",
                "8", "211211211", "9", "112211211",
                "A", "211112112", "B", "112112112", "C", "212112111", "D", "111122112",
                "E", "211122111", "F", "112122111", "G", "111112212", "H", "211112211",
                "I", "112112211", "J", "111122211", "K", "211111122", "L", "112111122",
                "M", "212111121", "N", "111121122", "O", "211121121", "P", "112121121",
                "Q", "111111222", "R", "211111221", "S", "112111221", "T", "111121221",
                "U", "221111112", "V", "122111112", "W", "222111111", "X", "121121112",
                "Y", "221121111", "Z", "122121111",
                "-", "121111212", ".", "221111211", " ", "122111211",
                "$", "121212111", "/", "121211121", "+", "121112121", "%", "111212121",
                "*", "121121211"
        };
        for (int i = 0; i < rows.length; i += 2) {
            TABLE.put(rows[i].charAt(0), rows[i + 1]);
        }
    }

    private BarcodeBars() {
    }

    /**
     * @param text 单号；小写会被转大写，表里没有的字符直接丢掉（宁可条码短，也别打一串乱码）
     * @param boxWidth 条码整体可用宽度（点）
     * @param barHeight 条高（点）
     */
    public static String html(String text, int boxWidth, int barHeight) {
        String body = clean(text);
        if (body.isEmpty()) {
            return "";
        }
        String full = "*" + body + "*";
        int modules = 0;
        for (int i = 0; i < full.length(); i += 1) {
            modules += 12;   // 6 窄 + 3 宽
            if (i < full.length() - 1) {
                modules += 1;   // 字符间隔
            }
        }
        // 每个单位取整数点，宁窄一点也别超出纸宽
        int unit = Math.max(1, boxWidth / modules);
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<div class=\"bc\" style=\"height:").append(barHeight).append("px;\">");
        for (int i = 0; i < full.length(); i += 1) {
            String pattern = TABLE.get(full.charAt(i));
            if (pattern == null) {
                continue;
            }
            for (int k = 0; k < pattern.length(); k += 1) {
                int w = (pattern.charAt(k) - '0') * unit;
                boolean bar = k % 2 == 0;
                sb.append("<span style=\"width:").append(w).append("px;background:")
                        .append(bar ? "#000" : "#fff").append(";\"></span>");
            }
            if (i < full.length() - 1) {
                sb.append("<span style=\"width:").append(unit).append("px;background:#fff;\"></span>");
            }
        }
        sb.append("</div>");
        return sb.toString();
    }

    private static String clean(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (char c : text.toUpperCase().toCharArray()) {
            if (TABLE.containsKey(c) && c != '*') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
