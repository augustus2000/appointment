package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.common.PageResult;
import com.example.appointment.domain.AppointmentStatus;
import com.example.appointment.domain.ItemStatus;
import com.example.appointment.domain.QuotaLogType;
import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.dto.AppointmentCreateRequest;
import com.example.appointment.dto.AppointmentUpdateRequest;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.ProxyAppointmentRequest;
import com.example.appointment.dto.QuotaDeduction;
import com.example.appointment.dto.QuotaVO;
import com.example.appointment.entity.QuotaLog;
import com.example.appointment.entity.Appointment;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.entity.User;
import com.example.appointment.repository.AppointmentRepository;
import com.example.appointment.repository.QuotaLogRepository;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.repository.UserRepository;
import com.example.appointment.security.LoginUser;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 预约核心业务：提交、查询、状态流转、管理员调整。
 */
@Service
@RequiredArgsConstructor
public class AppointmentService {

    /** 结账没传账单照片 = 待上传账单 */
    private static final String BILL_PENDING = "pending";
    private static final String BILL_UPLOADED = "uploaded";
    /** 账单照片一次最多传几张（小票 + 支付截图 + 聊天记录够用了） */
    private static final int BILL_MAX_PHOTOS = 9;

    private final AppointmentRepository appointmentRepository;
    private final UserRepository userRepository;
    private final ServiceItemRepository itemRepository;
    private final BlockSlotService blockSlotService;
    private final QuotaService quotaService;
    private final QuotaLogRepository quotaLogRepository;
    private final PrintJobService printJobService;

    /* ==================== 提交预约 ==================== */

