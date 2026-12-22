package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.PageResult;
import com.example.appointment.dto.AppointmentCreateRequest;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.ArticleVO;
import com.example.appointment.dto.CalendarVO;
import com.example.appointment.dto.SlotVO;
import com.example.appointment.dto.WorkerVO;
import com.example.appointment.dto.ItemVO;
import com.example.appointment.security.SecurityUtils;
import com.example.appointment.service.AppointmentService;
import com.example.appointment.service.ArticleService;
import com.example.appointment.service.BlockSlotService;
import com.example.appointment.service.CatalogService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 普通用户端接口。
 */
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER')")
public class UserController {

    private final AppointmentService appointmentService;
    private final CatalogService catalogService;
    private final ArticleService articleService;
    private final BlockSlotService blockSlotService;

    /**
     * 首页内容：只返回启用中的公众号文章 / 视频号视频（临时测试功能）。
     */
    @GetMapping("/articles")
    public ApiResponse<List<ArticleVO>> articles() {
        return ApiResponse.ok(articleService.listEnabled());
    }

    @GetMapping("/workers")
    public ApiResponse<List<WorkerVO>> workers() {
        return ApiResponse.ok(catalogService.activeWorkers());
    }

    @GetMapping("/items")
    public ApiResponse<List<ItemVO>> items() {
        return ApiResponse.ok(ItemVO.from(catalogService.activeItems()));
    }

    @GetMapping("/calendar")
    public ApiResponse<CalendarVO> calendar() {
        return ApiResponse.ok(catalogService.calendar());
    }

    /**
     * 某师傅某天每个时段的可约状态：可约 / 师傅不可约 / 已被预约 / 已过时间。
     */
    @GetMapping("/slots")
    public ApiResponse<List<SlotVO>> slots(@RequestParam Long workerId,
                                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(blockSlotService.availability(workerId, date));
    }

    @PostMapping("/appointments")
    public ApiResponse<AppointmentVO> create(@Valid @RequestBody AppointmentCreateRequest request) {
        return ApiResponse.ok(appointmentService.createByUser(SecurityUtils.currentUserId(), request));
    }

    @GetMapping("/appointments")
    public ApiResponse<PageResult<AppointmentVO>> list(@RequestParam(required = false) String status,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(appointmentService.listForUser(SecurityUtils.currentUserId(), status, page, size));
    }

    @GetMapping("/appointments/{id}")
    public ApiResponse<AppointmentVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(appointmentService.detail(id, SecurityUtils.current()));
    }

    @PostMapping("/appointments/{id}/cancel")
    public ApiResponse<AppointmentVO> cancel(@PathVariable Long id) {
        return ApiResponse.ok(appointmentService.cancelByUser(id, SecurityUtils.currentUserId()));
    }
}