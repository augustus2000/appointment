package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.common.PageResult;
import com.example.appointment.domain.ItemStatus;
import com.example.appointment.domain.QuotaLogType;
import com.example.appointment.dto.QuotaDeduction;
import com.example.appointment.dto.QuotaGrantBatchRequest;
import com.example.appointment.dto.QuotaGrantRequest;
import com.example.appointment.dto.CustomerQuotaBriefVO;
import com.example.appointment.dto.QuotaLogVO;
import com.example.appointment.dto.QuotaVO;
import com.example.appointment.dto.WorkerDeductVO;
import com.example.appointment.entity.Appointment;
import com.example.appointment.entity.ItemQuota;
import com.example.appointment.entity.QuotaLog;
import com.example.appointment.entity.QuotaLogItem;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.entity.User;
import com.example.appointment.repository.AppointmentRepository;
import com.example.appointment.repository.ItemQuotaRepository;
import com.example.appointment.repository.QuotaLogItemRepository;
import com.example.appointment.repository.QuotaLogRepository;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 计次卡：顾客在某个项目上的剩余次数。
 * 充值加、完成扣，每一次变动都落一条 quota_logs，师傅端可查流水。
 */
@Service
@RequiredArgsConstructor
public class QuotaService {

    /** 通用/兜底项目不办计次卡：「其他」是现场随手加的项目，没有固定服务次数 */
    private static final Set<String> NON_GRANTABLE_ITEM_NAMES = Set.of("其他");

    private final ItemQuotaRepository quotaRepository;
    private final QuotaLogRepository logRepository;
    private final QuotaLogItemRepository logItemRepository;
    private final ServiceItemRepository itemRepository;
    private final UserRepository userRepository;
    private final AppointmentRepository appointmentRepository;

    /**
     * 顾客各项目的剩余次数：只列充过值的项目。
     * 在售项目有几十个，全列出来表格会长得没法看；没充过的项目师傅在充值页里挑就行。
     */
    @Transactional(readOnly = true)
    public List<QuotaVO> quotasOf(Long userId) {
        requireUser(userId);
        List<ItemQuota> rows = new ArrayList<>(quotaRepository.findByUserId(userId));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, ServiceItem> items = itemRepository.findAllById(
                        rows.stream().map(ItemQuota::getItemId).toList())
                .stream().collect(Collectors.toMap(ServiceItem::getId, Function.identity()));
        // 按项目 id 排，跟后台建的顺序一致，多次进出页面次序不乱
        rows.sort(Comparator.comparing(ItemQuota::getItemId));
        List<QuotaVO> result = new ArrayList<>(rows.size());
        for (ItemQuota row : rows) {
            QuotaVO vo = toQuotaVO(row, items);
            if (vo != null) {
                result.add(vo);
            }
        }
        return result;
    }

    /**
     * 一批顾客的计次余额摘要：选人页那一行「天崩地裂 155 次」就用它，一次查齐，不逐个顾客打库。
     * 只给还有次数的项目，剩 0 次的当没有——那一行是给师傅判断「这人还用不用充」。
     */
    @Transactional(readOnly = true)
    public List<CustomerQuotaBriefVO> summariesOf(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        List<ItemQuota> rows = quotaRepository.findByUserIdIn(userIds);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, ServiceItem> items = itemRepository.findAllById(
                        rows.stream().map(ItemQuota::getItemId).distinct().toList())
                .stream().collect(Collectors.toMap(ServiceItem::getId, Function.identity()));
        Map<Long, List<ItemQuota>> grouped = rows.stream()
                .collect(Collectors.groupingBy(ItemQuota::getUserId));
        List<CustomerQuotaBriefVO> result = new ArrayList<>(grouped.size());
        for (Map.Entry<Long, List<ItemQuota>> entry : grouped.entrySet()) {
            List<QuotaVO> list = new ArrayList<>();
            entry.getValue().stream()
                    .sorted(Comparator.comparing(ItemQuota::getItemId))
                    .forEach(row -> {
                        if (row.getRemaining() <= 0) {
                            return;
                        }
                        QuotaVO vo = toQuotaVO(row, items);
                        if (vo != null) {
                            list.add(vo);
                        }
                    });
            if (!list.isEmpty()) {
                result.add(new CustomerQuotaBriefVO(entry.getKey(), list));
            }
        }
        return result;
    }

