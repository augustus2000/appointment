package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.PageResult;
import com.example.appointment.dto.AppointmentUpdateRequest;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.security.SecurityUtils;
import com.example.appointment.service.AppointmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 管理员端：全量预约查询与调整。
 */
@RestController
@RequestMapping("/api/admin/appointments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminAppointmentController {

    private final AppointmentService appointmentService;

    @GetMapping
    public ApiResponse<PageResult<AppointmentVO>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long workerId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long itemId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(appointmentService.listForAdmin(date, workerId, userId, status, itemId, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<AppointmentVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(appointmentService.detail(id, SecurityUtils.current()));
    }

    @PutMapping("/{id}")
    public ApiResponse<AppointmentVO> update(@PathVariable Long id,
                                             @Valid @RequestBody AppointmentUpdateRequest request) {
        return ApiResponse.ok(appointmentService.adminUpdate(id, request));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<AppointmentVO> cancel(@PathVariable Long id) {
        return ApiResponse.ok(appointmentService.adminCancel(id));
    }
}