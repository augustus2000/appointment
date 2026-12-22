package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.dto.LoginResponse;
import com.example.appointment.dto.WorkerBindRequest;
import com.example.appointment.dto.WxChooseRequest;
import com.example.appointment.dto.WxLoginRequest;
import com.example.appointment.dto.WxLoginResponse;
import com.example.appointment.dto.WxProfileRequest;
import com.example.appointment.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公共接口：微信 openid 登录。系统不提供账号密码登录，也不依赖手机号。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 小程序唯一登录入口：wx.login 的 code 换 openid；首次登录返回 needProfile */
    @PostMapping("/wx-login")
    public ApiResponse<WxLoginResponse> wxLogin(@Valid @RequestBody WxLoginRequest request) {
        return ApiResponse.ok(authService.wxLogin(request));
    }

    /** 首次登录完善资料（昵称 / 头像 / 性别 / 可选手机号），创建顾客账号并下发 token */
    @PostMapping("/wx-profile")
    public ApiResponse<LoginResponse> completeProfile(@Valid @RequestBody WxProfileRequest request) {
        return ApiResponse.ok(authService.completeProfile(request));
    }

    /** 多身份选择：拿 ticket + 选中的身份换正式 token */
    @PostMapping("/wx-choose")
    public ApiResponse<LoginResponse> wxChoose(@Valid @RequestBody WxChooseRequest request) {
        return ApiResponse.ok(authService.wxChoose(request));
    }

    /** 师傅扫码绑定：用绑定码把当前微信 openid 写到后台预建的师傅记录上 */
    @PostMapping("/bind-worker")
    public ApiResponse<LoginResponse> bindWorker(@Valid @RequestBody WorkerBindRequest request) {
        return ApiResponse.ok(authService.bindWorker(request));
    }

    @GetMapping("/health")
    public ApiResponse<String> health() {
        return ApiResponse.ok("up");
    }
}