package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.entity.User;
import com.example.appointment.repository.UserRepository;
import com.example.appointment.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Base64;
import java.util.Map;

/**
 * 头像内联接口：把头像读成 data URI 返回。
 *
 * <p>真机调试时小程序走的是局域网 http 地址，image 直接加载 http 图片在部分机型上会被拦，
 * 前端的 binderror 兜底调用这里，把图片转成 base64 直接渲染，不依赖图片域名与协议。</p>
 *
 * <p>读哪儿由 {@link StorageService} 决定：本地磁盘还是腾讯云 COS，这里不用管。</p>
 */
@RestController
@RequestMapping("/api/avatar")
@RequiredArgsConstructor
public class AvatarInlineController {

    /** 只内联小图，避免把几十 MB 的图塞进 JSON */
    private static final long MAX_INLINE_BYTES = 512 * 1024L;

    private final UserRepository userRepository;
    private final StorageService storage;

    @GetMapping("/{userId}")
    public ApiResponse<Map<String, String>> inline(@PathVariable Long userId) {
        User user = userRepository.findById(userId).orElse(null);
        if (user == null || !StringUtils.hasText(user.getAvatar())) {
            return ApiResponse.ok(Map.of());
        }
        String avatar = user.getAvatar().trim();
        // 微信头像等外链直接交给前端，不在这里下载
        if (!avatar.startsWith(StorageService.URL_PREFIX)) {
            return ApiResponse.ok(Map.of());
        }
        byte[] data = storage.read(avatar, MAX_INLINE_BYTES);
        if (data == null || data.length == 0) {
            return ApiResponse.ok(Map.of());
        }
        String inline = "data:" + StorageService.mimeOf(avatar) + ";base64," + Base64.getEncoder().encodeToString(data);
        return ApiResponse.ok(Map.of("data", inline));
    }
}
