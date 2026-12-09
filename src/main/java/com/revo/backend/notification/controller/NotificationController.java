package com.revo.backend.notification.controller;

import com.revo.backend.notification.dto.MarkNotificationReadResponse;
import com.revo.backend.notification.dto.NotificationPageResponse;
import com.revo.backend.notification.dto.UnreadNotificationCountResponse;
import com.revo.backend.notification.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * F05: Lấy danh sách thông báo nghiệp vụ của tài khoản hiện tại.
     */
    @GetMapping
    public NotificationPageResponse getMyNotifications(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") String unreadOnly,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return notificationService.getMyNotifications(
                userId,
                page,
                size,
                unreadOnly
        );
    }

    /**
     * F06: Đánh dấu một thông báo thuộc chính mình là đã đọc (idempotent).
     */
    @PatchMapping("/{notificationId}/read")
    public MarkNotificationReadResponse markAsRead(
            @PathVariable String notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return notificationService.markAsRead(userId, notificationId);
    }

    /**
     * F07: Đếm số thông báo nghiệp vụ chưa đọc (độc lập với tin nhắn Chat).
     */
    @GetMapping("/unread-count")
    public UnreadNotificationCountResponse getUnreadCount(
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return notificationService.getUnreadCount(userId);
    }
}