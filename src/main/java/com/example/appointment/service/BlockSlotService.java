package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.domain.AppointmentStatus;
import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.dto.BlockDayDetailVO;
import com.example.appointment.dto.BlockDayVO;
import com.example.appointment.dto.BlockSlotRequest;
import com.example.appointment.dto.SlotVO;
import com.example.appointment.entity.Appointment;
import com.example.appointment.entity.User;
import com.example.appointment.entity.WorkerBlockSlot;
import com.example.appointment.repository.AppointmentRepository;
import com.example.appointment.repository.UserRepository;
import com.example.appointment.repository.WorkerBlockSlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 师傅不可约时段：维护与可约状态计算。
 */
@Service
@RequiredArgsConstructor
public class BlockSlotService {

    /** 全站统一时段，30 分钟一格，08:00 开始、19:30 开场（20:00 之后不再排）。 */
    public static final List<String> SLOTS = List.of(
            "08:00-08:30", "08:30-09:00",
            "09:00-09:30", "09:30-10:00",
            "10:00-10:30", "10:30-11:00",
            "11:00-11:30", "11:30-12:00",
            "13:00-13:30", "13:30-14:00",
            "14:00-14:30", "14:30-15:00",
            "15:00-15:30", "15:30-16:00",
            "16:00-16:30", "16:30-17:00",
            "17:00-17:30", "17:30-18:00",
            "18:00-18:30", "18:30-19:00",
            "19:00-19:30", "19:30-20:00"
    );

    /** 老数据兼容：以前是 1 小时一格，历史预约存的是这些值，改单时不能判成非法时段。 */
    private static final List<String> LEGACY_SLOTS = List.of(
            "08:00-09:00", "09:00-10:00", "10:00-11:00", "11:00-12:00",
            "13:00-14:00", "14:00-15:00", "15:00-16:00", "16:00-17:00",
            "17:00-18:00", "18:00-19:00", "19:00-20:00", "20:00-21:00"
    );

    /** 核心可约时段：09:00-17:00 之间开始的时段直接受理 */
    private static final LocalTime CORE_START = LocalTime.of(9, 0);
    private static final LocalTime CORE_END = LocalTime.of(17, 0);

    /** 锁时段的状态：待服务（含等审核的）和已完成都算 */
    private static final List<AppointmentStatus> OCCUPYING = List.of(
            AppointmentStatus.PENDING, AppointmentStatus.COMPLETED);

    /** 设置不可约时只看「待服务」：待审核、已完成、已驳回、已取消都不锁时段 */
    private static final List<AppointmentStatus> BLOCKING = List.of(AppointmentStatus.PENDING);

    private final WorkerBlockSlotRepository blockSlotRepository;
    private final AppointmentRepository appointmentRepository;
    private final UserRepository userRepository;

    /* ==================== 师傅端维护 ==================== */

