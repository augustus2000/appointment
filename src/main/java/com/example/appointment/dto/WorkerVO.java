package com.example.appointment.dto;

import com.example.appointment.entity.User;

/**
 * 师傅信息（对外展示用）。
 */
public record WorkerVO(
        Long id,
        String nickname,
        String avatar,
        String phone,
        String expertiseField,
        String expertiseIntro,
        String status,
        /** 是否已绑定微信（绑定后才有 openId） */
        boolean bound
) {

    public static WorkerVO from(User user) {
        return new WorkerVO(user.getId(), user.getNickname(), user.getAvatar(),
                user.getPhone(), user.getExpertiseField(), user.getExpertiseIntro(), user.getStatus().code(),
                user.getOpenId() != null && !user.getOpenId().isBlank());
    }
}