package com.example.appointment.security;

import com.example.appointment.domain.Role;

/**
 * 登录态用户信息，作为 Spring Security 的 principal。
 * 系统只有微信 openid 登录，openId 即身份标识；phone 只是联系号码，可能为空。
 */
public record LoginUser(Long id, String openId, String phone, Role role, String nickname, String avatar) {
}