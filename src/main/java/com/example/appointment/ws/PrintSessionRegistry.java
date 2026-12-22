package com.example.appointment.ws;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在线打印客户端登记表。
 *
 * 同一个服务端只允许一台电脑真正"在用"打印客户端：
 * - 同一台机器重连（设备号相同）：静默踢掉旧连接，避免一台机器打两遍；
 * - 另一台电脑想连：Handler 先用 {@link #activeSession()} 查出占用者，发冲突提示，
 *   用户确认后才 {@link #takeOver(WebSocketSession)} 踢人换人；不确认就自己退掉。
 */
@Slf4j
@Component
public class PrintSessionRegistry {

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> deviceSessions = new ConcurrentHashMap<>();
    private final Map<String, LocalDateTime> connectedAt = new ConcurrentHashMap<>();
    /** 还在等用户确认接管的连接：不算在线，但接管/放弃时要能清掉，否则会挂在服务端 */
    private final Map<String, WebSocketSession> pending = new ConcurrentHashMap<>();
    /** 客户端上报的本机打印机状态（在客户端侧探测，服务端只转存给小程序看） */
    private final Map<String, Map<String, Object>> printerReports = new ConcurrentHashMap<>();
    private volatile String activeSessionId = null;

    public void register(String deviceId, WebSocketSession session) {
        String oldSessionId = deviceSessions.put(deviceId, session.getId());
        if (oldSessionId != null && !oldSessionId.equals(session.getId())) {
            WebSocketSession old = sessions.remove(oldSessionId);
            connectedAt.remove(oldSessionId);
            if (old != null && old.isOpen()) {
                try {
                    old.close(new CloseStatus(4402, "同一设备已重新连接"));
                } catch (IOException e) {
                    log.warn("关闭旧打印连接失败：{}", e.getMessage());
                }
            }
        }
        sessions.put(session.getId(), session);
        connectedAt.put(session.getId(), LocalDateTime.now());
        activeSessionId = session.getId();
        log.info("打印客户端上线：{}，当前在线 {} 台", deviceId, sessions.size());
    }

    /** 当前真正在用打印客户端的那条连接；没有就是 null */
    public WebSocketSession activeSession() {
        WebSocketSession current = activeSessionId == null ? null : sessions.get(activeSessionId);
        if (current != null && current.isOpen()) {
            return current;
        }
        for (WebSocketSession session : sessions.values()) {
            if (session.isOpen()) {
                return session;
            }
        }
        return null;
    }

    public boolean isActive(WebSocketSession session) {
        return session != null && sessions.get(session.getId()) == session;
    }

    public void markPending(WebSocketSession session) {
        pending.put(session.getId(), session);
    }

    public void clearPending(WebSocketSession session) {
        pending.remove(session.getId());
    }

    /** 接管：把除 newcomer 之外的连接（含还在等确认的）全部踢掉，对方收到 4402 */
    public int takeOver(WebSocketSession newcomer) {
        int kicked = 0;
        List<WebSocketSession> others = new ArrayList<>(sessions.values());
        others.addAll(pending.values());
        for (WebSocketSession session : others) {
            if (session.getId().equals(newcomer.getId())) {
                continue;
            }
            sessions.remove(session.getId());
            pending.remove(session.getId());
            printerReports.remove(session.getId());
            connectedAt.remove(session.getId());
            deviceSessions.entrySet().removeIf(entry -> entry.getValue().equals(session.getId()));
            if (session.isOpen()) {
                try {
                    session.close(new CloseStatus(4402, "已被另一台电脑接管打印"));
                } catch (IOException e) {
                    log.warn("接管时关闭旧连接失败：{}", e.getMessage());
                }
            }
            kicked++;
        }
        activeSessionId = null;
        if (kicked > 0) {
            log.info("打印客户端被接管，踢掉 {} 条旧连接", kicked);
        }
        return kicked;
    }

    /** 记录客户端上报的打印机状态 */
    public void updatePrinter(WebSocketSession session, Map<String, Object> report) {
        if (report == null) {
            return;
        }
        Map<String, Object> copy = new LinkedHashMap<>(report);
        copy.put("updatedAt", LocalDateTime.now().toString());
        printerReports.put(session.getId(), copy);
    }

    /** 当前占位客户端上报的打印机状态；没上报过就是空 map */
    public Map<String, Object> printerReport(WebSocketSession session) {
        if (session == null) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> report = printerReports.get(session.getId());
        return report == null ? new LinkedHashMap<>() : new LinkedHashMap<>(report);
    }

    public void unregister(WebSocketSession session) {
        String device = deviceOf(session);
        pending.remove(session.getId());
        printerReports.remove(session.getId());
        boolean wasActive = sessions.remove(session.getId()) != null;
        connectedAt.remove(session.getId());
        deviceSessions.entrySet().removeIf(entry -> entry.getValue().equals(session.getId()));
        if (session.getId().equals(activeSessionId)) {
            activeSessionId = null;
        }
        if (wasActive) {
            log.info("打印客户端下线：{}，当前在线 {} 台", device, sessions.size());
        }
    }

    public String deviceOf(WebSocketSession session) {
        Object device = session.getAttributes().get("printDeviceId");
        return device == null ? "" : String.valueOf(device);
    }

    /** 当前占用者的信息，用来给"后到的那台电脑"发冲突提示 */
    public Map<String, Object> activeInfo(WebSocketSession active) {
        Map<String, Object> info = new LinkedHashMap<>();
        if (active == null) {
            return info;
        }
        info.put("device", deviceOf(active));
        LocalDateTime at = connectedAt.get(active.getId());
        info.put("connectedAt", at == null ? null : at.toString());
        info.put("remote", String.valueOf(active.getRemoteAddress()));
        return info;
    }

    /** 给所有在线客户端发一条消息，返回成功发出的连接数 */
    public int broadcast(String json) {
        TextMessage message = new TextMessage(json);
        int sent = 0;
        for (WebSocketSession session : sessions.values()) {
            if (!session.isOpen()) {
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(message);
                }
                sent++;
            } catch (Exception e) {
                log.warn("推送打印任务失败（{}）：{}", deviceOf(session), e.getMessage());
            }
        }
        return sent;
    }

    public int onlineCount() {
        return sessions.size();
    }

    public List<Map<String, Object>> onlineDevices() {
        List<Map<String, Object>> list = new ArrayList<>();
        sessions.forEach((sessionId, session) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("deviceId", deviceOf(session));
            item.put("active", sessionId.equals(activeSessionId));
            item.put("connectedAt", connectedAt.containsKey(sessionId) ? connectedAt.get(sessionId).toString() : null);
            item.put("remote", String.valueOf(session.getRemoteAddress()));
            list.add(item);
        });
        return list;
    }
}
