package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 多身份时选择一个身份登录。
 */
public record WxChooseRequest(
        @NotBlank(message = "登录票据不能为空") String ticket,
        @NotNull(message = "请选择身份") Long userId
) {
}
