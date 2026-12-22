package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 师傅扫码绑定：用绑定码把当前微信的 openid 写到后台预建的师傅记录上。
 * <p>
 * code / openId 与登录接口一致：正式环境传 wx.login 的 code，本地 mock 环境直接传 openId。
 */
public record WorkerBindRequest(
        @NotBlank(message = "缺少绑定码") String bindCode,
        String code,
        String openId
) {
}
