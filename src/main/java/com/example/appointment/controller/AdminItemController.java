package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.dto.ItemRequest;
import com.example.appointment.dto.StatusUpdateRequest;
import com.example.appointment.dto.ItemVO;
import com.example.appointment.service.AdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员端：服务项目字典管理。
 */
@RestController
@RequestMapping("/api/admin/items")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminItemController {

    private final AdminService adminService;

    @GetMapping
    public ApiResponse<List<ItemVO>> list() {
        return ApiResponse.ok(ItemVO.from(adminService.listItems()));
    }

    @PostMapping
    public ApiResponse<ItemVO> create(@Valid @RequestBody ItemRequest request) {
        return ApiResponse.ok(ItemVO.from(adminService.createItem(request)));
    }

    @PutMapping("/{id}")
    public ApiResponse<ItemVO> update(@PathVariable Long id, @Valid @RequestBody ItemRequest request) {
        return ApiResponse.ok(ItemVO.from(adminService.updateItem(id, request)));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<ItemVO> updateStatus(@PathVariable Long id,
                                            @Valid @RequestBody StatusUpdateRequest request) {
        return ApiResponse.ok(ItemVO.from(adminService.updateItemStatus(id, request.status())));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        adminService.deleteItem(id);
        return ApiResponse.ok();
    }
}