package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.service.BillTemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员端：账单打印模板。
 *
 * 改模板 = 改这里存的一段 HTML，客户端不用重新打包、不用重装。
 * 改完先看 /api/print/template/preview?key=<打印密钥>（浏览器能直接打开），
 * 对版式满意了再推一张测试单到纸上确认。
 */
@RestController
@RequestMapping("/api/admin/print/template")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminPrintTemplateController {

    private final BillTemplateService templateService;

    /** 当前生效的模板全文 + 版本信息，直接拿去编辑 */
    @GetMapping
    public ApiResponse<Map<String, Object>> current() {
        return ApiResponse.ok(body(templateService.active()));
    }

    /** 保存为新版本：code 不变、version 自动 +1，旧版本留在库里可回滚 */
    @PutMapping
    public ApiResponse<Map<String, Object>> save(@RequestBody SaveTemplateRequest request) {
        BillTemplateService.Snapshot snapshot = templateService.save(
                request == null ? null : request.name(),
                request == null ? null : request.html(),
                request == null ? null : request.minClientVersion());
        return ApiResponse.ok(body(snapshot));
    }

    /** 恢复内置模板（同样作为新版本保存，历史不丢） */
    @PostMapping("/reset")
    public ApiResponse<Map<String, Object>> reset() {
        return ApiResponse.ok(body(templateService.reset()));
    }

    /** 版本历史，只回元信息不回全文，避免一次传几十 KB */
    @GetMapping("/history")
    public ApiResponse<List<Map<String, Object>>> history() {
        return ApiResponse.ok(templateService.history().stream().map(s -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("version", s.version());
            item.put("name", s.name());
            item.put("minClientVersion", s.minClientVersion());
            item.put("updatedAt", s.updatedAt());
            return item;
        }).toList());
    }

    private Map<String, Object> body(BillTemplateService.Snapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", BillTemplateService.CODE);
        data.put("version", snapshot.version());
        data.put("name", snapshot.name());
        data.put("minClientVersion", snapshot.minClientVersion());
        data.put("updatedAt", snapshot.updatedAt());
        data.put("html", snapshot.html());
        return data;
    }

    public record SaveTemplateRequest(String name, String html, String minClientVersion) {
    }
}
