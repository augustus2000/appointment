package com.example.appointment.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 师傅某天的不可约设置明细：已设不可约、已被预约、已过时间。
 * 已被预约的时段不允许再设为不可约，前端据此置灰。
 */
public record BlockDayDetailVO(LocalDate date, List<String> blocked, List<String> booked, List<String> passed) {
}