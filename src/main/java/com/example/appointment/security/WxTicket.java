package com.example.appointment.security;

import java.util.List;

/**
 * 微信登录的临时身份选择票据：短有效期，只允许在票据内的身份中二选一。
 */
public record WxTicket(String phone, List<Long> ids) {
}
