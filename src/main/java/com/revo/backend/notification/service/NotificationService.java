package com.revo.backend.notification.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.notification.dto.MarkNotificationReadResponse;
import com.revo.backend.notification.dto.NotificationPageResponse;
import com.revo.backend.notification.dto.NotificationResponse;
import com.revo.backend.notification.dto.UnreadNotificationCountResponse;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private static final int MAX_PAGE_SIZE = 50;

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    // =========================================================================
    // F05 — GET /api/v1/notifications (Danh sách thông báo của chính mình)
    // =========================================================================
    @Transactional(readOnly = true)
    public NotificationPageResponse getMyNotifications(
            Long currentUserId,
            int page,
            int size,
            String rawUnreadOnly
    ) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        boolean unreadOnly = parseUnreadOnly(rawUnreadOnly);

        Page<Notification> result = notificationRepository.findUserNotifications(
                currentUserId,
                unreadOnly,
                PageRequest.of(page, size)
        );

        List<NotificationResponse> items = result.getContent()
                .stream()
                .map(NotificationService::toResponse)
                .toList();

        return new NotificationPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    // =========================================================================
    // F06 — PATCH /api/v1/notifications/{notificationId}/read (Đánh dấu đã đọc)
    // =========================================================================
    @Transactional
    public MarkNotificationReadResponse markAsRead(
            Long currentUserId,
            String rawNotificationId
    ) {
        Long notificationId = parseNotificationId(rawNotificationId);

        // Chỉ tìm và khóa thông báo thuộc đúng currentUserId; của người khác trả 404
        Notification notification = notificationRepository
                .findByIdAndUserIdForUpdate(notificationId, currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // Chỉ lưu lại DB khi thông báo chuyển từ chưa đọc -> đã đọc
        if (notification.markAsRead(now)) {
            notificationRepository.saveAndFlush(notification);
        }

        return new MarkNotificationReadResponse(
                notification.getId(),
                utc(notification.getReadAt())
        );
    }

    // =========================================================================
    // F07 — GET /api/v1/notifications/unread-count (Đếm thông báo chưa đọc)
    // =========================================================================
    @Transactional(readOnly = true)
    public UnreadNotificationCountResponse getUnreadCount(Long currentUserId) {
        long count = notificationRepository.countByUser_IdAndReadAtIsNull(currentUserId);
        return new UnreadNotificationCountResponse(count);
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private static NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType(),
                notification.getContent(),
                notification.getRefType(),
                notification.getRefId(),
                utc(notification.getReadAt()),
                utc(notification.getCreatedAt())
        );
    }

    private static boolean parseUnreadOnly(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new BusinessException(ErrorCode.INVALID_FILTER);
        };
    }

    private static Long parseNotificationId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_NOTIFICATION_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.INVALID_NOTIFICATION_ID);
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}