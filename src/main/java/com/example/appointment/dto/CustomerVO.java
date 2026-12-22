package com.example.appointment.dto;

import com.example.appointment.entity.User;

/**
 * 师傅代客预约时，顾客搜索结果。
 */
public record CustomerVO(Long id, String nickname, String realName, String phone, String avatar) {

    public static CustomerVO from(User user) {
        return new CustomerVO(user.getId(), user.getNickname(), user.getRealName(),
                user.getPhone(), user.getAvatar());
    }
}