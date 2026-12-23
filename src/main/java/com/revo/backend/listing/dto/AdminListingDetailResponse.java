package com.revo.backend.listing.dto;

import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.WarrantyType;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record AdminListingDetailResponse(
        Long id,
        SellerSummary seller,
        ListingDetailResponse.CategoryInfo category,
        String title,
        String description,
        Long listedPrice,
        ItemCondition itemCondition,
        ConditionGrade conditionGrade,
        String brand,
        WarrantyType warrantyType,
        LocalDate warrantyUntil,
        String includedAccessories,
        boolean hasOriginalBox,
        boolean hasReceipt,
        boolean hasDefects,
        String knownDefects,
        boolean allowNegotiation,
        String province,
        String ward,
        List<ListingDetailResponse.ImageInfo> images,
        ListingStatus status,
        String hiddenReasonType,
        boolean isAdminHidden,
        boolean isDeleted,
        AdminHideListingResponse.CurrentModeration currentModeration,
        List<AdminHideListingResponse.CurrentModeration> moderationHistory,
        boolean canHide,
        boolean canUnhide,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public record SellerSummary(
            Long id,
            String fullName,
            String avatarUrl,
            String status
    ) {}
}