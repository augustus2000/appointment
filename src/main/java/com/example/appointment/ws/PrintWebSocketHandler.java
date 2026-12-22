package com.example.appointment.ws;

import com.example.appointment.service.PrintJobService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * /ws/print 长连接：客户端用 ?key=xxx&device=yyy 建连，密钥不对直接踢掉（4401）。
 * 连上立刻补发未打完的任务；之后服务端结账时主动 push，客户端回 ack。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrintWebSocketHandler extends TextWebSocketHandler {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PrintSessionRegistry registry;
    private final PrintJobService jobService;
    private final ObjectMapper objectMapper;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String key = queryParam(session, "key");
        String device = queryParam(session, "device");
        if (!jobService.keyMatches(key)) {
            log.warn("打印客户端连接被拒绝：打印密钥不正确（{}）", session.getRemoteAddress());
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("type", "error");
            error.put("message", "打印密钥不正确");
            jobService.send(session, error);
            closeQuietly(session, new CloseStatus(4401, "打印密钥不正确"));
            return;
        }
        if (!StringUtils.hasText(device)) {
            device = "pc-" + session.getId().substring(0, 8);
        }
        session.getAttributes().put("printDeviceId", device);

        WebSocketSession active = registry.activeSession();
        if (active != null && !active.getId().equals(session.getId())
                && !device.equals(registry.deviceOf(active))) {
            // 另一台电脑想连：先问，别偷偷踢人
            session.getAttributes().put("printPending", Boolean.TRUE);
            registry.markPending(session);
            Map<String, Object> conflict = new LinkedHashMap<>();
            conflict.put("type", "conflict");
            conflict.put("message", "已经有另一台电脑在用打印客户端");
            conflict.put("device", registry.deviceOf(active));
            Map<String, Object> info = registry.activeInfo(active);
            conflict.put("connectedAt", info.get("connectedAt"));
            conflict.put("remote", info.get("remote"));
            conflict.put("mine", device);
            jobService.send(session, conflict);
            log.info("打印客户端 {} 想连接，但 {} 正在使用，已发冲突提示等待确认", device, registry.deviceOf(active));
            return;
        }

        registry.register(device, session);
        greet(session, device);
    }

    /** 握手成功：发 hello，并把离线期间攒下的任务补发一遍 */
    private void greet(WebSocketSession session, String device) {
        Map<String, Object> hello = new LinkedHashMap<>();
        hello.put("type", "hello");
        hello.put("device", device);
        hello.put("serverTime", LocalDateTime.now().format(TS));
        hello.put("online", registry.onlineCount());
        jobService.send(session, hello);

        List<Map<String, Object>> pending = jobService.pendingMessages();
        for (Map<String, Object> message : pending) {
            jobService.send(session, message);
        }
        log.info("打印客户端 {} 已连接，补发 {} 条待打印任务", device, pending.size());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        try {
            JsonNode node = objectMapper.readTree(payload);
            String type = node.path("type").asText("ping");
            boolean isPending = Boolean.TRUE.equals(session.getAttributes().get("printPending"));
            if (isPending) {
                // 冲突中的连接还没真正接管，只认这三个消息
                switch (type) {
                    case "takeover" -> {
                        String device = registry.deviceOf(session);
                        registry.takeOver(session);
                        registry.clearPending(session);
                        session.getAttributes().remove("printPending");
                        registry.register(device, session);
                        log.info("打印客户端 {} 确认接管，已踢掉原来的连接", device);
                        greet(session, device);
                    }
                    case "abort", "cancel" -> {
                        log.info("打印客户端 {} 放弃连接，本机将退出", registry.deviceOf(session));
                        registry.clearPending(session);
                        closeQuietly(session, new CloseStatus(4403, "已放弃连接"));
                    }
                    case "ping" -> {
                        Map<String, Object> pong = new LinkedHashMap<>();
                        pong.put("type", "pong");
                        pong.put("ts", System.currentTimeMillis());
                        jobService.send(session, pong);
                    }
                    default -> log.debug("冲突中的连接发来消息，忽略：{}", payload);
                }
                return;
            }
            switch (type) {
                case "ping" -> {
                    Map<String, Object> pong = new LinkedHashMap<>();
                    pong.put("type", "pong");
                    pong.put("ts", System.currentTimeMillis());
                    jobService.send(session, pong);
                }
                case "ack" -> jobService.ack(node.path("jobId").asLong(), node.path("ok").asBoolean(true),
                        node.path("error").isMissingNode() ? null : node.path("error").asText(null),
                        registry.deviceOf(session));
                case "printer" -> {
                    // 客户端上报本机打印机状态：首页/小程序都靠它
                    @SuppressWarnings("unchecked")
                    Map<String, Object> report = objectMapper.convertValue(node.path("printer"), Map.class);
                    registry.updatePrinter(session, report);
                    log.debug("打印机状态上报：{} -> {}", registry.deviceOf(session), report);
                }
                case "sync" -> {
                    for (Map<String, Object> pending : jobService.pendingMessages()) {
                        jobService.send(session, pending);
                    }
                }
                default -> log.debug("打印客户端消息忽略：{}", payload);
            }
        } catch (Exception e) {
            log.warn("解析打印客户端消息失败：{}，内容：{}", e.getMessage(), payload);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        registry.unregister(session);
        log.info("打印连接关闭：{}，原因 {}", status.getCode(), status.getReason());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("打印连接异常：{}", exception.getMessage());
    }

    private String queryParam(WebSocketSession session, String name) {
        if (session.getUri() == null) {
            return null;
        }
        return UriComponentsBuilder.fromUri(session.getUri()).build().getQueryParams().getFirst(name);
    }

    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception ignored) {
            // 连接已经断了，忽略
        }
    }
}
