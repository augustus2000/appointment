package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.dto.ProfileUpdateRequest;
import com.example.appointment.dto.UserVO;
import com.example.appointment.security.SecurityUtils;
import com.example.appointment.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 所有登录角色可用：个人信息。
 */
@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class MeController {

    private final AuthService authService;

    @GetMapping
    public ApiResponse<UserVO> me() {
        return ApiResponse.ok(authService.me(SecurityUtils.currentUserId()));
    }

    @PutMapping
    public ApiResponse<UserVO> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        return ApiResponse.ok(authService.updateProfile(SecurityUtils.currentUserId(), request));
    }
}