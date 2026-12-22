package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.PageResult;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.dto.QuotaGrantBatchRequest;
import com.example.appointment.dto.QuotaGrantRequest;
import com.example.appointment.dto.CustomerQuotaBriefVO;
import com.example.appointment.dto.QuotaLogVO;
import com.example.appointment.dto.QuotaProofRequest;
import com.example.appointment.dto.QuotaVO;
import com.example.appointment.dto.WorkerDeductVO;
import com.example.appointment.security.SecurityUtils;
import com.example.appointment.service.QuotaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * 师傅端计次卡：查顾客剩余次数、充次数、看流水。
 */
@RestController
@RequestMapping("/api/worker/quotas")
@RequiredArgsConstructor
@PreAuthorize("hasRole('WORKER')")
public class WorkerQuotaController {

    private final QuotaService quotaService;

    /** 可办计次卡的项目（「其他」这种通用项目不在里面） */
    @GetMapping("/items")
    public ApiResponse<List<ServiceItem>> grantableItems() {
        return ApiResponse.ok(quotaService.grantableItems());
    }

    /** 某顾客各项目剩余次数 */
    @GetMapping("/users/{userId}")
    public ApiResponse<List<QuotaVO>> quotas(@PathVariable Long userId) {
        return ApiResponse.ok(quotaService.quotasOf(userId));
    }

    /**
     * 一批顾客的计次余额摘要（选人页每行显示「某项目还剩几次」）。
     * userIds 逗号分隔，最多 100 个，避免一次拉太多。
     */
    @GetMapping("/summary")
    public ApiResponse<List<CustomerQuotaBriefVO>> summary(@RequestParam String userIds) {
        List<Long> ids = Arrays.stream(userIds.split(","))
                .map(String::trim)
                .filter(text -> !text.isEmpty())
                .map(Long::valueOf)
                .distinct()
                .limit(100)
                .toList();
        return ApiResponse.ok(quotaService.summariesOf(ids));
    }

    /** 给顾客某个项目充次数，写一条充值流水 */
    @PostMapping("/grant")
    public ApiResponse<QuotaVO> grant(@Valid @RequestBody QuotaGrantRequest request) {
        return ApiResponse.ok(quotaService.grant(SecurityUtils.currentUserId(), request));
    }

    /** 一次充多个项目：备注、凭据整单共用，明细带各自的次数 */
    @PostMapping("/grant-batch")
    public ApiResponse<List<QuotaVO>> grantBatch(@Valid @RequestBody QuotaGrantBatchRequest request) {
        return ApiResponse.ok(quotaService.grantBatch(SecurityUtils.currentUserId(), request));
    }

    /** 顾客最近 50 条计次流水 */
    @GetMapping("/logs")
    public ApiResponse<List<QuotaLogVO>> logs(@RequestParam Long userId) {
        return ApiResponse.ok(quotaService.logsOf(userId));
    }

    /** 扣费服务：当前师傅名下全部扣次记录，可按顾客姓名 / 手机号 / 项目 / 备注搜 */
    @GetMapping("/deducts")
    public ApiResponse<PageResult<WorkerDeductVO>> deducts(@RequestParam(required = false) String keyword,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(quotaService.deductLogsOf(SecurityUtils.currentUserId(), keyword, page, size));
    }

    /** 充值当时没传凭据的，事后在这里补（可以一次补多张） */
    @PostMapping("/logs/{logId}/proof")
    public ApiResponse<QuotaLogVO> attachProof(@PathVariable Long logId,
                                               @Valid @RequestBody QuotaProofRequest request) {
        return ApiResponse.ok(quotaService.attachProof(logId, request.proofs()));
    }
}
