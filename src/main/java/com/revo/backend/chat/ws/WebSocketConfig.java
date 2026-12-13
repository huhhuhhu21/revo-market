package com.revo.backend.chat.ws;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final ChatWebSocketHandler chatWebSocketHandler;
    private final String[] allowedOriginPatterns;

    public WebSocketConfig(
            ChatWebSocketHandler chatWebSocketHandler,
            @Value("${app.ws.allowed-origin-patterns:*}") String allowedOriginPatterns
    ) {
        this.chatWebSocketHandler = chatWebSocketHandler;
        String[] parsed = Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        this.allowedOriginPatterns = parsed.length == 0 ? new String[]{"*"} : parsed;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(chatWebSocketHandler, "/ws/chat")
                .setAllowedOriginPatterns(allowedOriginPatterns);
    }
}