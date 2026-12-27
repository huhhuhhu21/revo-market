package com.revo.backend.listing.dto;

import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.ListingStatus;
import java.time.OffsetDateTime;
import java.util.List;

public record AdminListingPageResponse(
        List<AdminListingItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {
    public record AdminListingItem(
            Long id,
            Long sellerId,
            String sellerName,
            String title,
            Long listedPrice,
            ItemCondition itemCondition,
            ListingDetailResponse.CategoryInfo category,
            String province,
            String ward,
            String thumbnailUrl,
            ListingStatus status,
            String hiddenReasonType,
            boolean isAdminHidden,
            boolean isDeleted,
            AdminHideListingResponse.CurrentModeration currentModeration,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}
}