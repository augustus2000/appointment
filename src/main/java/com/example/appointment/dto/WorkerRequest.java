package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 管理员新增 / 编辑师傅（不含 openid）。
 * <p>
 * 新建的师傅记录先落在「待绑定」状态，由后台弹出绑定二维码，师傅用微信扫码后
 * 才把 openid 写进这条记录，因此这里不需要填任何微信标识。
 */
public record WorkerRequest(
        @NotBlank(message = "请填写师傅姓名") @Size(max = 32, message = "姓名最长 32 位") String nickname,
        @NotBlank(message = "请上传师傅头像") String avatar,
        @Size(max = 20, message = "手机号格式不正确") String phone,
        @NotBlank(message = "请填写擅长领域") @Size(max = 50, message = "擅长领域最长 50 字") String expertiseField,
        @NotBlank(message = "请填写擅长简介") @Size(max = 300, message = "擅长简介最长 300 字") String expertiseIntro
) {
}
