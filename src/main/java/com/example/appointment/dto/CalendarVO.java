package com.example.appointment.dto;

/**
 * 预约日历范围：今天与最远可约日期。
 */
public record CalendarVO(String today, String maxDate) {
}
