package com.example.appointment.dto;

import jakarta.validation.constraints.Size;

/**
 * 个人信息编辑：师傅角色下 avatar / expertiseField / expertiseIntro 由服务端做必填校验。
 * phone 只是联系号码（可空），gender 取微信性别 0/1/2。
 */
public record ProfileUpdateRequest(
        @Size(max = 32, message = "昵称最长 32 位") String nickname,
        @Size(max = 32, message = "姓名最长 32 字") String realName,
        String avatar,
        @Size(max = 20, message = "联系电话格式不正确") String phone,
        Integer gender,
        @Size(max = 50, message = "擅长领域最长 50 字") String expertiseField,
        @Size(max = 300, message = "擅长简介最长 300 字") String expertiseIntro
) {
}