    /** 一行计次余额转返回体：「其他」这种不办卡的项目直接跳过，返回 null */
    private QuotaVO toQuotaVO(ItemQuota row, Map<Long, ServiceItem> items) {
        ServiceItem item = items.get(row.getItemId());
        if (item != null && NON_GRANTABLE_ITEM_NAMES.contains(item.getItemName())) {
            // 「其他」只是预约时不确定项目的占位，不办计次卡，历史上误充的也不显示
            return null;
        }
        String name;
        if (item == null) {
            name = "已删除项目";
        } else if (item.getStatus() == ItemStatus.ACTIVE) {
            name = item.getItemName();
        } else {
            // 下架了但还压着次数，也得让师傅看见，不然这笔次数就消失了
            name = item.getItemName() + "（已下架）";
        }
        return new QuotaVO(row.getItemId(), name, row.getRemaining());
    }

    /** 可办计次卡的项目：在售项目里去掉「其他」这种通用项目 */
    @Transactional(readOnly = true)
    public List<ServiceItem> grantableItems() {
        return itemRepository.findByStatusOrderByBuiltinAscIdAsc(ItemStatus.ACTIVE).stream()
                .filter(item -> !NON_GRANTABLE_ITEM_NAMES.contains(item.getItemName()))
                .toList();
    }

    /** 师傅给顾客单个项目充次数：内部就是「只选了一个项目」的批量充值 */
    @Transactional
    public QuotaVO grant(Long operatorId, QuotaGrantRequest request) {
        return grantBatch(operatorId, new QuotaGrantBatchRequest(request.userId(), request.remark(),
                request.proofs(),
                List.of(new QuotaGrantBatchRequest.Item(request.itemId(), request.count()))))
                .get(0);
    }

    /**
     * 一次充多个项目：整单只记一条「充值」流水，各项目次数存进明细子表；
     * 备注和凭据也是整单共用的，所以流水里一条记录配一份凭据。
     * 同一个项目重复传会分别累加，任何一项不合法整单回滚。
     */
    @Transactional
    public List<QuotaVO> grantBatch(Long operatorId, QuotaGrantBatchRequest request) {
        requireUser(request.userId());
        List<QuotaVO> result = new ArrayList<>(request.items().size());
        List<QuotaLogItem> details = new ArrayList<>(request.items().size());
        for (QuotaGrantBatchRequest.Item item : request.items()) {
            ServiceItem serviceItem = requireGrantableItem(item.itemId());
            ItemQuota quota = quotaRepository.findForUpdate(request.userId(), item.itemId())
                    .orElseGet(() -> {
                        ItemQuota fresh = new ItemQuota();
                        fresh.setUserId(request.userId());
                        fresh.setItemId(item.itemId());
                        fresh.setRemaining(0);
                        return fresh;
                    });
            quota.setRemaining(quota.getRemaining() + item.count());
            quotaRepository.save(quota);
            details.add(newDetail(item.itemId(), item.count(), quota.getRemaining()));
            result.add(new QuotaVO(serviceItem.getId(), serviceItem.getItemName(), quota.getRemaining()));
        }
        writeLog(request.userId(), QuotaLogType.GRANT, null, operatorId,
                trimToNull(request.remark()), request.proofs(), details);
        return result;
    }

    private QuotaLogItem newDetail(Long itemId, int count, int remainingAfter) {
        QuotaLogItem detail = new QuotaLogItem();
        detail.setItemId(itemId);
        detail.setItemCount(count);
        detail.setRemainingAfter(remainingAfter);
        return detail;
    }