    @Transactional
    public AppointmentVO createByUser(Long userId, AppointmentCreateRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> BizException.notFound("用户不存在"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BizException(403, "账号已被封禁，无法提交预约");
        }
        User worker = requireBookableWorker(request.workerId());
        checkBookableDate(request.appointDate());
        blockSlotService.assertBookable(worker.getId(), request.appointDate(), request.appointTime());
        ServiceItem item = resolveItem(request.itemId(), request.itemRemark());

        Appointment appointment = new Appointment();
        appointment.setUserId(user.getId());
        appointment.setWorkerId(worker.getId());
        appointment.setAppointDate(request.appointDate());
        appointment.setAppointTime(request.appointTime().trim());
        appointment.setItemId(item == null ? null : item.getId());
        appointment.setItemRemark(trimToNull(request.itemRemark()));
        // 状态只有「待服务」，延展时段只是多一个「等师傅审核」的子状态
        appointment.setStatus(AppointmentStatus.PENDING);
        appointment.setNeedReview(BlockSlotService.requiresReview(appointment.getAppointTime()));
        appointment.setContactName(StringUtils.hasText(request.contactName())
                ? request.contactName().trim() : user.getRealName());
        appointment.setContactPhone(StringUtils.hasText(request.contactPhone())
                ? request.contactPhone().trim() : user.getPhone());
        appointment.setRemark(trimToNull(request.remark()));
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /**
     * 师傅代客预约：服务师傅固定为当前登录师傅，预约归属到所选顾客。
     */
    @Transactional
    public AppointmentVO createByWorker(Long workerId, ProxyAppointmentRequest request) {
        User worker = userRepository.findById(workerId)
                .orElseThrow(() -> BizException.notFound("师傅不存在"));
        if (worker.getRole() != Role.WORKER) {
            throw BizException.forbidden("当前账号不是师傅账号");
        }
        if (worker.getStatus() != UserStatus.ACTIVE) {
            throw new BizException(403, "账号已被禁用，无法代客预约");
        }
        // customerId 为空 = 新客代下单：不关联系统账号，只在预约里留联系人和名字
        User customer = null;
        if (request.customerId() != null) {
            customer = userRepository.findById(request.customerId())
                    .orElseThrow(() -> BizException.notFound("顾客不存在"));
            if (customer.getRole() != Role.USER) {
                throw new BizException("只能为普通用户创建预约");
            }
            if (customer.getStatus() != UserStatus.ACTIVE) {
                throw new BizException("该顾客账号已被封禁，无法创建预约");
            }
        } else if (!StringUtils.hasText(request.contactName())) {
            throw new BizException("新客预约请填写顾客姓名");
        }
        checkBookableDate(request.appointDate());
        // 时段可以选多档，但必须连续：合成 "09:00-10:30" 一条预约，占用覆盖到的每个半小时档
        List<String> slots = BlockSlotService.requireContiguous(request.requestedSlots());
        String appointTime = BlockSlotService.mergeSlots(slots);
        blockSlotService.assertBookable(worker.getId(), request.appointDate(), appointTime);
        ServiceItem item = resolveItem(request.itemId(), request.itemRemark());

        Appointment appointment = new Appointment();
        appointment.setUserId(customer == null ? null : customer.getId());
        appointment.setWorkerId(worker.getId());
        appointment.setAppointDate(request.appointDate());
        appointment.setAppointTime(appointTime);
        appointment.setItemId(item == null ? null : item.getId());
        appointment.setItemRemark(trimToNull(request.itemRemark()));
        // 状态只有「待服务」，延展时段只是多一个「等师傅审核」的子状态
        appointment.setStatus(AppointmentStatus.PENDING);
        appointment.setNeedReview(BlockSlotService.requiresReview(appointment.getAppointTime()));
        appointment.setContactName(StringUtils.hasText(request.contactName())
                ? request.contactName().trim() : (customer == null ? null : customer.getRealName()));
        appointment.setContactPhone(StringUtils.hasText(request.contactPhone())
                ? request.contactPhone().trim() : (customer == null ? null : customer.getPhone()));
        appointment.setRemark(trimToNull(request.remark()));
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /* ==================== 查询 ==================== */

    @Transactional(readOnly = true)
    public PageResult<AppointmentVO> listForUser(Long userId, String status, int page, int size) {
        Pageable pageable = pageable(page, size, Sort.by(Sort.Direction.DESC, "createTime").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<Appointment> result = StringUtils.hasText(status)
                ? appointmentRepository.findAll(userSpec(userId, parseStatus(status), isReviewFilter(status)), pageable)
                : appointmentRepository.findByUserId(userId, pageable);
        return PageResult.of(toVOs(result.getContent()), result.getTotalElements(), result.getNumber() + 1, result.getSize());
    }

    @Transactional(readOnly = true)
    public PageResult<AppointmentVO> listForWorker(Long workerId, LocalDate date, String status, int page, int size) {
        Pageable pageable = pageable(page, size, Sort.by(Sort.Direction.DESC, "createTime").and(Sort.by(Sort.Direction.DESC, "id")));
        AppointmentStatus statusEnum = StringUtils.hasText(status) ? parseStatus(status) : null;
        Boolean reviewOnly = isReviewFilter(status) ? Boolean.TRUE : null;
        Page<Appointment> result = appointmentRepository.findAll(workerSpec(workerId, date, statusEnum, reviewOnly), pageable);
        return PageResult.of(toVOs(result.getContent()), result.getTotalElements(), result.getNumber() + 1, result.getSize());
    }

    @Transactional(readOnly = true)
    public PageResult<AppointmentVO> listForAdmin(LocalDate date, Long workerId, Long userId, String status,
                                                  Long itemId, int page, int size) {
        Pageable pageable = pageable(page, size, Sort.by(Sort.Direction.DESC, "createTime").and(Sort.by(Sort.Direction.DESC, "id")));
        AppointmentStatus statusEnum = StringUtils.hasText(status) ? parseStatus(status) : null;
        Specification<Appointment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (date != null) {
                predicates.add(cb.equal(root.get("appointDate"), date));
            }
            if (workerId != null) {
                predicates.add(cb.equal(root.get("workerId"), workerId));
            }
            if (userId != null) {
                predicates.add(cb.equal(root.get("userId"), userId));
            }
            if (itemId != null) {
                predicates.add(cb.equal(root.get("itemId"), itemId));
            }
            if (statusEnum != null) {
                predicates.add(cb.equal(root.get("status"), statusEnum));
            }
            if (isReviewFilter(status)) {
                predicates.add(cb.isTrue(root.get("needReview")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<Appointment> result = appointmentRepository.findAll(spec, pageable);
        return PageResult.of(toVOs(result.getContent()), result.getTotalElements(), result.getNumber() + 1, result.getSize());
    }

    @Transactional(readOnly = true)
    public AppointmentVO detail(Long id, LoginUser current) {
        Appointment appointment = requireAppointment(id);
        switch (current.role()) {
            case USER -> {
                if (!current.id().equals(appointment.getUserId())) {
                    throw BizException.forbidden("无权查看该预约");
                }
            }
            case WORKER -> {
                if (!appointment.getWorkerId().equals(current.id())) {
                    throw BizException.forbidden("无权查看该预约");
                }
            }
            default -> {
            }
        }
        return toVOs(List.of(appointment)).get(0);
    }

    @Transactional(readOnly = true)
    public List<Appointment> listByUserId(Long userId) {
        return appointmentRepository.findTop50ByUserIdOrderByCreateTimeDescIdDesc(userId);
    }

    /* ==================== 状态流转 ==================== */

    @Transactional
    public AppointmentVO cancelByUser(Long id, Long userId) {
        Appointment appointment = requireAppointment(id);
        if (!userId.equals(appointment.getUserId())) {
            throw BizException.forbidden("无权操作该预约");
        }
        if (appointment.getStatus() != AppointmentStatus.PENDING) {
            throw new BizException("只有「待服务」的预约可以取消");
        }
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancelTime(LocalDateTime.now());
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /**
     * 师傅端状态流转：待服务（待审核）→（通过）待服务（审核通过）；
     * 待服务（待审核）→（驳回）已驳回，必须给理由；待服务 →（取消）已取消，也必须给理由。
     * 「待审核」只是待服务的子状态，通过 = 把 need_review 清掉。
     */
    @Transactional
    public AppointmentVO updateStatusByWorker(Long id, Long workerId, String status, String reason) {
        Appointment appointment = requireAppointment(id);
        if (!appointment.getWorkerId().equals(workerId)) {
            throw BizException.forbidden("无权操作该预约");
        }
        AppointmentStatus target = parseStatus(status);
        AppointmentStatus current = appointment.getStatus();
        if (current == AppointmentStatus.CANCELLED) {
            throw new BizException("预约已取消，不能再修改状态");
        }
        if (current == AppointmentStatus.REJECTED) {
            throw new BizException("预约已驳回，不能再修改状态");
        }
        if (current == AppointmentStatus.COMPLETED) {
            throw new BizException("预约已完成，不能再修改状态");
        }
        LocalDateTime now = LocalDateTime.now();
        switch (target) {
            case PENDING -> {
                if (current != AppointmentStatus.PENDING || !appointment.isNeedReview()) {
                    throw new BizException("只有「待审核」的预约可以通过");
                }
                appointment.setNeedReview(false);
                appointment.setReviewTime(now);
            }
            case COMPLETED -> {
                if (current != AppointmentStatus.PENDING || appointment.isNeedReview()) {
                    throw new BizException("只有「待服务」的预约可以点完成");
                }
                appointment.setCompleteTime(now);
            }
            case REJECTED -> {
                if (current != AppointmentStatus.PENDING || !appointment.isNeedReview()) {
                    throw new BizException("只有「待审核」的预约可以驳回");
                }
                String text = trimToNull(reason);
                if (text == null) {
                    throw new BizException("驳回请填写理由");
                }
                appointment.setRejectReason(text);
                appointment.setRejectTime(now);
            }
            case CANCELLED -> {
                if (current != AppointmentStatus.PENDING || appointment.isNeedReview()) {
                    throw new BizException("只有「待服务」的预约可以取消");
                }
                String text = trimToNull(reason);
                if (text == null) {
                    throw new BizException("取消请填写理由");
                }
                appointment.setCancelReason(text);
                appointment.setCancelTime(now);
            }
            default -> throw new BizException("不支持的状态变更");
        }
        appointment.setStatus(target);
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /**
     * 师傅点「结账」：可选地同时扣多个项目的次数，扣次与结账在同一个事务里，
     * 扣失败（次数不足）就整单不结账。
     */
    public AppointmentVO completeByWorker(Long id, Long workerId, List<QuotaDeduction> deductions, String remark) {
        return completeByWorker(id, workerId, deductions, remark, null, null, null);
    }

    /**
     * 结账：扣次数 + 置为已完成，顺带把账单照片带上（可以不带，事后再补）。
     * 不带账单照片的已完成单会显示成「待上传账单」，挂在师傅的待处理单里。
     */
    @Transactional
    public AppointmentVO completeByWorker(Long id, Long workerId, List<QuotaDeduction> deductions, String remark,
                                          String billProof, String billRemark, String mode) {
        Appointment appointment = requireAppointment(id);
        if (!appointment.getWorkerId().equals(workerId)) {
            throw BizException.forbidden("无权操作该预约");
        }
        if (appointment.getStatus() == AppointmentStatus.COMPLETED) {
            throw new BizException("预约已完成，不能再修改状态");
        }
        if (appointment.getStatus() != AppointmentStatus.PENDING || appointment.isNeedReview()) {
            throw new BizException("只有「待服务」的预约可以结账");
        }

        List<QuotaDeduction> valid = deductions == null ? List.of()
                : deductions.stream().filter(d -> d != null && d.itemId() != null && d.count() > 0).toList();
        // 现金收费：没有账号的单只能走这条；有账号也可以由师傅主动选（按项目原价收钱，不扣次）
        boolean cash = cashMode(mode) || appointment.getUserId() == null;
        List<QuotaVO> quotas = List.of();
        if (cash) {
            appointment.setBillAmount(chargeAmount(valid));
        } else if (!valid.isEmpty()) {
            quotas = quotaService.deduct(appointment.getUserId(), valid, appointment.getId(), workerId, remark);
        }

        appointment.setStatus(AppointmentStatus.COMPLETED);
        appointment.setCompleteTime(LocalDateTime.now());
        if (StringUtils.hasText(billProof)) {
            appointment.setBillProof(checkBillPath(billProof));
            appointment.setBillState(BILL_UPLOADED);
            appointment.setBillUploadTime(LocalDateTime.now());
        } else {
            // 没传账单照片：挂「待上传账单」，进师傅的待处理单
            appointment.setBillState(BILL_PENDING);
        }
        // 说明跟照片解耦：这单暂不上传照片也可以先写清楚发生了什么
        appointment.setBillRemark(normalizeBillRemark(billRemark));
        appointmentRepository.save(appointment);
        AppointmentVO vo = toVOs(List.of(appointment)).get(0);
        // 结账完成：生成小票打印任务，事务提交后推给在线的打印客户端
        printJobService.enqueueBill(vo, valid, quotas, remark, cash);
        return vo;
    }

    /**
     * 师傅点「打印账单」：按当前明细生成小票推给在线客户端，不结账、不扣次。
     * 余次取顾客现在的实际剩余，扣次数量以页面传上来的为准。
     */
    @Transactional
    public Map<String, Object> printBill(Long id, Long workerId, List<QuotaDeduction> deductions,
                                         String remark, String mode) {
        Appointment appointment = requireAppointment(id);
        if (!appointment.getWorkerId().equals(workerId)) {
            throw BizException.forbidden("无权操作该预约");
        }
        if (appointment.getStatus() == AppointmentStatus.CANCELLED
                || appointment.getStatus() == AppointmentStatus.REJECTED) {
            throw new BizException("这单已取消或已驳回，打不出账单");
        }
        List<QuotaDeduction> valid = deductions == null ? List.of()
                : deductions.stream().filter(d -> d != null && d.itemId() != null && d.count() > 0).toList();
        boolean cash = cashMode(mode) || appointment.getUserId() == null;
        List<QuotaVO> quotas = List.of();
        if (cash) {
            // 现金单不查次卡，金额在 PrintJobService 里按项目原价算
            quotas = List.of();
        } else if (!valid.isEmpty() && appointment.getUserId() != null) {
            quotas = quotaService.quotasOf(appointment.getUserId());
        } else if (appointment.getStatus() == AppointmentStatus.COMPLETED && appointment.getUserId() != null) {
            // 补打已结账的单：按当时的扣次流水还原明细，别打出一张「无扣次」的小票
            List<QuotaLog> logs = quotaLogRepository.findByAppointmentIdOrderByIdAsc(id).stream()
                    .filter(log -> log.getLogType() == QuotaLogType.DEDUCT && log.getItemId() != null)
                    .toList();
            if (!logs.isEmpty()) {
                Map<Long, String> names = quotaService.quotasOf(appointment.getUserId()).stream()
                        .collect(Collectors.toMap(QuotaVO::itemId, QuotaVO::itemName, (a, b) -> a));
                valid = logs.stream()
                        .map(log -> new QuotaDeduction(log.getItemId(), Math.abs(log.getChangeCount())))
                        .toList();
                quotas = logs.stream()
                        .map(log -> new QuotaVO(log.getItemId(),
                                names.getOrDefault(log.getItemId(), "已删除项目"),
                                log.getRemainingAfter() == null ? 0 : log.getRemainingAfter()))
                        .toList();
            }
        }
        AppointmentVO vo = toVOs(List.of(appointment)).get(0);
        return printJobService.enqueueNow(vo, valid, quotas, remark, cash);
    }

    private static boolean cashMode(String mode) {
        return "cash".equalsIgnoreCase(mode == null ? null : mode.trim());
    }

    /**
     * 现金单金额 = Σ(项目原价 × 次数)；有任何一项没维护原价就返回 null（账单上写「待定价」，不写 0 元）。
     */
    private java.math.BigDecimal chargeAmount(List<QuotaDeduction> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        for (QuotaDeduction d : items) {
            ServiceItem item = itemRepository.findById(d.itemId()).orElse(null);
            if (item == null || item.getPrice() == null) {
                return null;
            }
            total = total.add(item.getPrice().multiply(java.math.BigDecimal.valueOf(d.count())));
        }
        return total.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /**
     * 事后补账单照片：只给已完成的单补，补完就从「待上传账单」里消失。
     */
    @Transactional
    public AppointmentVO attachBillProof(Long id, Long workerId, String proof, String remark) {
        Appointment appointment = requireAppointment(id);
        if (!appointment.getWorkerId().equals(workerId)) {
            throw BizException.forbidden("无权操作该预约");
        }
        if (appointment.getStatus() != AppointmentStatus.COMPLETED) {
            throw new BizException("只有已完成的单才需要补账单照片");
        }
        appointment.setBillProof(checkBillPath(proof));
        appointment.setBillState(BILL_UPLOADED);
        appointment.setBillUploadTime(LocalDateTime.now());
        String cleanRemark = normalizeBillRemark(remark);
        if (cleanRemark != null) {
            appointment.setBillRemark(cleanRemark);
        }
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /** 师傅的待上传账单：已完成但还没账单照片的单，最近结账的排前面 */
    public List<AppointmentVO> billsToUpload(Long workerId) {
        return toVOs(appointmentRepository.findTop50ByWorkerIdAndStatusAndBillStateOrderByIdDesc(
                workerId, AppointmentStatus.COMPLETED, BILL_PENDING));
    }

    /**
     * 账单照片允许一次传多张（小票、支付截图、聊天记录），最多 9 张，逗号分隔存一列。
     * 只认本系统上传目录下的路径，避免塞外部链接。
     */
    /** 账单说明：去空白，空串按 null 存，别在库里留一堆空字符串 */
    private String normalizeBillRemark(String remark) {
        if (remark == null) {
            return null;
        }
        String value = remark.trim();
        return value.isEmpty() ? null : value;
    }

    private String checkBillPath(String proof) {
        String value = proof == null ? "" : proof.trim();
        if (value.isEmpty()) {
            throw new BizException("账单照片地址不合法");
        }
        List<String> paths = new ArrayList<>();
        for (String part : value.split(",")) {
            String path = part.trim();
            if (path.isEmpty()) {
                continue;
            }
            if (!path.startsWith("/uploads/")) {
                throw new BizException("账单照片地址不合法");
            }
            paths.add(path);
        }
        if (paths.isEmpty()) {
            throw new BizException("账单照片地址不合法");
        }
        if (paths.size() > BILL_MAX_PHOTOS) {
            throw new BizException("账单照片最多 " + BILL_MAX_PHOTOS + " 张");
        }
        return String.join(",", paths);
    }

    @Transactional
    public AppointmentVO adminUpdate(Long id, AppointmentUpdateRequest request) {
        Appointment appointment = requireAppointment(id);
        if (request.workerId() != null && !request.workerId().equals(appointment.getWorkerId())) {
            User worker = requireBookableWorker(request.workerId());
            appointment.setWorkerId(worker.getId());
        }
        if (request.appointDate() != null && !request.appointDate().equals(appointment.getAppointDate())) {
            checkBookableDate(request.appointDate());
            appointment.setAppointDate(request.appointDate());
        }
        if (StringUtils.hasText(request.appointTime())) {
            appointment.setAppointTime(request.appointTime().trim());
        }
        if (request.workerId() != null || request.appointDate() != null || StringUtils.hasText(request.appointTime())) {
            blockSlotService.assertBookable(appointment.getWorkerId(), appointment.getAppointDate(), appointment.getAppointTime(), appointment.getId());
        }
        if (request.itemId() != null) {
            ServiceItem item = resolveItem(request.itemId(), request.itemRemark());
            appointment.setItemId(item == null ? null : item.getId());
            appointment.setItemRemark(trimToNull(request.itemRemark()));
        } else if (request.itemRemark() != null) {
            appointment.setItemRemark(trimToNull(request.itemRemark()));
        }
        if (StringUtils.hasText(request.status())) {
            AppointmentStatus target = parseStatus(request.status());
            LocalDateTime now = LocalDateTime.now();
            if (target != appointment.getStatus()) {
                switch (target) {
                    case PENDING -> appointment.setReviewTime(appointment.getReviewTime() == null ? now : appointment.getReviewTime());
                    case COMPLETED -> appointment.setCompleteTime(appointment.getCompleteTime() == null ? now : appointment.getCompleteTime());
                    case REJECTED -> appointment.setRejectTime(appointment.getRejectTime() == null ? now : appointment.getRejectTime());
                    case CANCELLED -> appointment.setCancelTime(appointment.getCancelTime() == null ? now : appointment.getCancelTime());
                    default -> {
                    }
                }
            }
            appointment.setStatus(target);
        }
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    @Transactional
    public AppointmentVO adminCancel(Long id) {
        Appointment appointment = requireAppointment(id);
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancelTime(LocalDateTime.now());
        appointmentRepository.save(appointment);
        return toVOs(List.of(appointment)).get(0);
    }

    /* ==================== 校验与工具方法 ==================== */

    private User requireBookableWorker(Long workerId) {
        User worker = userRepository.findById(workerId)
                .orElseThrow(() -> BizException.notFound("师傅不存在"));
        if (worker.getRole() != Role.WORKER) {
            throw new BizException("所选账号不是师傅");
        }
        if (worker.getStatus() != UserStatus.ACTIVE) {
            throw new BizException("该师傅已被禁用，无法预约");
        }
        return worker;
    }

    private void checkBookableDate(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.isBefore(today)) {
            throw new BizException("不能预约过去的日期");
        }
        if (date.isAfter(today.plusDays(CatalogService.BOOKABLE_DAYS - 1))) {
            throw new BizException("只能预约两周内的日期（今天起 " + CatalogService.BOOKABLE_DAYS + " 天）");
        }
    }

    private ServiceItem resolveItem(Long itemId, String itemRemark) {
        if (itemId == null) {
            return null;
        }
        ServiceItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> BizException.notFound("服务项目不存在"));
        if (item.getStatus() != ItemStatus.ACTIVE) {
            throw new BizException("该服务项目已停用");
        }
        if (item.isBuiltin() && !StringUtils.hasText(itemRemark)) {
            throw new BizException("选择「其他」项目时必须填写项目备注");
        }
        return item;
    }

    private AppointmentStatus parseStatus(String status) {
        if (isReviewFilter(status)) {
            return AppointmentStatus.PENDING;
        }
        try {
            return AppointmentStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException("非法的预约状态：" + status);
        }
    }

    private Appointment requireAppointment(Long id) {
        return appointmentRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("预约不存在"));
    }

    private Specification<Appointment> workerSpec(Long workerId, LocalDate date, AppointmentStatus status, Boolean reviewOnly) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workerId"), workerId));
            if (date != null) {
                predicates.add(cb.equal(root.get("appointDate"), date));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (Boolean.TRUE.equals(reviewOnly)) {
                predicates.add(cb.isTrue(root.get("needReview")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Specification<Appointment> userSpec(Long userId, AppointmentStatus status, boolean reviewOnly) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("userId"), userId));
            predicates.add(cb.equal(root.get("status"), status));
            if (reviewOnly) {
                predicates.add(cb.isTrue(root.get("needReview")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /** 「待审核」不再是一个状态值：status=review 只作查询别名，等于待服务 + need_review=1 */
    private boolean isReviewFilter(String status) {
        return status != null && "review".equalsIgnoreCase(status.trim());
    }

    private Pageable pageable(int page, int size, Sort sort) {
        int safePage = Math.max(page, 1) - 1;
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageRequest.of(safePage, safeSize, sort);
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 批量补齐用户 / 师傅 / 项目名称，避免 N+1 查询。
     */
    public List<AppointmentVO> toVOs(Collection<Appointment> appointments) {
        if (appointments.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = new HashSet<>();
        for (Appointment appointment : appointments) {
            if (appointment.getUserId() != null) {
                userIds.add(appointment.getUserId());
            }
            userIds.add(appointment.getWorkerId());
        }
        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Set<Long> itemIds = appointments.stream().map(Appointment::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ServiceItem> items = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(ServiceItem::getId, Function.identity()));

        return appointments.stream().map(appointment -> {
            User customer = appointment.getUserId() == null ? null : users.get(appointment.getUserId());
            User worker = users.get(appointment.getWorkerId());
            ServiceItem item = appointment.getItemId() == null ? null : items.get(appointment.getItemId());
            return AppointmentVO.builder()
                    .id(appointment.getId())
                    .userId(appointment.getUserId())
                    .userName(customer != null ? customer.getNickname() : appointment.getContactName())
                    .userPhone(customer != null ? customer.getPhone() : appointment.getContactPhone())
                    .userAvatar(customer == null ? null : customer.getAvatar())
                    .workerId(appointment.getWorkerId())
                    .workerName(worker == null ? null : worker.getNickname())
                    .workerAvatar(worker == null ? null : worker.getAvatar())
                    .workerPhone(worker == null ? null : worker.getPhone())
                    .workerExpertiseField(worker == null ? null : worker.getExpertiseField())
                    .appointDate(appointment.getAppointDate())
                    .appointTime(appointment.getAppointTime())
                    .itemId(appointment.getItemId())
                    .itemName(item == null ? null : item.getItemName())
                    .itemPrice(item == null || item.getPrice() == null ? null
                            : item.getPrice().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .itemRemark(appointment.getItemRemark())
                    .status(appointment.getStatus().code())
                    .statusText(appointment.getStatus().text())
                    .billProof(appointment.getBillProof())
                    .billProofs(splitBillProofs(appointment.getBillProof()))
                    .needBill(needBill(appointment))
                    .billUploadTime(appointment.getBillUploadTime())
                    .billRemark(appointment.getBillRemark())
                    .billAmount(appointment.getBillAmount() == null ? null
                            : appointment.getBillAmount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .needReview(appointment.isNeedReview())
                    .contactName(appointment.getContactName())
                    .contactPhone(appointment.getContactPhone())
                    .remark(appointment.getRemark())
                    .rejectReason(appointment.getRejectReason())
                    .cancelReason(appointment.getCancelReason())
                    .reviewTime(appointment.getReviewTime())
                    .rejectTime(appointment.getRejectTime())
                    .cancelTime(appointment.getCancelTime())
                    .completeTime(appointment.getCompleteTime())
                    .createTime(appointment.getCreateTime())
                    .updateTime(appointment.getUpdateTime())
                    .build();
        }).toList();
    }

    /** 已完成但没账单照片 = 待上传账单（只有师傅端的待处理单用这个标记，顾客看到的还是已完成） */

    private boolean needBill(Appointment appointment) {
        return BILL_PENDING.equals(appointment.getBillState());
    }

    private List<String> splitBillProofs(String billProof) {
        if (!StringUtils.hasText(billProof)) {
            return List.of();
        }
        return Arrays.stream(billProof.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
    }
}
