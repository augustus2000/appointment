package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.PageResult;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.BlockDayDetailVO;
import com.example.appointment.dto.BlockDayVO;
import com.example.appointment.dto.BlockSlotRequest;
import com.example.appointment.dto.CalendarVO;
import com.example.appointment.dto.BillProofRequest;
import com.example.appointment.dto.CompleteAppointmentRequest;
import com.example.appointment.dto.PrintBillRequest;
import com.example.appointment.dto.QuotaDeduction;
import com.example.appointment.dto.SlotVO;
import com.example.appointment.dto.CustomerVO;
import com.example.appointment.dto.ProxyAppointmentRequest;
import com.example.appointment.dto.StatusUpdateRequest;
import com.example.appointment.dto.ItemVO;
import com.example.appointment.security.SecurityUtils;
import com.example.appointment.service.AppointmentService;
import com.example.appointment.service.BlockSlotService;
import com.example.appointment.service.CatalogService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 师傅端接口：我的预约、状态处理、代客预约、顾客搜索。
 */
@RestController
@RequestMapping("/api/worker")
@RequiredArgsConstructor
@PreAuthorize("hasRole('WORKER')")
public class WorkerController {

    private final AppointmentService appointmentService;
    private final CatalogService catalogService;
    private final BlockSlotService blockSlotService;

    @GetMapping("/items")
    public ApiResponse<List<ItemVO>> items() {
        return ApiResponse.ok(ItemVO.from(catalogService.activeItems()));
    }

    @GetMapping("/calendar")
    public ApiResponse<CalendarVO> calendar() {
        return ApiResponse.ok(catalogService.calendar());
    }

    /**
     * 自己在指定区间内已设置的不可约时段（按天聚合）。
     */
    @GetMapping("/block-slots")
    public ApiResponse<List<BlockDayVO>> blockSlots(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        LocalDate today = LocalDate.now();
        LocalDate from = start == null ? today : start;
        return ApiResponse.ok(blockSlotService.blocks(SecurityUtils.currentUserId(), from, end));
    }

    /**
     * 某天设置明细：已设不可约、已被预约、已过时间。
     */
    @GetMapping("/block-slots/day")
    public ApiResponse<BlockDayDetailVO> blockDay(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(blockSlotService.dayDetail(SecurityUtils.currentUserId(), date));
    }

    /**
     * 整体覆盖某天的不可约时段；传空数组即清空该天。
     */
    @PutMapping("/block-slots")
    public ApiResponse<BlockDayVO> saveBlockSlots(@Valid @RequestBody BlockSlotRequest request) {
        return ApiResponse.ok(blockSlotService.saveDay(SecurityUtils.currentUserId(), request));
    }

    /**
     * 自己某天各时段可约状态（代客预约用）。
     */
    @GetMapping("/slots")
    public ApiResponse<List<SlotVO>> slots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(blockSlotService.availability(SecurityUtils.currentUserId(), date));
    }

    @GetMapping("/appointments")
    public ApiResponse<PageResult<AppointmentVO>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(appointmentService.listForWorker(SecurityUtils.currentUserId(), date, status, page, size));
    }

    @GetMapping("/appointments/{id}")
    public ApiResponse<AppointmentVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(appointmentService.detail(id, SecurityUtils.current()));
    }

    @PatchMapping("/appointments/{id}/status")
    public ApiResponse<AppointmentVO> updateStatus(@PathVariable Long id,
                                                   @Valid @RequestBody StatusUpdateRequest request) {
        return ApiResponse.ok(appointmentService.updateStatusByWorker(id, SecurityUtils.currentUserId(), request.status(), request.rejectReason()));
    }

    /**
     * 点「结账」：可选同时扣多个项目的次数（deductions 为空即纯结账），
     * 账单照片 billProof 可传可不传，不传就挂「待上传账单」。
     */
    @PostMapping("/appointments/{id}/complete")
    public ApiResponse<AppointmentVO> complete(@PathVariable Long id,
                                               @RequestBody(required = false) @Valid CompleteAppointmentRequest request) {
        List<QuotaDeduction> deductions = request == null ? List.of() : request.deductions();
        String remark = request == null ? null : request.remark();
        String billProof = request == null ? null : request.billProof();
        String billRemark = request == null ? null : request.billRemark();
        String mode = request == null ? null : request.mode();
        return ApiResponse.ok(appointmentService.completeByWorker(
                id, SecurityUtils.currentUserId(), deductions, remark, billProof, billRemark, mode));
    }

    /**
     * 点「打印账单」：不结账，按页面当前明细生成小票推给在线的打印客户端。
     * 返回 online = 当前在线的客户端台数，0 表示没人在线（任务会挂着等它上线补打）。
     */
    @PostMapping("/appointments/{id}/print")
    public ApiResponse<Map<String, Object>> printBill(@PathVariable Long id,
                                                     @RequestBody(required = false) @Valid PrintBillRequest request) {
        List<QuotaDeduction> deductions = request == null || request.deductions() == null
                ? List.of() : request.deductions();
        String remark = request == null ? null : request.remark();
        String mode = request == null ? null : request.mode();
        return ApiResponse.ok(appointmentService.printBill(
                id, SecurityUtils.currentUserId(), deductions, remark, mode));
    }

    /** 待上传账单：已完成但没传账单照片的单（tab「待处理单」用） */
    @GetMapping("/appointments/bills")
    public ApiResponse<List<AppointmentVO>> bills() {
        return ApiResponse.ok(appointmentService.billsToUpload(SecurityUtils.currentUserId()));
    }

    /** 事后补账单照片 */
    @PostMapping("/appointments/{id}/bill")
    public ApiResponse<AppointmentVO> attachBill(@PathVariable Long id,
                                                 @Valid @RequestBody BillProofRequest request) {
        return ApiResponse.ok(appointmentService.attachBillProof(
                id, SecurityUtils.currentUserId(), request.proof(), request.remark()));
    }

    @GetMapping("/customers")
    public ApiResponse<List<CustomerVO>> customers(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(catalogService.searchCustomers(keyword));
    }

    @PostMapping("/appointments")
    public ApiResponse<AppointmentVO> createForCustomer(@Valid @RequestBody ProxyAppointmentRequest request) {
        return ApiResponse.ok(appointmentService.createByWorker(SecurityUtils.currentUserId(), request));
    }
}