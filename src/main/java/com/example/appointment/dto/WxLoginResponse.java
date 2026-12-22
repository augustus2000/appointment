package com.example.appointment.dto;

import java.util.List;

/**
 * 微信登录结果，三种形态：
 * 1) token 非空：唯一身份，直接登录成功；
 * 2) needProfile=true：openid 第一次出现，需要前端跳到完善资料页，带 profileTicket 调 /api/auth/wx-profile；
 * 3) ticket + identities：同一 openid 有多个身份，需要前端选择后调 /api/auth/wx-choose 换 token。
 */
public record WxLoginResponse(
        String token,
        UserVO user,
        String ticket,
        List<IdentityVO> identities,
        boolean needProfile,
        String profileTicket
) {
    public static WxLoginResponse loggedIn(String token, UserVO user) {
        return new WxLoginResponse(token, user, null, List.of(), false, null);
    }

    public static WxLoginResponse needChoose(String ticket, List<IdentityVO> identities) {
        return new WxLoginResponse(null, null, ticket, identities, false, null);
    }

    public static WxLoginResponse needProfile(String profileTicket) {
        return new WxLoginResponse(null, null, null, List.of(), true, profileTicket);
    }
}