    /**
     * 给某条充值流水补凭据图片：充值当时没拍，事后补上。
     * 只允许补「充值」流水，扣次不需要收款凭据。
     */
    @Transactional
    public QuotaLogVO attachProof(Long logId, List<String> proofs) {
        QuotaLog log = logRepository.findById(logId)
                .orElseThrow(() -> BizException.notFound("流水不存在"));
        if (log.getLogType() != QuotaLogType.GRANT) {
            throw new BizException("只有充值记录可以补凭据");
        }
        // 补凭据是往上加，不是覆盖：本来有的一张不丢，最多累计 9 张
        List<String> merged = new ArrayList<>(log.proofList());
        merged.addAll(proofs);
        log.applyProofs(merged);
        logRepository.save(log);
        return toVO(log, logItemRepository.findByLogIdInOrderByIdAsc(List.of(logId)));
    }

    /**
     * 完成服务时扣次：可一次扣多个项目。
     * 先锁行再统一校验，任一项目不够就整单失败，不会扣一半。
     */
    @Transactional
    public List<QuotaVO> deduct(Long userId, List<QuotaDeduction> deductions,
                                Long appointmentId, Long operatorId, String remark) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (QuotaDeduction deduction : deductions) {
            if (deduction != null && deduction.itemId() != null && deduction.count() > 0) {
                merged.merge(deduction.itemId(), deduction.count(), Integer::sum);
            }
        }
        if (merged.isEmpty()) {
            return List.of();
        }

