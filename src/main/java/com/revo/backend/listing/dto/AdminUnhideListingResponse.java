package com.revo.backend.listing.dto;

import com.revo.backend.listing.entity.ListingStatus;

public record AdminUnhideListingResponse(
        Long id,
        Long sellerId,
        String title,
        ListingStatus status,
        String hiddenReasonType,
        boolean isAdminHidden,
        boolean isDeleted,
        boolean publiclyVisible,
        AdminHideListingResponse.CurrentModeration currentModeration
) {}