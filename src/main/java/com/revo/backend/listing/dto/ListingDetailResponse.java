package com.revo.backend.listing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.WarrantyType;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * DTO chi tiết bài đăng (B03).
 * Lưu ý hợp đồng JSON cho client: các trường quyền chủ bài (hiddenReasonType, isAdminHidden,
 * isDeleted, canEdit, canHide, canRestore, canDelete, canMarkSold, lockReason) gắn
 * {@code @JsonInclude(NON_NULL)} nên sẽ bị lược khỏi JSON khi người xem không phải chủ bài (kể cả ADMIN).
 */
public record ListingDetailResponse(
        Long id,
        SellerInfo seller,
        CategoryInfo category,
        String title,
        String description,
        Long listedPrice,
        ItemCondition itemCondition,
        ConditionGrade conditionGrade,
        String brand,
        WarrantyType warrantyType,
        LocalDate warrantyUntil,
        String includedAccessories,
        boolean hasDefects,
        String knownDefects,
        boolean allowNegotiation,
        String province,
        String ward,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        String pickupAddressLine,

        ListingStatus status,
        List<ImageInfo> images,
        String videoUrl,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long myPendingPurchaseRequestId,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        String hiddenReasonType,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean isAdminHidden,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean isDeleted,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean canEdit,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean canHide,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean canRestore,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean canDelete,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean canMarkSold,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        String lockReason
) {

    public record SellerInfo(
            Long id,
            String fullName,
            String avatarUrl,
            OffsetDateTime joinedAt,
            PublicUserProfileResponse.SellerReputation reputation,
            String status,
            boolean isRestricted
    ) {
        public SellerInfo(
                Long id,
                String fullName,
                String avatarUrl,
                OffsetDateTime joinedAt,
                PublicUserProfileResponse.SellerReputation reputation
        ) {
            this(id, fullName, avatarUrl, joinedAt, reputation, "ACTIVE", false);
        }
    }

    public record CategoryInfo(
            Long id,
            String name,
            CategoryStatus status
    ) {}

    public record ImageInfo(
            Long id,
            String url,
            Integer sortOrder
    ) {}
}