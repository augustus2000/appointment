package com.example.appointment.service;

import com.example.appointment.domain.ItemStatus;
import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.dto.CalendarVO;
import com.example.appointment.dto.CustomerVO;
import com.example.appointment.dto.WorkerVO;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.List;

/**
 * 预约前置数据：可约师傅、可选项目、可约日期范围。
 */
@Service
@RequiredArgsConstructor
public class CatalogService {

    /** 可预约窗口：今天起 14 天（含今天），即最远可约 today + 13 */
    public static final int BOOKABLE_DAYS = 14;

    private final ServiceItemRepository itemRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<ServiceItem> activeItems() {
        return itemRepository.findByStatusOrderByBuiltinAscIdAsc(ItemStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<WorkerVO> activeWorkers() {
        return userRepository.findByRoleAndStatusOrderByIdAsc(Role.WORKER, UserStatus.ACTIVE)
                .stream().map(WorkerVO::from).toList();
    }

    @Transactional(readOnly = true)
    public CalendarVO calendar() {
        LocalDate today = LocalDate.now();
        LocalDate maxDate = today.plusDays(BOOKABLE_DAYS - 1);
        return new CalendarVO(today.toString(), maxDate.toString());
    }

    /**
     * 师傅代客预约：按昵称 / 手机号 / 账号模糊搜顾客。
     */
    @Transactional(readOnly = true)
    public List<CustomerVO> searchCustomers(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return List.of();
        }
        return userRepository.searchActive(Role.USER, keyword.trim()).stream()
                .limit(20).map(CustomerVO::from).toList();
    }
}