    @Transactional(readOnly = true)
    public List<BlockDayVO> blocks(Long workerId, LocalDate start, LocalDate end) {
        List<WorkerBlockSlot> rows = end == null
                ? blockSlotRepository.findByWorkerIdAndBlockDateGreaterThanEqualOrderByBlockDateAscTimeSlotAsc(workerId, start)
                : blockSlotRepository.findByWorkerIdAndBlockDateBetweenOrderByBlockDateAscTimeSlotAsc(workerId, start, end);
        Map<LocalDate, List<String>> grouped = rows.stream()
                .collect(Collectors.groupingBy(WorkerBlockSlot::getBlockDate,
                        Collectors.mapping(WorkerBlockSlot::getTimeSlot, Collectors.toList())));
        return grouped.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new BlockDayVO(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * 某天的设置明细：已有预约的时段会被锁住，不允许设为不可约。
     * 所有查询都带 workerId，师傅之间互不影响。
     */
    @Transactional(readOnly = true)
    public BlockDayDetailVO dayDetail(Long workerId, LocalDate date) {
        requireWorker(workerId);
        if (date.isBefore(LocalDate.now())) {
            throw new BizException("不能查看过去的日期");
        }
        Set<String> blocked = blockSlotRepository
                .findByWorkerIdAndBlockDateOrderByTimeSlotAsc(workerId, date)
                .stream().map(WorkerBlockSlot::getTimeSlot).collect(Collectors.toCollection(TreeSet::new));
        List<String> booked = appointmentsOn(workerId, date).stream().sorted().toList();
        List<String> passed = new ArrayList<>();
        if (date.equals(LocalDate.now())) {
            LocalTime now = LocalTime.now();
            for (String slot : SLOTS) {
                if (LocalTime.parse(slot.substring(0, 5)).isBefore(now)) {
                    passed.add(slot);
                }
            }
        }
        return new BlockDayDetailVO(date, new ArrayList<>(blocked), booked, passed);
    }

    /**
     * 整体覆盖某天的不可约时段；传空数组等于清空该天设置。
     */
    @Transactional
    public BlockDayVO saveDay(Long workerId, BlockSlotRequest request) {
        requireWorker(workerId);
        LocalDate date = request.date();
        if (date.isBefore(LocalDate.now())) {
            throw new BizException("不能设置过去的日期");
        }
        Set<String> slots = new TreeSet<>();
        if (request.slots() != null) {
            for (String slot : request.slots()) {
                if (!SLOTS.contains(slot)) {
                    throw new BizException("非法的时段：" + slot);
                }
                slots.add(slot);
            }
        }
        Set<String> booked = appointmentsOn(workerId, date);
        List<String> conflicts = slots.stream().filter(booked::contains).toList();
        if (!conflicts.isEmpty()) {
            throw new BizException("这些时段已有待服务预约，请先处理预约后再设为不可约："
                    + String.join("、", conflicts));
        }
        blockSlotRepository.deleteByWorkerIdAndBlockDate(workerId, date);
        List<WorkerBlockSlot> rows = new ArrayList<>();
        for (String slot : slots) {
            WorkerBlockSlot row = new WorkerBlockSlot();
            row.setWorkerId(workerId);
            row.setBlockDate(date);
            row.setTimeSlot(slot);
            rows.add(row);
        }
        if (!rows.isEmpty()) {
            blockSlotRepository.saveAll(rows);
        }
        return new BlockDayVO(date, new ArrayList<>(slots));
    }

    /* ==================== 时段展开 ==================== */

    /**
     * 把一条预约里的时段串展开成半小时档。
     * 单档 "09:00-09:30" 直接返回自己；连续多档合起来存的 "09:00-10:30" 展开成 3 档；
     * 老数据的一小时档 "09:00-10:00" 展开成 2 档。解析不出来返回空列表。
     */
    public static List<String> coverSlots(String appointTime) {
        String text = appointTime == null ? "" : appointTime.trim();
        if (text.isEmpty()) {
            return List.of();
        }
        if (SLOTS.contains(text)) {
            return List.of(text);
        }
        int dash = text.indexOf('-');
        if (dash <= 0 || dash >= text.length() - 1) {
            return LEGACY_SLOTS.contains(text) ? List.of(text) : List.of();
        }
        LocalTime start;
        LocalTime end;
        try {
            start = LocalTime.parse(text.substring(0, dash).trim());
            end = LocalTime.parse(text.substring(dash + 1).trim());
        } catch (RuntimeException ex) {
            return List.of();
        }
        if (!end.isAfter(start)) {
            return List.of();
        }
        List<String> covered = new ArrayList<>();
        for (String slot : SLOTS) {
            LocalTime slotStart = LocalTime.parse(slot.substring(0, 5));
            LocalTime slotEnd = LocalTime.parse(slot.substring(6, 11));
            if (!slotStart.isBefore(start) && !slotEnd.isAfter(end)) {
                covered.add(slot);
            }
        }
        return covered;
    }

    /**
     * 多个半小时档拼成一个时段串，如 ["09:00-09:30","09:30-10:00"] → "09:00-10:00"。
     * 调用前保证 slots 已经按时间排好且连续。
     */
    public static String mergeSlots(List<String> slots) {
        if (slots == null || slots.isEmpty()) {
            return "";
        }
        String first = slots.get(0);
        String last = slots.get(slots.size() - 1);
        return first.substring(0, 5) + "-" + last.substring(6, 11);
    }

    /** 校验一批半小时档：都得是合法档位、不能重复、按时间顺序必须连续不断。 */
    public static List<String> requireContiguous(List<String> slots) {
        if (slots == null || slots.isEmpty()) {
            throw new BizException("请选择预约时段");
        }
        List<String> sorted = new ArrayList<>(new LinkedHashSet<>(slots));
        sorted.sort(Comparator.comparingInt(slot -> {
            int index = SLOTS.indexOf(slot);
            if (index < 0) {
                throw new BizException("非法的预约时段：" + slot);
            }
            return index;
        }));
        for (int i = 1; i < sorted.size(); i++) {
            if (SLOTS.indexOf(sorted.get(i)) != SLOTS.indexOf(sorted.get(i - 1)) + 1) {
                throw new BizException("多个时段必须连续，中间不能断开");
            }
        }
        return sorted;
    }

    /* ==================== 时段属性 ==================== */

    /**
     * 非核心时段（08:00-09:00、17:00-21:00）需要师傅审核，其余直接进入待确认。
     */
    public static boolean requiresReview(String slot) {
        if (slot == null || slot.length() < 5) {
            return false;
        }
        LocalTime start = LocalTime.parse(slot.substring(0, 5));
        return start.isBefore(CORE_START) || !start.isBefore(CORE_END);
    }

    /* ==================== 可约状态 ==================== */

    /**
     * 某师傅某天的每个时段是否可约：被师傅设为不可约 / 已被预约 / 今天已过点。
     */
    @Transactional(readOnly = true)
    public List<SlotVO> availability(Long workerId, LocalDate date) {
        requireBookableWindow(date);
        Set<String> blocked = blockSlotRepository
                .findByWorkerIdAndBlockDateOrderByTimeSlotAsc(workerId, date)
                .stream().map(WorkerBlockSlot::getTimeSlot).collect(Collectors.toSet());
        Set<String> booked = appointmentRepository
                .findByWorkerIdAndAppointDateAndStatusIn(workerId, date, OCCUPYING)
                .stream().flatMap(row -> coverSlots(row.getAppointTime()).stream())
                .collect(Collectors.toSet());
        boolean today = date.equals(LocalDate.now());
        LocalTime now = LocalTime.now();

        List<SlotVO> result = new ArrayList<>();
        for (String slot : SLOTS) {
            if (today && LocalTime.parse(slot.substring(0, 5)).isBefore(now)) {
                result.add(new SlotVO(slot, false, "已过时间", requiresReview(slot)));
            } else if (blocked.contains(slot)) {
                result.add(new SlotVO(slot, false, "师傅不可约", requiresReview(slot)));
            } else if (booked.contains(slot)) {
                result.add(new SlotVO(slot, false, "已被预约", requiresReview(slot)));
            } else {
                result.add(new SlotVO(slot, true, null, requiresReview(slot)));
            }
        }
        return result;
    }

    /**
     * 提交预约前的硬校验。
     */
    @Transactional(readOnly = true)
    public void assertBookable(Long workerId, LocalDate date, String timeSlot) {
        assertBookable(workerId, date, timeSlot, null);
    }

    /**
     * 管理员改单时排除当前预约自身，避免把自己判成冲突。
     */
    @Transactional(readOnly = true)
    public void assertBookable(Long workerId, LocalDate date, String timeSlot, Long excludeAppointmentId) {
        String text = timeSlot == null ? "" : timeSlot.trim();
        // 连续多档合并的时段（如 09:00-10:30）按覆盖到的每个半小时档逐个校验
        List<String> covered = coverSlots(text);
        if (covered.isEmpty()) {
            throw new BizException("非法的预约时段：" + timeSlot);
        }
        if (!SLOTS.contains(text) && !LEGACY_SLOTS.contains(text)) {
            List<String> round = coverSlots(text);
            if (round.isEmpty() || !text.equals(mergeSlots(round))) {
                throw new BizException("非法的预约时段：" + timeSlot);
            }
        }
        if (date.equals(LocalDate.now())
                && LocalTime.parse(text.substring(0, 5)).isBefore(LocalTime.now())) {
            throw new BizException("该时段已经过了，请选择后面的时段");
        }
        Set<String> blocked = blockSlotRepository
                .findByWorkerIdAndBlockDateOrderByTimeSlotAsc(workerId, date)
                .stream().map(WorkerBlockSlot::getTimeSlot).collect(Collectors.toSet());
        for (String slot : covered) {
            if (blocked.contains(slot)) {
                throw new BizException("该时段师傅已设为不可约，请选择其他时段");
            }
        }
        Set<String> booked = appointmentRepository
                .findByWorkerIdAndAppointDateAndStatusIn(workerId, date, OCCUPYING)
                .stream()
                .filter(row -> excludeAppointmentId == null || !excludeAppointmentId.equals(row.getId()))
                .flatMap(row -> coverSlots(row.getAppointTime()).stream())
                .collect(Collectors.toSet());
        for (String slot : covered) {
            if (booked.contains(slot)) {
                throw new BizException("该时段已经被预约，请选择其他时段");
            }
        }
    }

    /**
     * 某师傅某天已有「待服务」预约的时段；其他状态不影响不可约设置。
     */
    private Set<String> appointmentsOn(Long workerId, LocalDate date) {
        return appointmentRepository
                .findByWorkerIdAndAppointDateAndStatusIn(workerId, date, BLOCKING)
                .stream().flatMap(row -> coverSlots(row.getAppointTime()).stream())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Transactional(readOnly = true)
    public Set<String> blockedSlots(Long workerId, LocalDate date) {
        return new LinkedHashSet<>(blockSlotRepository
                .findByWorkerIdAndBlockDateOrderByTimeSlotAsc(workerId, date)
                .stream().map(WorkerBlockSlot::getTimeSlot).toList());
    }

    private void requireBookableWindow(LocalDate date) {
        if (date.isBefore(LocalDate.now())) {
            throw new BizException("不能查询过去的日期");
        }
        if (date.isAfter(LocalDate.now().plusDays(CatalogService.BOOKABLE_DAYS - 1))) {
            throw new BizException("只能查询今天起 " + CatalogService.BOOKABLE_DAYS + " 天内的日期");
        }
    }

    private void requireWorker(Long workerId) {
        User worker = userRepository.findById(workerId)
                .orElseThrow(() -> BizException.notFound("师傅不存在"));
        if (worker.getRole() != Role.WORKER) {
            throw new BizException("当前账号不是师傅账号");
        }
        if (worker.getStatus() != UserStatus.ACTIVE) {
            throw new BizException("账号已被禁用，无法设置不可约时间");
        }
    }
}
