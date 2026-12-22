package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.BizException;
import com.example.appointment.entity.BackupRecord;
import com.example.appointment.service.BackupService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 打印客户端的备份接口。
 *
 * <p>客户端没有管理员 token，走的是「备份下载密码」（后台里能改的那个），
 * 密码放请求头 X-Backup-Password，浏览器直接点链接时也可以走 ?password=。
 * 鉴权在接口里做，SecurityConfig 已经把 /api/print/** 放行给密钥体系。
 */
@RestController
@RequestMapping("/api/print/backup")
@RequiredArgsConstructor
public class PrintBackupController {

    private final BackupService backupService;

    /**
     * 验证密码拿清单。客户端「备份」页点「验证」走这个；
     * 验证通过后客户端才会去下载，密码本身存在本机（加密），启动时自动补下当天备份。
     */
    @PostMapping("/verify")
    public ApiResponse<Map<String, Object>> verify(@RequestHeader(value = "X-Backup-Password", required = false) String header,
                                                   @RequestBody(required = false) PasswordRequest request) {
        String password = header != null && !header.isBlank() ? header : (request == null ? null : request.password());
        check(password);
        return ApiResponse.ok(payload());
    }

    /** 不用密码只看清单？不行，一律要密码 */
    @GetMapping("/records")
    public ApiResponse<Map<String, Object>> records(@RequestHeader(value = "X-Backup-Password", required = false) String header,
                                                    @RequestParam(value = "password", required = false) String password) {
        check(header != null && !header.isBlank() ? header : password);
        return ApiResponse.ok(payload());
    }

    /** 下载某个备份文件 */
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Long id,
                                             @RequestHeader(value = "X-Backup-Password", required = false) String header,
                                             @RequestParam(value = "password", required = false) String password) {
        check(header != null && !header.isBlank() ? header : password);
        BackupRecord record = backupService.byId(id);
        Path file = backupService.fileOf(record);
        backupService.markDownloaded(record);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/gzip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + record.getFileName() + "\"")
                .contentLength(file.toFile().length())
                .body(new FileSystemResource(file));
    }

    /** 清单 + 今天的备份有没有、是哪一份（客户端启动时先看这个决定要不要下） */
    private Map<String, Object> payload() {
        LocalDate today = LocalDate.now();
        BackupRecord latest = backupService.latestOf(today);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("today", today.toString());
        data.put("todayReady", latest != null);
        data.put("latest", latest == null ? null : backupService.toMap(latest));
        List<Map<String, Object>> records = backupService.recent().stream()
                .filter(r -> "OK".equals(r.getStatus() == null ? "" : r.getStatus().name()))
                .map(backupService::toMap)
                .toList();
        data.put("records", records);
        return data;
    }

    private void check(String password) {
        if (!backupService.passwordMatches(password)) {
            throw BizException.forbidden("备份密码不正确");
        }
    }

    public record PasswordRequest(String password) {
    }
}
