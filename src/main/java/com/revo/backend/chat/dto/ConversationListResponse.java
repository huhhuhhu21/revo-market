package com.revo.backend.chat.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record ConversationListResponse(
        List<ConversationItem> items,
        boolean hasNext,
        String nextCursor
) {
    public record ConversationItem(
            Long id,
            ParticipantInfo otherUser,
            LastMessagePreview lastMessage,
            long unreadCount,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}

    public record ParticipantInfo(
            Long id,
            String fullName,
            String avatarUrl,
            boolean canMessage
    ) {}

    public record LastMessagePreview(
            Long id,
            Long senderId,
            String preview,
            OffsetDateTime sentAt,
            OffsetDateTime seenAt
    ) {}
}