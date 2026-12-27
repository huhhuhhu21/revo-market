
package com.revo.backend.listing.dto;

import com.revo.backend.listing.entity.ListingStatus;
import java.time.OffsetDateTime;

public record AdminHideListingResponse(
        Long id,
        Long sellerId,
        String title,
        ListingStatus status,
        String hiddenReasonType,
        boolean isAdminHidden,
        boolean isDeleted,
        CurrentModeration currentModeration,
        int endedPendingRequests,
        boolean canceledOrder,
        boolean returnShippingPending
) {
    public record CurrentModeration(
            Long id,
            String action,
            String reason,
            Long adminId,
            OffsetDateTime createdAt
    ) {}
}
