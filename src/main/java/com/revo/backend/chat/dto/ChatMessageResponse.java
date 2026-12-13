package com.revo.backend.chat.dto;

import com.revo.backend.listing.entity.ListingStatus;
import java.time.OffsetDateTime;
import java.util.List;

public record ChatMessageResponse(
        Long id,
        Long conversationId,
        Long senderId,
        String clientMessageId,
        String textContent,
        List<String> imageUrls,
        SharedListingRef listing,
        OffsetDateTime sentAt,
        OffsetDateTime seenAt,
        String status
) {
    /**
     * Hợp đồng API Chat F02/F03 dùng tên trường {@code isAccessible}
     * (khác với {@code detailAccessible} ở Order/PurchaseRequest DTO); giữ nguyên để không vỡ JSON client.
     */
    public record SharedListingRef(
            Long id,
            String currentTitle,
            ListingStatus status,
            boolean isAccessible,
            String thumbnailUrl
    ) {}
}