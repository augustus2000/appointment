package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.entity.BillTemplate;
import com.example.appointment.repository.BillTemplateRepository;
import com.example.appointment.util.BarcodeBars;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 账单模板：存在库里，渲染在服务端，客户端只拿成品 HTML 去出纸。
 *
 * 这样改版式（店名、文案、加一行、挪签字框、换字重）只改库里的模板，不用重新打包发客户端；
 * 客户端只在「排版能力」变化时才需要升级（换纸宽、换渲染引擎、打印机不吃这套点阵）。
 *
 * 渲染时机是「生成打印任务时」，不是「打印时」：同一张单补打十次，打出来的永远是同一版，
 * 不会因为中途改了模板而前后不一致。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BillTemplateService {

    /** 58mm 小票固定用这个 code */
    public static final String CODE = "bill-58";

    private static final String DEFAULT_RESOURCE = "print/bill-58.html";
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*}}");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 模板里允许出现的占位符白名单。
     * 白名单是为了「提前报错」：写错一个字母，保存时就被拒，而不是等打出一张空白单才发现。
     */
    public static final Set<String> FIELDS = Set.of(
            "shopName", "billNo", "appointDate", "appointTime",
            "customerName", "customerPhone", "workerName", "bookItem",
            "totalCount", "serviceCount", "remark", "endTime", "printedAt",
            "totalText", "totalNote", "guest", "cash", "detailTitle", "barcode",
            "serviceRows",
            "rowBillNo", "rowAppointTime", "rowCustomer", "rowPhone",
            "rowWorker", "rowBookItem", "rowRemark", "rowEndTime", "rowPrintTime");

    private final BillTemplateRepository repository;

    /** 生效模板的内存快照，改一次换一次，打印时不再查库 */
    private volatile Snapshot active;

    public record Snapshot(int version, String name, String minClientVersion, String html, LocalDateTime updatedAt) {
    }

    /* ==================== 启动与读取 ==================== */

    @PostConstruct
    public void seed() {
        BillTemplate current = repository.findFirstByCodeOrderByVersionDesc(CODE).orElse(null);
        if (current == null) {
            String html = readDefault();
            try {
                validate(html);
            } catch (RuntimeException e) {
                // 内置模板自己都不合法，说明打包带错了文件，启动就该炸出来
                throw new IllegalStateException("内置账单模板不合法：" + e.getMessage(), e);
            }
            BillTemplate builtin = new BillTemplate();
            builtin.setCode(CODE);
            builtin.setName("内置模板");
            builtin.setVersion(1);
            builtin.setMinClientVersion("0.3.0");
            builtin.setHtml(html);
            current = repository.save(builtin);
            log.info("账单模板表为空，已写入内置模板 v{}", current.getVersion());
        }
        active = snapshot(current);
    }

    public Snapshot active() {
        Snapshot snapshot = active;
        if (snapshot == null) {
            BillTemplate latest = repository.findFirstByCodeAndEnabledTrueOrderByVersionDesc(CODE)
                    .orElseThrow(() -> new IllegalStateException("没有可用的账单模板"));
            snapshot = snapshot(latest);
            active = snapshot;
        }
        return snapshot;
    }

    public List<Snapshot> history() {
        List<Snapshot> list = new ArrayList<>();
        for (BillTemplate t : repository.findAll()) {
            if (CODE.equals(t.getCode())) {
                list.add(snapshot(t));
            }
        }
        list.sort((a, b) -> Integer.compare(b.version(), a.version()));
        return list;
    }

    /* ==================== 保存 ==================== */

    /** 保存为新版本。返回新版本号，方便前端显示「已生效 v7」。 */
    public Snapshot save(String name, String html, String minClientVersion) {
        validate(html);
        int next = repository.findFirstByCodeOrderByVersionDesc(CODE)
                .map(t -> t.getVersion() + 1)
                .orElse(1);
        BillTemplate t = new BillTemplate();
        t.setCode(CODE);
        t.setName(StringUtils.hasText(name) ? name.trim() : "模板 v" + next);
        t.setVersion(next);
        t.setMinClientVersion(StringUtils.hasText(minClientVersion) ? minClientVersion.trim() : "0.3.0");
        t.setHtml(html);
        BillTemplate saved = repository.save(t);
        active = snapshot(saved);
        log.info("账单模板已更新到 v{}（{}）", saved.getVersion(), saved.getName());
        return active;
    }

    /** 恢复内置模板：也是新增一个版本，历史仍保留 */
    public Snapshot reset() {
        return save("内置模板", readDefault(), "0.3.0");
    }

    /** 校验：占位符必须都在白名单里，且必须是能塞进打印机的静态 HTML */
    public void validate(String html) {
        if (!StringUtils.hasText(html)) {
            throw BizException.of("模板内容不能为空");
        }
        String lower = html.toLowerCase();
        if (lower.contains("<script") || lower.contains("javascript:") || lower.contains("<iframe")) {
            throw BizException.of("模板只能是静态 HTML，不能带 script/iframe/javascript:");
        }
        Matcher matcher = TOKEN.matcher(html);
        Set<String> unknown = new LinkedHashSet<>();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!FIELDS.contains(key)) {
                unknown.add(key);
            }
        }
        if (!unknown.isEmpty()) {
            throw BizException.of("模板里有不认识的占位符：" + String.join("、", unknown)
                    + "；可用的是：" + String.join("、", new java.util.TreeSet<>(FIELDS)));
        }
        if (!html.contains("{{serviceRows}}")) {
            throw BizException.of("模板缺少 {{serviceRows}}，扣费明细会没有地方显示");
        }
    }

    /* ==================== 渲染 ==================== */

    /** 用生效模板渲染一张账单 */
    public String render(Map<String, Object> bill) {
        return renderWith(active().html(), bill);
    }

    public String renderWith(String html, Map<String, Object> bill) {
        Map<String, String> values = values(bill);
        Matcher matcher = TOKEN.matcher(html);
        StringBuilder out = new StringBuilder(html.length() + 2048);
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = values.getOrDefault(key, "");
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** 预览用的样例账单（不落库、不推送，只是让模板能在浏览器里看一眼） */
    public Map<String, Object> sampleBill() {
        Map<String, Object> bill = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();
        bill.put("billNo", "P" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")) + "-00025");
        bill.put("shopName", "奥古斯都推拿");
        bill.put("customerName", "奥古斯都");
        bill.put("customerPhone", "18069775396");
        bill.put("workerName", "老 A");
        bill.put("appointDate", "2026-12-21");
        bill.put("appointTime", "13:00-14:00");
        bill.put("bookItem", "天崩地裂");
        bill.put("endTime", now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        bill.put("remark", "这是一张预览单，改完模板先在这里看，别直接打到纸上");
        bill.put("printedAt", now.format(TS));
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(item("天崩地裂", 1, 159, "128.00"));
        items.add(item("经络疏通", 2, 37, "98.00"));
        bill.put("serviceItems", items);
        bill.put("totalCount", 3);
        bill.put("guest", false);
        bill.put("totalPrice", "324.00");
        return bill;
    }

    public String preview() {
        return renderWith(active().html(), sampleBill());
    }

    /* ==================== 内部 ==================== */

    private Map<String, String> values(Map<String, Object> bill) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("shopName", text(bill.get("shopName")));
        v.put("billNo", text(bill.get("billNo")));
        v.put("appointDate", text(bill.get("appointDate")));
        v.put("appointTime", text(bill.get("appointTime")));
        v.put("customerName", text(bill.get("customerName")));
        v.put("customerPhone", text(bill.get("customerPhone")));
        v.put("workerName", text(bill.get("workerName")));
        v.put("bookItem", text(bill.get("bookItem")));
        v.put("totalCount", text(bill.get("totalCount")));
        v.put("remark", text(bill.get("remark")));
        v.put("endTime", text(bill.get("endTime")));
        v.put("printedAt", text(bill.get("printedAt")));
        boolean guest = Boolean.TRUE.equals(bill.get("guest"));
        // cash 比 guest 宽：没有账号的单肯定收现金，有账号的单师傅也能主动选现金
        boolean cash = Boolean.TRUE.equals(bill.get("cash")) || guest;
        v.put("guest", guest ? "1" : "");
        v.put("cash", cash ? "1" : "");
        String priceText = text(bill.get("totalPrice"));
        boolean noPrice = !StringUtils.hasText(priceText) || "0.00".equals(priceText) || "0".equals(priceText);
        v.put("totalText", cash
                ? (noPrice ? "待定价" : "¥" + priceText)
                : "扣 " + text(bill.get("totalCount")) + " 次");
        v.put("totalNote", cash ? "（现金收款，请核对金额）" : "（按计次卡结算，不再收取现金）");
        v.put("detailTitle", cash ? "收费项目" : "扣费明细");
        v.put("barcode", BarcodeBars.html(text(bill.get("billNo")), 336, 52));
        v.put("serviceRows", serviceRows(bill));
        v.put("serviceCount", String.valueOf(items(bill).size()));

        // 整行块：有值才出这一行，空值整行消失，模板里不用写判断
        v.put("rowBillNo", rowNum("单号", text(bill.get("billNo"))));
        v.put("rowAppointTime", rowNum("预约时间",
                (text(bill.get("appointDate")) + " " + text(bill.get("appointTime"))).trim()));
        v.put("rowCustomer", row("顾客", text(bill.get("customerName"))));
        v.put("rowPhone", rowNum("电话", text(bill.get("customerPhone"))));
        v.put("rowWorker", row("服务师傅", text(bill.get("workerName"))));
        v.put("rowBookItem", row("预约项目",
                StringUtils.hasText(text(bill.get("bookItem"))) ? text(bill.get("bookItem")) : "未选择项目"));
        v.put("rowRemark", StringUtils.hasText(text(bill.get("remark")))
                ? "<div class=\"note\">备注：" + esc(text(bill.get("remark"))) + "</div>" : "");
        v.put("rowEndTime", rowNum("结账时间", text(bill.get("endTime"))));
        v.put("rowPrintTime", rowNum("打印时间", text(bill.get("printedAt"))));
        return v;
    }

    private String serviceRows(Map<String, Object> bill) {
        boolean cash = Boolean.TRUE.equals(bill.get("cash")) || Boolean.TRUE.equals(bill.get("guest"));
        List<Map<String, Object>> items = items(bill);
        if (cash) {
            if (items.isEmpty()) {
                return "<div class=\"item-line\"><span>未选择项目</span><span>待定价</span></div>";
            }
            StringBuilder rows = new StringBuilder();
            for (Map<String, Object> item : items) {
                Object amount = item.get("amount");
                rows.append("<div class=\"item\"><div class=\"item-line\"><span>")
                        .append(esc(text(item.get("name")))).append(" ×")
                        .append(esc(text(item.get("count")))).append("</span><span>")
                        .append(amount == null || !StringUtils.hasText(String.valueOf(amount))
                                ? "待定价" : "¥" + esc(String.valueOf(amount)))
                        .append("</span></div></div>");
            }
            return rows.toString();
        }
        if (items.isEmpty()) {
            return "<div class=\"item-line\"><span>无扣次项目</span><span>—</span></div>";
        }
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> item : items) {
            sb.append("<div class=\"item\"><div class=\"item-line\"><span>")
                    .append(esc(text(item.get("name"))))
                    .append("</span><span>扣 ")
                    .append(esc(text(item.get("count"))))
                    .append(" 次</span></div>");
            Object price = item.get("price");
            if (price != null && StringUtils.hasText(String.valueOf(price))) {
                sb.append("<div class=\"item-sub\">原价 ¥")
                        .append(esc(String.valueOf(price)))
                        .append("</div>");
            }
            Object remain = item.get("remain");
            if (remain != null && StringUtils.hasText(String.valueOf(remain))) {
                sb.append("<div class=\"item-sub\">扣完剩 ")
                        .append(esc(String.valueOf(remain)))
                        .append(" 次</div>");
            }
            sb.append("</div>");
        }
        return sb.toString();
    }

    private String row(String label, String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return "<div class=\"row\"><span class=\"k\">" + esc(label)
                + "</span><span class=\"v\">" + esc(value) + "</span></div>";
    }

    /**
     * 数字类行（单号 / 日期时间 / 电话）：值加 num 类，模板里强制不折行 + 字号小 3px。
     * 58mm 只有 384 点，字号放大后 "2026-12-21 13:00-14:00" 这类值会断行，看着像 bug。
     */
    private String rowNum(String label, String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return "<div class=\"row\"><span class=\"k\">" + esc(label)
                + "</span><span class=\"v num\">" + esc(value) + "</span></div>";
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Map<String, Object> bill) {
        Object raw = bill.get("serviceItems");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof Map<?, ?> map) {
                Map<String, Object> item = (Map<String, Object>) map;
                // 扣 0 次的项目不上纸：纸面写「扣 0 次」没有意义
                if (countOf(item.get("count")) > 0) {
                    items.add(item);
                }
            }
        }
        return items;
    }

    private static int countOf(Object raw) {
        if (raw == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private Map<String, Object> item(String name, int count, int remain, String price) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("count", count);
        item.put("remain", remain);
        item.put("price", price);
        return item;
    }

    private String snapshotText(BillTemplate t) {
        return t == null ? "" : t.getHtml();
    }

    private Snapshot snapshot(BillTemplate t) {
        return new Snapshot(t.getVersion(), t.getName(), t.getMinClientVersion(),
                snapshotText(t), t.getUpdatedAt());
    }

    private String readDefault() {
        try (InputStream in = new ClassPathResource(DEFAULT_RESOURCE).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读不到内置模板 " + DEFAULT_RESOURCE, e);
        }
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String esc(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
