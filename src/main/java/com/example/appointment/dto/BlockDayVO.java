package com.example.appointment.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 某天已设置的不可约时段。
 */
public record BlockDayVO(LocalDate date, List<String> slots) {
}
