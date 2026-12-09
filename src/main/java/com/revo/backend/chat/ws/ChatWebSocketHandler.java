package com.revo.backend.chat.ws;

import java.io.IOException;
import java.security.Principal;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket handler một chiều (server -> client) tại /ws/chat.
 * Xác thực JWT + kiểm tra phiên sid đã được Spring Security thực hiện ở bước HTTP Upgrade.
 */
@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketHandler.class);

    private final JsonMapper jsonMapper;
    // Một user có thể mở nhiều thiết bị/tab cùng lúc
    private final Map<Long, Set<WebSocketSession>> sessionsByUser = new ConcurrentHashMap<>();

    public ChatWebSocketHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Long userId = extractVerifiedUserId(session);
        if (userId == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        sessionsByUser
                .computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet())
                .add(session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // Kênh /ws/chat chỉ đẩy sự kiện từ server; mọi thao tác ghi đi qua REST F01-F04.
        // Bỏ qua các gói tin keep-alive/ping dạng text từ client nếu có.
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        removeSession(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        removeSession(session);
    }

    /**
     * Đẩy một sự kiện JSON tới danh sách user đang kết nối WebSocket.
     * Lỗi gửi mạng không ném ngoại lệ ra ngoài để không ảnh hưởng luồng nghiệp vụ.
     */
    public void sendEventToUsers(Collection<Long> userIds, Map<String, Object> payload) {
        String json;
        try {
            json = jsonMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            log.warn("Cannot serialize WebSocket event payload", ex);
            return;
        }

        TextMessage frame = new TextMessage(json);
        for (Long userId : userIds) {
            Set<WebSocketSession> userSessions = sessionsByUser.get(userId);
            if (userSessions == null || userSessions.isEmpty()) {
                continue;
            }
            for (WebSocketSession session : userSessions) {
                if (!session.isOpen()) {
                    userSessions.remove(session);
                    continue;
                }
                try {
                    synchronized (session) {
                        if (session.isOpen()) {
                            session.sendMessage(frame);
                        }
                    }
                } catch (IOException ex) {
                    log.debug("WebSocket send failed for user {}", userId, ex);
                    userSessions.remove(session);
                }
            }
        }
    }

    private void removeSession(WebSocketSession session) {
        Long userId = extractVerifiedUserId(session);
        if (userId == null) {
            return;
        }
        Set<WebSocketSession> set = sessionsByUser.get(userId);
        if (set != null) {
            set.remove(session);
            if (set.isEmpty()) {
                sessionsByUser.remove(userId, set);
            }
        }
    }

    private static Long extractVerifiedUserId(WebSocketSession session) {
        Principal principal = session.getPrincipal();
        if (!(principal instanceof Authentication auth) || !auth.isAuthenticated()) {
            return null;
        }
        boolean isUserRole = auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_USER".equals(a.getAuthority()));
        if (!isUserRole) {
            return null;
        }
        try {
            return Long.parseLong(auth.getName());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}