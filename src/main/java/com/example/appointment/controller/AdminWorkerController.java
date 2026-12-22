package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.BizException;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.StatusUpdateRequest;
import com.example.appointment.dto.WorkerBindVO;
import com.example.appointment.dto.WorkerRequest;
import com.example.appointment.dto.WorkerVO;
import com.example.appointment.service.AdminService;
import com.example.appointment.service.WeChatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import java.util.List;

/**
 * 管理员端：师傅（员工）管理。
 */
@RestController
@RequestMapping("/api/admin/workers")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminWorkerController {

    /** 邀请二维码打开的页面 */
    private static final String BIND_PAGE = "pages/bind-worker/bind-worker";

    private final AdminService adminService;
    private final WeChatService weChatService;

    @GetMapping
    public ApiResponse<List<WorkerVO>> list(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(adminService.listWorkers(keyword));
    }

    /** 新建师傅：先落「待绑定」记录，并返回 30 分钟有效的绑定码 */
    @PostMapping
    public ApiResponse<WorkerBindVO> create(@Valid @RequestBody WorkerRequest request) {
        return ApiResponse.ok(adminService.createWorker(request));
    }

    /** 重新生成绑定码（旧码立即作废） */
    @PostMapping("/{id}/bind-code")
    public ApiResponse<WorkerBindVO> refreshBindCode(@PathVariable Long id) {
        return ApiResponse.ok(adminService.refreshBindCode(id));
    }

    /** 小程序码（PNG）：师傅用微信「扫一扫」扫，直接打开绑定页并自动完成绑定 */
    @GetMapping(value = "/{id}/qrcode", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qrcode(@PathVariable Long id) {
        String bindCode = adminService.bindCodeOf(id);
        byte[] image = weChatService.miniProgramQrCode(bindCode, BIND_PAGE);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header("Cache-Control", "no-store")
                .body(image);
    }

    @PutMapping("/{id}")
    public ApiResponse<WorkerVO> update(@PathVariable Long id, @Valid @RequestBody WorkerRequest request) {
        return ApiResponse.ok(adminService.updateWorker(id, request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<WorkerVO> updateStatus(@PathVariable Long id,
                                              @Valid @RequestBody StatusUpdateRequest request) {
        return ApiResponse.ok(adminService.updateWorkerStatus(id, request.status()));
    }

    @GetMapping("/{id}/appointments")
    public ApiResponse<List<AppointmentVO>> appointments(@PathVariable Long id) {
        return ApiResponse.ok(adminService.listAppointmentsOfWorker(id));
    }
}