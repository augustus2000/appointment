package com.example.appointment.dto;

import com.example.appointment.entity.User;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/**
 * 用户信息（不含密码，系统已无密码）。openid 只在后端登录环节使用，不向前端下发。
 */
public record UserVO(
        Long id,
        String role,
        String status,
        String nickname,
        String avatar,
        String realName,
        Integer gender,
        String expertiseField,
        String expertiseIntro,
        String phone,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createTime
) {

    public static UserVO from(User user) {
        return new UserVO(user.getId(), user.getRole().code(), user.getStatus().code(),
                user.getNickname(), user.getAvatar(),
                user.getRealName(), user.getGender(),
                user.getExpertiseField(), user.getExpertiseIntro(),
                user.getPhone(), user.getCreateTime());
    }
}