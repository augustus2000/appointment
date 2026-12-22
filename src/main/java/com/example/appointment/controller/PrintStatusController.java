package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.domain.PrintJobStatus;
import com.example.appointment.repository.PrintJobRepository;
import com.example.appointment.ws.PrintSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.WebSocketSession;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 打印客户端 + 打印机状态，给小程序里的师傅端和管理员端看。
 *
 * 数据来源：客户端与 /ws/print 长连接，连上后会把本机打印机状态定时上报（type=printer），
 * 服务端只做转存，不主动去探打印机。
 */
@RestController
@RequestMapping("/api/status")
@RequiredArgsConstructor
public class PrintStatusController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PrintSessionRegistry registry;
    private final PrintJobRepository jobRepository;

    @GetMapping("/print")
    @PreAuthorize("hasAnyRole('WORKER','ADMIN')")
    public ApiResponse<Map<String, Object>> printStatus() {
        WebSocketSession active = registry.activeSession();
        boolean online = active != null && active.isOpen();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("clientOnline", online);
        if (online) {
            Map<String, Object> info = registry.activeInfo(active);
            data.put("device", info.get("device"));
            data.put("connectedAt", info.get("connectedAt"));
            data.put("printer", registry.printerReport(active));
        } else {
            data.put("device", null);
            data.put("connectedAt", null);
            // 客户端没连，打印机状态就无从得知，不能拿上次的糊弄
            data.put("printer", new LinkedHashMap<>());
        }
        data.put("pendingJobs",
                jobRepository.countByStatusIn(List.of(PrintJobStatus.PENDING, PrintJobStatus.SENT)));
        data.put("serverTime", LocalDateTime.now().format(TS));
        return ApiResponse.ok(data);
    }
}
