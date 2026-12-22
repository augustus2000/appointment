package com.example.appointment.dto;

/**
 * 同一手机号下的可选身份，用于登录时让用户选择。
 */
public record IdentityVO(Long id, String role, String roleText, String name, String sub) {
}
