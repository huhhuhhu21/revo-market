package com.revo.backend.chat.ws;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket handler một chiều (server -> client) tại /ws/chat.
 * - Lưu sid và exp vào attributes của session để ngắt kết nối khi thu hồi phiên hoặc hết hạn JWT.
 * - Bọc session bằng ConcurrentWebSocketSessionDecorator (5s, 64KB, TERMINATE) và gửi bất đồng bộ
 *   qua Executor có giới hạn để không bao giờ treo HTTP thread hay làm lỗi response đã commit.
 */
@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketHandler.class);

    private static final String ATTR_USER_ID = "wsUserId";
    private static final String ATTR_SESSION_ID = "wsSid";
    private static final String ATTR_EXPIRES_AT = "wsExp";

    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int BUFFER_SIZE_LIMIT_BYTES = 64 * 1024;
    private static final int EXECUTOR_QUEUE_CAPACITY = 1024;
    private static final int MAX_SESSIONS_PER_USER = 10;

    private final JsonMapper jsonMapper;
    // Key theo userId -> (wsSessionId -> ConcurrentWebSocketSessionDecorator)
    private final ConcurrentHashMap<Long, ConcurrentHashMap<String, WebSocketSession>> sessionsByUser =
            new ConcurrentHashMap<>();
    private final ExecutorService dispatchExecutor;

    public ChatWebSocketHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        AtomicInteger threadIndex = new AtomicInteger(1);
        this.dispatchExecutor = new ThreadPoolExecutor(
                2,
                8,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(EXECUTOR_QUEUE_CAPACITY),
                runnable -> {
                    Thread t = new Thread(runnable, "ws-chat-dispatch-" + threadIndex.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                },
                (runnable, executor) -> log.warn("WebSocket dispatch queue full; dropping outbound event")
        );
    }

    @PreDestroy
    public void shutdown() {
        dispatchExecutor.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        VerifiedClaims claims = extractVerifiedClaims(session);
        if (claims == null || !claims.expiresAt().isAfter(Instant.now())) {
            closeQuietly(session, CloseStatus.POLICY_VIOLATION);
            return;
        }

        session.getAttributes().put(ATTR_USER_ID, claims.userId());
        session.getAttributes().put(ATTR_SESSION_ID, claims.sessionId());
        session.getAttributes().put(ATTR_EXPIRES_AT, claims.expiresAt());

        WebSocketSession decorated = new ConcurrentWebSocketSessionDecorator(
                session,
                SEND_TIME_LIMIT_MS,
                BUFFER_SIZE_LIMIT_BYTES,
                ConcurrentWebSocketSessionDecorator.OverflowStrategy.TERMINATE
        );

        boolean[] accepted = {false};
        sessionsByUser.compute(claims.userId(), (uid, existing) -> {
            ConcurrentHashMap<String, WebSocketSession> map =
                    existing != null ? existing : new ConcurrentHashMap<>();
            // Dọn các kết nối đã đóng trước khi áp trần số kết nối/user
            map.values().removeIf(ws -> !ws.isOpen());
            if (!map.containsKey(session.getId()) && map.size() >= MAX_SESSIONS_PER_USER) {
                return map.isEmpty() ? null : map;
            }
            map.put(session.getId(), decorated);
            accepted[0] = true;
            return map;
        });

        if (!accepted[0]) {
            log.warn("WebSocket connection limit ({}) exceeded for user {}", MAX_SESSIONS_PER_USER, claims.userId());
            closeQuietly(session, CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // Kênh /ws/chat chỉ đẩy sự kiện từ server; nếu JWT đã hết hạn thì đóng socket ngay.
        if (isExpired(session, Instant.now())) {
            removeSession(session);
            closeQuietly(session, CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        removeSession(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        removeSession(session);
        closeQuietly(session, CloseStatus.SERVER_ERROR);
    }

    /**
     * Ngắt các kết nối WebSocket thuộc một phiên đăng nhập (sid) cụ thể sau khi logout.
     */
    public void disconnectSession(Long userId, Long sid) {
        if (userId == null || sid == null) {
            return;
        }
        List<WebSocketSession> toClose = new ArrayList<>();
        sessionsByUser.computeIfPresent(userId, (uid, userSessions) -> {
            userSessions.entrySet().removeIf(entry -> {
                WebSocketSession ws = entry.getValue();
                Object attrSid = ws.getAttributes().get(ATTR_SESSION_ID);
                if (sid.equals(attrSid)) {
                    toClose.add(ws);
                    return true;
                }
                return false;
            });
            return userSessions.isEmpty() ? null : userSessions;
        });
        for (WebSocketSession ws : toClose) {
            closeQuietly(ws, CloseStatus.POLICY_VIOLATION);
        }
    }

    /**
     * Ngắt toàn bộ kết nối WebSocket của một user sau khi đổi mật khẩu hoặc đặt lại mật khẩu.
     */
    public void disconnectAllUserSessions(Long userId) {
        if (userId == null) {
            return;
        }
        ConcurrentHashMap<String, WebSocketSession> removed = sessionsByUser.remove(userId);
        if (removed == null || removed.isEmpty()) {
            return;
        }
        for (WebSocketSession ws : removed.values()) {
            closeQuietly(ws, CloseStatus.POLICY_VIOLATION);
        }
    }

    /**
     * Quét định kỳ các kết nối WebSocket đã quá hạn JWT (exp) kể cả khi không có lưu lượng mới.
     */
    @Scheduled(fixedDelay = 60_000)
    public void evictExpiredSessions() {
        Instant now = Instant.now();
        List<WebSocketSession> expired = new ArrayList<>();
        for (Long userId : sessionsByUser.keySet()) {
            sessionsByUser.computeIfPresent(userId, (uid, userSessions) -> {
                userSessions.entrySet().removeIf(entry -> {
                    WebSocketSession ws = entry.getValue();
                    if (!ws.isOpen() || isExpired(ws, now)) {
                        expired.add(ws);
                        return true;
                    }
                    return false;
                });
                return userSessions.isEmpty() ? null : userSessions;
            });
        }
        for (WebSocketSession ws : expired) {
            closeQuietly(ws, CloseStatus.POLICY_VIOLATION);
        }
    }

    /**
     * Đẩy sự kiện JSON bất đồng bộ tới danh sách user đang kết nối WebSocket.
     * Bắt IOException | RuntimeException để lỗi WS không bao giờ làm hỏng HTTP response đã commit.
     */
    public void sendEventToUsers(Collection<Long> userIds, Map<String, Object> payload) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        String json;
        try {
            json = jsonMapper.writeValueAsString(payload);
        } catch (RuntimeException ex) {
            log.warn("Cannot serialize WebSocket event payload", ex);
            return;
        }

        TextMessage frame = new TextMessage(json);
        List<Long> targetUserIds = List.copyOf(userIds);
        try {
            dispatchExecutor.execute(() -> dispatchFrame(targetUserIds, frame));
        } catch (RuntimeException ex) {
            log.warn("Cannot schedule WebSocket dispatch", ex);
        }
    }

    private void dispatchFrame(List<Long> targetUserIds, TextMessage frame) {
        Instant now = Instant.now();
        for (Long userId : targetUserIds) {
            ConcurrentHashMap<String, WebSocketSession> userSessions = sessionsByUser.get(userId);
            if (userSessions == null || userSessions.isEmpty()) {
                continue;
            }
            for (WebSocketSession session : new ArrayList<>(userSessions.values())) {
                if (!session.isOpen()) {
                    removeSessionById(userId, session.getId());
                    continue;
                }
                if (isExpired(session, now)) {
                    removeSessionById(userId, session.getId());
                    closeQuietly(session, CloseStatus.POLICY_VIOLATION);
                    continue;
                }
                try {
                    session.sendMessage(frame);
                } catch (IOException | RuntimeException ex) {
                    log.debug("WebSocket send failed for user {}", userId, ex);
                    removeSessionById(userId, session.getId());
                    closeQuietly(session, CloseStatus.SESSION_NOT_RELIABLE);
                }
            }
        }
    }

    private void removeSession(WebSocketSession session) {
        Object attrUserId = session.getAttributes().get(ATTR_USER_ID);
        Long userId = attrUserId instanceof Long id ? id : null;
        if (userId == null) {
            VerifiedClaims claims = extractVerifiedClaims(session);
            userId = claims == null ? null : claims.userId();
        }
        if (userId != null) {
            removeSessionById(userId, session.getId());
        }
    }

    private void removeSessionById(Long userId, String wsSessionId) {
        sessionsByUser.computeIfPresent(userId, (uid, userSessions) -> {
            userSessions.remove(wsSessionId);
            return userSessions.isEmpty() ? null : userSessions;
        });
    }

    private static boolean isExpired(WebSocketSession session, Instant now) {
        Object exp = session.getAttributes().get(ATTR_EXPIRES_AT);
        return !(exp instanceof Instant expiresAt) || !expiresAt.isAfter(now);
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException | RuntimeException ignored) {
            // Đóng kết nối best-effort
        }
    }

    private record VerifiedClaims(Long userId, Long sessionId, Instant expiresAt) {}

    private static VerifiedClaims extractVerifiedClaims(WebSocketSession session) {
        Principal principal = session.getPrincipal();
        if (!(principal instanceof JwtAuthenticationToken jwtAuth) || !jwtAuth.isAuthenticated()) {
            return null;
        }
        boolean isUserRole = jwtAuth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_USER".equals(a.getAuthority()));
        if (!isUserRole) {
            return null;
        }
        Jwt jwt = jwtAuth.getToken();
        Long userId = parsePositiveLong(jwt.getSubject());
        Long sid = parsePositiveLong(jwt.getClaimAsString("sid"));
        Instant exp = jwt.getExpiresAt();
        if (userId == null || sid == null || exp == null) {
            return null;
        }
        return new VerifiedClaims(userId, sid, exp);
    }

    private static Long parsePositiveLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw);
            return value > 0 ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
