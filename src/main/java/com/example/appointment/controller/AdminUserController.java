package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.PageResult;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.StatusUpdateRequest;
import com.example.appointment.dto.UserVO;
import com.example.appointment.service.AdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员端：用户管理。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final AdminService adminService;

    @GetMapping
    public ApiResponse<PageResult<UserVO>> list(@RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.listUsers(keyword, page, size));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<UserVO> updateStatus(@PathVariable Long id,
                                            @Valid @RequestBody StatusUpdateRequest request) {
        return ApiResponse.ok(adminService.updateUserStatus(id, request.status()));
    }

    @GetMapping("/{id}/appointments")
    public ApiResponse<List<AppointmentVO>> appointments(@PathVariable Long id) {
        return ApiResponse.ok(adminService.listAppointmentsOfUser(id));
    }
}