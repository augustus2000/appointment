package com.example.appointment.service;

import com.example.appointment.config.AppProperties;
import com.example.appointment.domain.PrintJobStatus;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.QuotaDeduction;
import com.example.appointment.dto.QuotaVO;
import com.example.appointment.entity.PrintJob;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.repository.PrintJobRepository;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.ws.PrintSessionRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 打印任务：结账时生成账单 JSON 入库，事务提交后通过 WebSocket 推给在线客户端；
 * 没有客户端在线就先挂着，客户端连上时补发。客户端打完回执改状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrintJobService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final List<PrintJobStatus> TODO = List.of(PrintJobStatus.PENDING, PrintJobStatus.SENT);

    private final PrintJobRepository repository;
    private final PrintSessionRegistry registry;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final BillTemplateService templateService;
    private final ServiceItemRepository itemRepository;

    /* ==================== 鉴权 ==================== */

    public boolean keyMatches(String key) {
        String expect = properties.getPrint().getKey();
        if (!StringUtils.hasText(expect)) {
            return false;
        }
        return expect.equals(key == null ? null : key.trim());
    }

    /* ==================== 生成任务 ==================== */

    /**
     * 结账成功后生成打印任务。推送放在事务提交之后：
     * 万一扣次失败导致事务回滚，小票不能已经打出去了。
     */
    public void enqueueBill(AppointmentVO vo, List<QuotaDeduction> deductions, List<QuotaVO> quotas,
                            String remark, boolean cash) {
        if (vo == null) {
            return;
        }
        Map<String, Object> bill = buildBill(vo, deductions, quotas, remark, cash);
        Runnable task = () -> {
            try {
                PrintJob job = new PrintJob();
                job.setAppointmentId(vo.getId());
                job.setBillNo(String.valueOf(bill.get("billNo")));
                job.setPayload(objectMapper.writeValueAsString(payload(bill)));
                repository.save(job);
                log.info("生成打印任务 {}（账单 {}）", job.getId(), job.getBillNo());
                deliver(job);
            } catch (Exception e) {
                log.error("生成打印任务失败：{}", e.getMessage(), e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    /**
     * 手动打印（师傅点「打印账单」）：不结账、不扣次，按页面当前明细生成一张小票推下去。
     * 已结账的单再调用就是补打，内容取库里最后一次结账后的状态。
     */
    public Map<String, Object> enqueueNow(AppointmentVO vo, List<QuotaDeduction> deductions,
                                          List<QuotaVO> quotas, String remark, boolean cash) {
        Map<String, Object> bill = buildBill(vo, deductions, quotas, remark, cash);
        if (vo != null && vo.getCompleteTime() == null) {
            // 还没结账就打：小票上别出现一个假的结账时间
            bill.put("endTime", "未结账");
        }
        PrintJob job = new PrintJob();
        job.setAppointmentId(vo == null ? null : vo.getId());
        job.setBillNo(String.valueOf(bill.get("billNo")));
        try {
            job.setPayload(objectMapper.writeValueAsString(payload(bill)));
        } catch (Exception e) {
            throw new IllegalStateException("账单序列化失败", e);
        }
        repository.save(job);
        deliver(job);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", job.getId());
        result.put("billNo", job.getBillNo());
        result.put("status", job.getStatus().name());
        result.put("online", registry.onlineCount());
        result.put("bill", bill);
        return result;
    }

    /** 测试单：不需要真的结账，直接造一条示例账单推给在线客户端 */
    public Map<String, Object> pushTestJob() {
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> bill = new LinkedHashMap<>();
        bill.put("billNo", "TEST-" + now.format(DateTimeFormatter.ofPattern("MMddHHmmss")));
        bill.put("shopName", properties.getPrint().getShopName());
        bill.put("customerName", "测试顾客");
        bill.put("customerPhone", "13800000000");
        bill.put("workerName", "测试师傅");
        bill.put("appointDate", now.toLocalDate().toString());
        bill.put("appointTime", "13:00-14:00");
        bill.put("bookItem", "天崩地裂");
        List<Map<String, Object>> services = new ArrayList<>();
        services.add(serviceItem("天崩地裂", 1, 159, new BigDecimal("128.00"), null));
        bill.put("serviceItems", services);
        bill.put("totalCount", 1);
        bill.put("cash", false);
        bill.put("totalPrice", "128.00");
        bill.put("endTime", now.format(MINUTE));
        bill.put("remark", "这是一张服务端下发的测试单，收到即说明长连接通了");
        bill.put("printedAt", now.format(TS));

        PrintJob job = new PrintJob();
        job.setBillNo(String.valueOf(bill.get("billNo")));
        try {
            job.setPayload(objectMapper.writeValueAsString(payload(bill)));
        } catch (Exception e) {
            throw new IllegalStateException("测试单序列化失败", e);
        }
        repository.save(job);
        deliver(job);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", job.getId());
        result.put("billNo", job.getBillNo());
        result.put("status", job.getStatus().name());
        result.put("online", registry.onlineCount());
        return result;
    }

    private Map<String, Object> buildBill(AppointmentVO vo, List<QuotaDeduction> deductions,
                                          List<QuotaVO> quotas, String remark, boolean cash) {
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> bill = new LinkedHashMap<>();
        bill.put("billNo", "P" + (vo.getCompleteTime() == null ? now : vo.getCompleteTime())
                .format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-" + String.format("%05d", vo.getId()));
        bill.put("shopName", properties.getPrint().getShopName());
        bill.put("customerName", text(vo.getUserName()));
        bill.put("customerPhone", text(vo.getUserPhone()));
        bill.put("workerName", text(vo.getWorkerName()));
        bill.put("appointDate", vo.getAppointDate() == null ? "" : vo.getAppointDate().toString());
        bill.put("appointTime", text(vo.getAppointTime()));
        bill.put("bookItem", text(vo.getItemName()));
        bill.put("endTime", (vo.getCompleteTime() == null ? now : vo.getCompleteTime()).format(MINUTE));
        bill.put("remark", text(remark));
        bill.put("printedAt", now.format(TS));

        Map<Long, Integer> counts = deductions == null ? Map.of()
                : deductions.stream()
                .filter(d -> d != null && d.itemId() != null && d.count() > 0)
                .collect(Collectors.groupingBy(QuotaDeduction::itemId, Collectors.summingInt(QuotaDeduction::count)));

        // cash = 现金收费单（代客的新客，或师傅主动选现金）：不扣次，按项目原价算钱
        List<Map<String, Object>> services = new ArrayList<>();
        int total = 0;
        BigDecimal totalPrice = BigDecimal.ZERO;
        if (cash) {
            for (Map.Entry<Long, Integer> entry : counts.entrySet()) {
                ServiceItem item = itemRepository.findById(entry.getKey()).orElse(null);
                int count = entry.getValue();
                BigDecimal price = item == null ? null : item.getPrice();
                BigDecimal amount = price == null ? null : price.multiply(BigDecimal.valueOf(count));
                if (amount != null) {
                    totalPrice = totalPrice.add(amount);
                }
                services.add(serviceItem(item == null ? "已删除项目" : item.getItemName(),
                        count, 0, price, amount));
            }
            if (services.isEmpty() && vo.getItemId() != null) {
                // 师傅一个项目都没选：按预约项目的原价兜一张，金额算不出来就留给模板写「待定价」
                ServiceItem booked = itemRepository.findById(vo.getItemId()).orElse(null);
                if (booked != null && booked.getPrice() != null) {
                    totalPrice = booked.getPrice();
                    services.add(serviceItem(booked.getItemName(), 1, 0, booked.getPrice(), booked.getPrice()));
                }
            }
        } else if (quotas != null) {
            for (QuotaVO quota : quotas) {
                int count = counts.getOrDefault(quota.itemId(), 0);
                if (count <= 0) {
                    // 没扣次的项目不上纸，也不参与合计
                    continue;
                }
                BigDecimal price = itemRepository.findById(quota.itemId())
                        .map(ServiceItem::getPrice).orElse(null);
                total += count;
                services.add(serviceItem(quota.itemName(), count, quota.remaining(), price, null));
                if (price != null) {
                    totalPrice = totalPrice.add(price.multiply(BigDecimal.valueOf(count)));
                }
            }
        }
        bill.put("cash", cash);
        bill.put("serviceItems", services);
        bill.put("totalCount", total);
        bill.put("totalPrice", totalPrice.setScale(2, RoundingMode.HALF_UP).toPlainString());
        return bill;
    }

    /**
     * 入库的 payload = 账单字段 + 服务端渲染好的整页 HTML。
     * 模板在「生成任务」时就渲染定版，补打十次也是同一版，不会中途换版式对不上账。
     * 渲染失败不影响出单：客户端发现没有 html 会用自己的内置模板，宁可版式旧一点也不能不出纸。
     */
    private Map<String, Object> payload(Map<String, Object> bill) {
        Map<String, Object> payload = new LinkedHashMap<>(bill);
        try {
            String html = templateService.render(bill);
            payload.put("templateVersion", templateService.active().version());
            payload.put("html", html);
        } catch (Exception e) {
            log.warn("账单模板渲染失败，客户端将退回内置模板：{}", e.getMessage());
        }
        return payload;
    }

    private Map<String, Object> serviceItem(String name, int count, int remain, BigDecimal price, BigDecimal amount) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", text(name));
        item.put("count", count);
        item.put("remain", remain);
        // 原价没维护就当没有这一行，模板里按「有值才出」处理
        if (price != null) {
            item.put("price", price.setScale(2, RoundingMode.HALF_UP).toPlainString());
        }
        if (amount != null) {
            item.put("amount", amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        }
        return item;
    }

    /* ==================== 推送与回执 ==================== */

    /** 发给所有在线客户端；没有在线设备就保持 PENDING，等下次连接补发 */
    public void deliver(PrintJob job) {
        try {
            String json = objectMapper.writeValueAsString(jobMessage(job));
            int sent = registry.broadcast(json);
            job.setAttempts(job.getAttempts() + 1);
            if (sent > 0) {
                job.setStatus(PrintJobStatus.SENT);
                job.setSentAt(LocalDateTime.now());
                repository.save(job);
                log.info("打印任务 {} 已下发到 {} 台客户端", job.getBillNo(), sent);
            } else {
                repository.save(job);
                log.info("当前没有在线打印客户端，任务 {} 留待补发", job.getBillNo());
            }
        } catch (Exception e) {
            log.error("下发打印任务失败：{}", e.getMessage(), e);
        }
    }

    /** 客户端连上或主动 sync 时补发未打完的任务 */
    public List<Map<String, Object>> pendingMessages() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (PrintJob job : repository.findTop20ByStatusInOrderByIdAsc(TODO)) {
            list.add(jobMessage(job));
        }
        return list;
    }

    public List<Map<String, Object>> jobsAfter(long sinceId) {
        List<PrintJob> jobs = sinceId <= 0
                ? repository.findTop20ByStatusInOrderByIdAsc(TODO)
                : repository.findTop20ByIdGreaterThanAndStatusInOrderByIdAsc(sinceId, TODO);
        List<Map<String, Object>> list = new ArrayList<>();
        for (PrintJob job : jobs) {
            list.add(jobMessage(job));
        }
        return list;
    }

    /** 客户端回执：成功 → PRINTED，失败 → FAILED 并记原因 */
    public boolean ack(Long jobId, boolean ok, String error, String deviceId) {
        PrintJob job = repository.findById(jobId).orElse(null);
        if (job == null) {
            return false;
        }
        job.setStatus(ok ? PrintJobStatus.PRINTED : PrintJobStatus.FAILED);
        job.setPrintedAt(LocalDateTime.now());
        // 补发的任务（pendingMessages）没有走 deliver，这里补一次计数，避免显示 0 次尝试
        if (job.getAttempts() == 0) {
            job.setAttempts(1);
        }
        if (!ok) {
            job.setError(trim(error, 250));
        }
        if (StringUtils.hasText(deviceId)) {
            job.setDeviceId(deviceId);
        }
        repository.save(job);
        log.info("打印任务 {} 回执：{} {}", job.getBillNo(), ok ? "已打印" : "失败", ok ? "" : trim(error, 120));
        return true;
    }

    public void send(WebSocketSession session, Object payload) {
        try {
            String json = payload instanceof String text ? text : objectMapper.writeValueAsString(payload);
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (Exception e) {
            log.warn("向打印客户端发送消息失败：{}", e.getMessage());
        }
    }

    /** 统一的消息格式：{type:"job", job:{id, billNo, appointmentId, bill:{...}}} */
    public Map<String, Object> jobMessage(PrintJob job) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "job");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", job.getId());
        body.put("billNo", job.getBillNo());
        body.put("appointmentId", job.getAppointmentId());
        try {
            body.put("bill", objectMapper.readValue(job.getPayload(), Map.class));
        } catch (Exception e) {
            body.put("bill", job.getPayload());
        }
        body.put("createdAt", job.getCreatedAt() == null ? null : job.getCreatedAt().format(TS));
        message.put("job", body);
        return message;
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
