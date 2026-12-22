package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 首次登录完善资料：openid 由登录票据携带，前端只提交资料。
 * 昵称、头像走微信官方「头像昵称填写能力」（button open-type="chooseAvatar" + input type="nickname"）。
 */
public record WxProfileRequest(
        @NotBlank(message = "登录票据不能为空") String ticket,
        @NotBlank(message = "请填写昵称") @Size(max = 32, message = "昵称最长 32 位") String nickname,
        @Size(max = 500, message = "头像地址过长") String avatar,
        Integer gender,
        @Size(max = 20, message = "手机号格式不正确") String phone
) {
}