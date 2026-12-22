package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import com.example.appointment.service.BillTemplateService;
import com.example.appointment.service.PrintJobService;
import com.example.appointment.ws.PrintSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PC 打印客户端接口。主通道是 WebSocket /ws/print（服务端主动下发），
 * 这里的 HTTP 接口只负责：心跳状态、断线兜底补拉、回执兜底、联调测试。
 * 鉴权统一用配置里的打印密钥（X-Print-Key）。
 */
@RestController
@RequestMapping("/api/print")
@RequiredArgsConstructor
public class PrintClientController {

    private final PrintJobService printJobService;
    private final BillTemplateService templateService;
    private final PrintSessionRegistry registry;
    private final AppProperties properties;
    private final Environment environment;

    /** 心跳：客户端首页的「服务器状态」，顺带把长连接地址和在线设备数带回去 */
    @GetMapping("/ping")
    public ApiResponse<Map<String, Object>> ping(@RequestHeader(value = "X-Print-Key", required = false) String key) {
        checkKey(key);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("serverTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        data.put("version", "0.2.0");
        data.put("channel", "print-client");
        data.put("wsPath", properties.getPrint().getWsPath());
        // 实际监听端口优先取 server.port（支持命令行 --server.port=xxx），没有就退回配置里的默认值
        data.put("port", environment.getProperty("server.port", Integer.class, properties.getPrint().getPort()));
        data.put("online", registry.onlineCount());
        return ApiResponse.ok(data);
    }

    /** 兜底：客户端断线重连或手动 sync 时补拉未打完的任务（正常走 WebSocket 推送） */
    @GetMapping("/jobs")
    public ApiResponse<List<Map<String, Object>>> jobs(@RequestHeader(value = "X-Print-Key", required = false) String key,
                                                       @RequestParam(defaultValue = "0") long sinceId) {
        checkKey(key);
        return ApiResponse.ok(printJobService.jobsAfter(sinceId));
    }

    /** 回执兜底：WebSocket 断开时客户端用 HTTP 报打印结果 */
    @PostMapping("/jobs/{id}/ack")
    public ApiResponse<Map<String, Object>> ack(@RequestHeader(value = "X-Print-Key", required = false) String key,
                                                @PathVariable Long id,
                                                @RequestBody(required = false) AckRequest request) {
        checkKey(key);
        boolean ok = request == null || request.ok() == null || request.ok();
        String error = request == null ? null : request.error();
        boolean updated = printJobService.ack(id, ok, error, null);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("updated", updated);
        return ApiResponse.ok(data);
    }

    /** 联调：直接用密钥生成一张测试单并推给所有在线客户端 */
    @PostMapping("/test")
    public ApiResponse<Map<String, Object>> test(@RequestHeader(value = "X-Print-Key", required = false) String key) {
        checkKey(key);
        return ApiResponse.ok(printJobService.pushTestJob());
    }

    /**
     * 当前账单模板。正常打印不用客户端拉模板——服务端生成任务时已经把成品 HTML 塞进 payload 了，
     * 这个接口是给排障和「客户端想对齐排版」用的。
     */
    @GetMapping("/template")
    public ApiResponse<Map<String, Object>> template(@RequestHeader(value = "X-Print-Key", required = false) String key) {
        checkKey(key);
        BillTemplateService.Snapshot snapshot = templateService.active();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", BillTemplateService.CODE);
        data.put("version", snapshot.version());
        data.put("name", snapshot.name());
        data.put("minClientVersion", snapshot.minClientVersion());
        data.put("updatedAt", snapshot.updatedAt());
        data.put("html", snapshot.html());
        return ApiResponse.ok(data);
    }

    /**
     * 模板预览：用一张样例账单渲染，浏览器直接打开就能看版式。
     * 返回的是 text/html，所以密钥走 query（浏览器没法带自定义头）。
     */
    @GetMapping(value = "/template/preview", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> preview(@RequestHeader(value = "X-Print-Key", required = false) String key,
                                          @RequestParam(value = "key", required = false) String keyParam) {
        checkKey(key != null ? key : keyParam);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                .body(templateService.preview());
    }

    /** 当前在线的打印客户端（后台看设备情况用） */
    @GetMapping("/devices")
    public ApiResponse<List<Map<String, Object>>> devices(@RequestHeader(value = "X-Print-Key", required = false) String key) {
        checkKey(key);
        return ApiResponse.ok(registry.onlineDevices());
    }

    private void checkKey(String key) {
        if (!printJobService.keyMatches(key)) {
            throw BizException.forbidden("打印密钥不正确");
        }
    }

    public record AckRequest(Boolean ok, String error) {
    }
}
