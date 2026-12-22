package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import com.example.appointment.domain.Role;
import com.example.appointment.entity.User;
import com.example.appointment.repository.UserRepository;
import com.example.appointment.security.JwtService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Web 管理端的入口：口令换 ADMIN token。
 *
 * 小程序那边管理员是靠微信登录 + 库里 role=ADMIN 拿到的 token，浏览器里没有微信环境，
 * 所以这里单开一个「口令登录」：口令配在 app.admin.web-password（默认值请上线前改掉），
 * 换出来的 token 和微信登录拿到的完全一样，后续所有 /api/admin/** 都走同一套鉴权。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AdminAuthController {

    private final AppProperties properties;
    private final UserRepository userRepository;
    private final JwtService jwtService;

    @Data
    public static class LoginRequest {
        private String password;
    }

    @PostMapping("/admin-login")
    public ApiResponse<Map<String, Object>> login(@RequestBody LoginRequest request) {
        String expect = properties.getAdmin().getWebPassword();
        String got = request == null ? null : request.getPassword();
        if (expect == null || expect.isBlank() || got == null || !expect.equals(got.trim())) {
            throw new BizException(401, "管理口令不正确");
        }
        Long adminId = properties.getAdmin().getUserId();
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> BizException.of("找不到管理员账号，检查 app.admin.user-id"));
        if (admin.getRole() != Role.ADMIN) {
            throw BizException.of("app.admin.user-id 指向的账号不是管理员");
        }
        String token = jwtService.generate(admin.getId(), admin.getOpenId(), admin.getRole());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("token", token);
        data.put("userId", admin.getId());
        data.put("name", admin.getNickname() == null ? "管理员" : admin.getNickname());
        data.put("role", admin.getRole().name());
        return ApiResponse.ok(data);
    }
}
