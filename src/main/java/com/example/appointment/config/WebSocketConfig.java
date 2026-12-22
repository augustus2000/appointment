package com.example.appointment.config;

import com.example.appointment.ws.PrintWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 打印客户端长连接：路径取自 app.print.ws-path（默认 /ws/print），
 * 和 HTTP 共用同一个 server.port，不需要单独开端口。
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final PrintWebSocketHandler printWebSocketHandler;
    private final AppProperties properties;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String path = properties.getPrint().getWsPath();
        registry.addHandler(printWebSocketHandler, path)
                .setAllowedOriginPatterns("*");
    }
}
