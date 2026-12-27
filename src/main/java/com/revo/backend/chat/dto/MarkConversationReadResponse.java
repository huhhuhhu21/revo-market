package com.revo.backend.chat.dto;

import java.time.OffsetDateTime;

public record MarkConversationReadResponse(
        Long conversationId,
        Long upToMessageId,
        int newlyMarkedCount,
        long remainingUnreadCount,
        OffsetDateTime readAt
) {}