package com.example.appointment.dto;

import jakarta.validation.constraints.Size;

/**
 * 微信登录请求（openid 体系）。
 * code：wx.login() 换回的一次性 code（正式环境必填，只能使用一次）。
 * openId：仅后端开启 mock 模式时使用，本地联调可指定任意 openid 模拟不同微信用户。
 */
public record WxLoginRequest(
        String code,
        @Size(max = 128, message = "openid 过长") String openId
) {
}