        Map<Long, ItemQuota> locked = new LinkedHashMap<>();
        Map<Long, String> names = new HashMap<>();
        // 「其他」是通用占位项目，不计次：出现在扣次明细里直接忽略，不报次数不足
        merged.entrySet().removeIf(entry -> NON_GRANTABLE_ITEM_NAMES.contains(itemRepository
                .findById(entry.getKey())
                .map(ServiceItem::getItemName)
                .orElse("")));
        if (merged.isEmpty()) {
            return List.of();
        }
        for (Long itemId : merged.keySet()) {
            names.put(itemId, itemRepository.findById(itemId)
                    .map(ServiceItem::getItemName).orElse("已删除项目"));
            locked.put(itemId, quotaRepository.findForUpdate(userId, itemId).orElse(null));
        }

        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            ItemQuota quota = locked.get(entry.getKey());
            int remaining = quota == null ? 0 : quota.getRemaining();
            if (remaining < entry.getValue()) {
                throw new BizException("「" + names.get(entry.getKey()) + "」次数不足，当前剩余 "
                        + remaining + " 次，需要扣 " + entry.getValue() + " 次");
            }
        }

        List<QuotaVO> result = new ArrayList<>();
        List<QuotaLogItem> details = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            ItemQuota quota = locked.get(entry.getKey());
            int after = quota.getRemaining() - entry.getValue();
            quota.setRemaining(after);
            quotaRepository.save(quota);
            details.add(newDetail(entry.getKey(), -entry.getValue(), after));
            result.add(new QuotaVO(entry.getKey(), names.get(entry.getKey()), after));
        }
        // 一次服务扣了几个项目，也只记一条「扣次」流水，明细挂子表
        writeLog(userId, QuotaLogType.DEDUCT, appointmentId, operatorId,
                trimToNull(remark), null, details);
        return result;
    }

    /** 顾客最近的计次流水（充值 / 扣次），最多 50 条 */
    @Transactional(readOnly = true)
    public List<QuotaLogVO> logsOf(Long userId) {
        requireUser(userId);
        List<QuotaLog> logs = logRepository.findTop50ByUserIdOrderByIdDesc(userId);
        if (logs.isEmpty()) {
            return List.of();
        }
        Map<Long, List<QuotaLogItem>> details = logItemRepository
                .findByLogIdInOrderByIdAsc(logs.stream().map(QuotaLog::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(QuotaLogItem::getLogId));
        return logs.stream()
                .map(log -> toVO(log, details.getOrDefault(log.getId(), List.of())))
                .toList();
    }

    /**
     * 师傅端「扣费服务」：这个师傅名下所有扣次记录，可按顾客姓名 / 手机号 / 项目 / 备注搜。
     * 店里的流水量级不大，一次全取回来在内存里筛和翻页，省得为每个条件写一条 JPQL。
     */
    @Transactional(readOnly = true)
    public PageResult<WorkerDeductVO> deductLogsOf(Long workerId, String keyword, int page, int size) {
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), 50);
        List<QuotaLog> logs = logRepository.findByOperatorIdAndLogTypeOrderByIdDesc(workerId, QuotaLogType.DEDUCT);
        if (logs.isEmpty()) {
            return PageResult.of(List.of(), 0, pageNo, pageSize);
        }
        Map<Long, List<QuotaLogItem>> details = logItemRepository
                .findByLogIdInOrderByIdAsc(logs.stream().map(QuotaLog::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(QuotaLogItem::getLogId));
        Set<Long> itemIds = new java.util.HashSet<>();
        logs.stream().map(QuotaLog::getItemId).filter(java.util.Objects::nonNull).forEach(itemIds::add);
        details.values().forEach(rows -> rows.forEach(row -> itemIds.add(row.getItemId())));
        Map<Long, String> itemNames = itemIds.isEmpty() ? Map.of()
                : itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(ServiceItem::getId, ServiceItem::getItemName));
        Map<Long, User> customers = userRepository
                .findAllById(logs.stream().map(QuotaLog::getUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));

        Map<Long, Appointment> appointments = appointmentRepository.findAllById(
                        logs.stream().map(QuotaLog::getAppointmentId)
                                .filter(java.util.Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Appointment::getId, Function.identity()));

        String kw = keyword == null ? "" : keyword.trim();
        List<WorkerDeductVO> all = new ArrayList<>(logs.size());
        for (QuotaLog log : logs) {
            User customer = customers.get(log.getUserId());
            String name = customer == null ? "" : firstText(customer.getNickname(), customer.getRealName());
            String phone = customer == null || customer.getPhone() == null ? "" : customer.getPhone();
            List<QuotaLogVO.Item> items = itemsOf(log, details.getOrDefault(log.getId(), List.of()), itemNames);
            if (!kw.isEmpty() && !matchesDeduct(kw, name, phone, log.getRemark(), items)) {
                continue;
            }
            Appointment appointment = log.getAppointmentId() == null ? null : appointments.get(log.getAppointmentId());
            List<String> billProofs = appointment == null ? List.of() : splitBillProofs(appointment.getBillProof());
            all.add(new WorkerDeductVO(
                    log.getId(),
                    log.getUserId(),
                    name.isEmpty() ? "已删除顾客" : name,
                    phone,
                    name.isEmpty() ? "客" : name.substring(0, 1),
                    customer == null ? "" : nullToEmpty(customer.getAvatar()),
                    log.getChangeCount(),
                    log.getAppointmentId(),
                    appointment == null || appointment.getAppointDate() == null
                            ? "" : appointment.getAppointDate().toString(),
                    appointment == null ? "" : nullToEmpty(appointment.getAppointTime()),
                    log.getRemark(),
                    log.getCreateTime() == null ? ""
                            : log.getCreateTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                    items,
                    !billProofs.isEmpty(),
                    billProofs,
                    appointment == null ? "" : nullToEmpty(appointment.getBillRemark()),
                    appointment == null || appointment.getBillUploadTime() == null ? ""
                            : appointment.getBillUploadTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            ));
        }
        int from = Math.min((pageNo - 1) * pageSize, all.size());
        int to = Math.min(from + pageSize, all.size());
        return PageResult.of(all.subList(from, to), all.size(), pageNo, pageSize);
    }

    /** 账单照片存在一列里，多张用英文逗号拼在一起 */
    private List<String> splitBillProofs(String billProof) {
        if (billProof == null || billProof.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : billProof.split(",")) {
            String path = part.trim();
            if (!path.isEmpty()) {
                result.add(path);
            }
        }
        return result;
    }

    private String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private boolean matchesDeduct(String kw, String name, String phone, String remark, List<QuotaLogVO.Item> items) {
        if (contains(name, kw) || contains(phone, kw) || contains(remark, kw)) {
            return true;
        }
        return items.stream().anyMatch(item -> contains(item.itemName(), kw));
    }

    private boolean contains(String text, String kw) {
        return text != null && text.contains(kw);
    }

    private String firstText(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        return b == null ? "" : b.trim();
    }

    /** 流水明细：新数据看子表，老数据用主表字段兜一条 */
    private List<QuotaLogVO.Item> itemsOf(QuotaLog log, List<QuotaLogItem> details, Map<Long, String> itemNames) {
        if (details != null && !details.isEmpty()) {
            return details.stream()
                    .map(detail -> new QuotaLogVO.Item(detail.getItemId(),
                            itemNames.getOrDefault(detail.getItemId(), "已删除项目"),
                            detail.getItemCount(),
                            detail.getRemainingAfter()))
                    .toList();
        }
        if (log.getItemId() == null) {
            return List.of();
        }
        return List.of(new QuotaLogVO.Item(log.getItemId(),
                itemNames.getOrDefault(log.getItemId(), "已删除项目"),
                log.getChangeCount(),
                log.getRemainingAfter() == null ? 0 : log.getRemainingAfter()));
    }

    /** 流水转返回体：项目名一次查齐，别每条流水都打一次库 */
    private QuotaLogVO toVO(QuotaLog log, List<QuotaLogItem> details) {
        Set<Long> itemIds = details.stream().map(QuotaLogItem::getItemId)
                .collect(Collectors.toCollection(java.util.HashSet::new));
        if (log.getItemId() != null) {
            itemIds.add(log.getItemId());
        }
        Map<Long, String> names = itemIds.isEmpty() ? Map.of()
                : itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(ServiceItem::getId, ServiceItem::getItemName));
        return QuotaLogVO.from(log, details, names);
    }

    /**
     * 写一条流水 + 它的项目明细。
     * 只有一个项目时把项目 id / 余次也冗余到主表，方便旧代码和老数据口径；
     * 多个项目时主表这两列留空，总数记 changeCount。
     */
    private void writeLog(Long userId, QuotaLogType type, Long appointmentId, Long operatorId,
                          String remark, List<String> proofs, List<QuotaLogItem> details) {
        if (details == null || details.isEmpty()) {
            return;
        }
        QuotaLog log = new QuotaLog();
        log.setUserId(userId);
        log.setChangeCount(details.stream().mapToInt(QuotaLogItem::getItemCount).sum());
        if (details.size() == 1) {
            log.setItemId(details.get(0).getItemId());
            log.setRemainingAfter(details.get(0).getRemainingAfter());
        }
        log.setLogType(type);
        log.setAppointmentId(appointmentId);
        log.setOperatorId(operatorId);
        log.setRemark(remark);
        log.applyProofs(proofs);
        logRepository.save(log);
        for (QuotaLogItem detail : details) {
            detail.setLogId(log.getId());
            logItemRepository.save(detail);
        }
    }

    private void requireUser(Long userId) {
        if (userId == null || !userRepository.existsById(userId)) {
            throw BizException.notFound("顾客不存在");
        }
    }

    /** 取可计次的项目：兜底项目（「其他」）直接拒绝 */
    private ServiceItem requireGrantableItem(Long itemId) {
        ServiceItem item = requireItem(itemId);
        if (NON_GRANTABLE_ITEM_NAMES.contains(item.getItemName())) {
            throw new BizException("「" + item.getItemName() + "」是通用项目，不能办计次卡");
        }
        return item;
    }

    private ServiceItem requireItem(Long itemId) {
        return itemRepository.findById(itemId)
                .orElseThrow(() -> BizException.notFound("项目不存在"));
    }

    private String trimToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
