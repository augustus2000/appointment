package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.entity.BackupRecord;
import com.example.appointment.entity.BackupSetting;
import com.example.appointment.service.BackupService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员端：数据库备份的设置、记录、立即备份、下载。
 */
@RestController
@RequestMapping("/api/admin/backup")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminBackupController {

    private static final DateTimeFormatter HUMAN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BackupService backupService;

    /** 设置 + 记录 + 环境信息，一次拿全，后台只请求一次 */
    @GetMapping
    public ApiResponse<Map<String, Object>> overview() {
        BackupSetting s = backupService.setting();
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("enabled", s.isEnabled());
        settings.put("time", s.getBackupTime());
        settings.put("keepDays", s.getKeepDays());
        // 明文给管理员：这密码是要拿去店里那台电脑上填的，遮了就没法读
        settings.put("password", s.getDownloadPassword());
        settings.put("updatedAt", s.getUpdatedAt() == null ? null : s.getUpdatedAt().format(HUMAN));

        List<Map<String, Object>> records = backupService.recent().stream()
                .map(backupService::toMap)
                .toList();

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("dir", backupService.dir().toString());
        meta.put("sinceLastOk", backupService.sinceLastOk());
        meta.put("serverTime", LocalDateTime.now().format(HUMAN));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("settings", settings);
        data.put("records", records);
        data.put("meta", meta);
        return ApiResponse.ok(data);
    }

    @PutMapping("/settings")
    public ApiResponse<Map<String, Object>> saveSettings(@RequestBody SettingsRequest request) {
        BackupSetting s = backupService.saveSetting(
                request.enabled() == null || request.enabled(),
                request.time(),
                request.keepDays() == null ? 0 : request.keepDays(),
                request.password());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", s.isEnabled());
        data.put("time", s.getBackupTime());
        data.put("keepDays", s.getKeepDays());
        return ApiResponse.ok(data);
    }

    /** 「立即备份」：同步跑，库小，一般几秒 */
    @PostMapping("/run")
    public ApiResponse<Map<String, Object>> run() {
        BackupRecord record = backupService.run("MANUAL");
        return ApiResponse.ok(backupService.toMap(record));
    }

    /** 下载：后台管理员用 token，不走密码 */
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Long id) {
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

    public record SettingsRequest(Boolean enabled, String time, Integer keepDays, String password) {
    }
}
