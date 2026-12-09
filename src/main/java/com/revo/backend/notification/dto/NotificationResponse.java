package com.revo.backend.notification.dto;

import java.time.OffsetDateTime;

public record NotificationResponse(
        Long id,
        String type,
        String content,
        String refType,
        Long refId,
        OffsetDateTime readAt,
        OffsetDateTime createdAt
) {}