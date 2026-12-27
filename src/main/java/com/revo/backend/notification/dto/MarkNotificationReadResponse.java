package com.revo.backend.notification.dto;

import java.time.OffsetDateTime;

public record MarkNotificationReadResponse(
        Long id,
        OffsetDateTime readAt
) {}