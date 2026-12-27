package com.revo.backend.listing.entity;

import com.revo.backend.auth.entity.User;
import com.revo.backend.category.entity.Category;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "product_listings")
public class ProductListing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seller_id", nullable = false)
    private User seller;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Column(name = "description", nullable = false, length = 2000)
    private String description;

    @Column(name = "listed_price", nullable = false)
    private Long listedPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_condition", nullable = false, length = 16)
    private ItemCondition itemCondition;

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_grade", length = 24)
    private ConditionGrade conditionGrade;

    @Column(name = "brand", length = 80)
    private String brand;

    @Enumerated(EnumType.STRING)
    @Column(name = "warranty_type", nullable = false, length = 24)
    private WarrantyType warrantyType = WarrantyType.NONE;

    @Column(name = "warranty_until")
    private LocalDate warrantyUntil;

    @Column(name = "included_accessories", length = 500)
    private String includedAccessories;

    @Column(name = "has_defects", nullable = false)
    private boolean hasDefects = false;

    @Column(name = "known_defects", length = 500)
    private String knownDefects;

    @Column(name = "allow_negotiation", nullable = false)
    private boolean allowNegotiation = true;

    @Column(name = "video_url", length = 2048)
    private String videoUrl;

    @Column(name = "province", nullable = false, length = 100)
    private String province;

    @Column(name = "ward", nullable = false, length = 100)
    private String ward;

    @Column(name = "pickup_address_line", length = 255)
    private String pickupAddressLine;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ListingStatus status;

    @Column(name = "hidden_reason_type", length = 16)
    private String hiddenReasonType;

    @Column(name = "is_admin_hidden", nullable = false)
    private boolean adminHidden;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    @Column(
            name = "created_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime createdAt;

    @Column(
            name = "updated_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime updatedAt;

    protected ProductListing() {
    }

    public Long getId() { return id; }
    public User getSeller() { return seller; }
    public Category getCategory() { return category; }
    public String getTitle() { return title; }
    public Long getListedPrice() { return listedPrice; }
    public ItemCondition getItemCondition() { return itemCondition; }
    public ConditionGrade getConditionGrade() { return conditionGrade; }
    public String getBrand() { return brand; }
    public WarrantyType getWarrantyType() { return warrantyType; }
    public LocalDate getWarrantyUntil() { return warrantyUntil; }
    public String getIncludedAccessories() { return includedAccessories; }
    public boolean isHasDefects() { return hasDefects; }
    public String getKnownDefects() { return knownDefects; }
    public boolean isAllowNegotiation() { return allowNegotiation; }
    public String getVideoUrl() { return videoUrl; }
    public String getProvince() { return province; }
    public String getWard() { return ward; }
    public String getPickupAddressLine() { return pickupAddressLine; }
    public ListingStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public String getDescription() {
        return description;
    }

    public String getHiddenReasonType() {
        return hiddenReasonType;
    }

    public boolean isAdminHidden() {
        return adminHidden;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
    public static ProductListing create(
            User seller,
            Category category,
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
            String ward
    ) {
        return create(
                seller,
                category,
                title,
                description,
                listedPrice,
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects,
                allowNegotiation,
                province,
                ward,
                null
        );
    }

    public static ProductListing create(
            User seller,
            Category category,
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
            String pickupAddressLine
    ) {
        ProductListing listing = new ProductListing();

        listing.seller = seller;
        listing.category = category;
        listing.title = title;
        listing.description = description;
        listing.listedPrice = listedPrice;
        listing.itemCondition = itemCondition;
        listing.conditionGrade = conditionGrade;
        listing.brand = brand;
        listing.warrantyType = warrantyType == null ? WarrantyType.NONE : warrantyType;
        listing.warrantyUntil = warrantyUntil;
        listing.includedAccessories = includedAccessories;
        listing.hasDefects = hasDefects;
        listing.knownDefects = knownDefects;
        listing.allowNegotiation = allowNegotiation;
        listing.province = province;
        listing.ward = ward;
        listing.pickupAddressLine = pickupAddressLine;

        listing.status = ListingStatus.AVAILABLE;
        listing.hiddenReasonType = null;
        listing.adminHidden = false;
        listing.deleted = false;

        return listing;
    }

    /**
     * Ghi nhận toàn bộ 8 trường chi tiết đã được hợp nhất và xác thực từ JSON PATCH (B08),
     * cho phép phân biệt rõ trường bị bỏ qua với trường gửi null để xóa giá trị.
     */
    public void applyDetailFields(
            ConditionGrade conditionGrade,
            String brand,
            WarrantyType warrantyType,
            LocalDate warrantyUntil,
            String includedAccessories,
            boolean hasDefects,
            String knownDefects,
            boolean allowNegotiation
    ) {
        this.conditionGrade = conditionGrade;
        this.brand = brand;
        this.warrantyType = warrantyType == null ? WarrantyType.NONE : warrantyType;
        this.warrantyUntil = warrantyUntil;
        this.includedAccessories = includedAccessories;
        this.hasDefects = hasDefects;
        this.knownDefects = knownDefects;
        this.allowNegotiation = allowNegotiation;
    }

    public void applyEditablePatch(
            String title,
            String description,
            Category category,
            Long listedPrice,
            ItemCondition itemCondition,
            String province,
            String ward
    ) {
        applyEditablePatch(
                title,
                description,
                category,
                listedPrice,
                itemCondition,
                province,
                ward,
                null
        );
    }

    public void applyEditablePatch(
            String title,
            String description,
            Category category,
            Long listedPrice,
            ItemCondition itemCondition,
            String province,
            String ward,
            String pickupAddressLine
    ) {
        if (title != null) {
            this.title = title;
        }

        if (description != null) {
            this.description = description;
        }

        if (category != null) {
            this.category = category;
        }

        if (listedPrice != null) {
            this.listedPrice = listedPrice;
        }

        if (itemCondition != null) {
            this.itemCondition = itemCondition;
        }

        if (province != null) {
            this.province = province;
        }

        if (ward != null) {
            this.ward = ward;
        }

        if (pickupAddressLine != null) {
            this.pickupAddressLine = pickupAddressLine;
        }
    }

    public void updateVideoUrl(String videoUrl) {
        this.videoUrl = videoUrl;
    }

    public void softDelete() {
        this.deleted = true;
    }

    public void hideBySeller() {
        this.status = ListingStatus.HIDDEN;
        this.hiddenReasonType = "SELLER";
    }


    public void markInTransaction() {
        if (getStatus() != ListingStatus.AVAILABLE
                || getHiddenReasonType() != null
                || isAdminHidden()
                || isDeleted()) {

            throw new IllegalStateException(
                    "Listing is not available for transaction"
            );
        }

        this.status = ListingStatus.IN_TRANSACTION;
    }


    public void restoreForSale() {
        this.status = ListingStatus.AVAILABLE;
        this.hiddenReasonType = null;
    }


    public void releaseAfterCancellation() {
        if (this.status != ListingStatus.IN_TRANSACTION) {
            throw new IllegalStateException(
                    "Listing is not in transaction"
            );
        }

        this.status = ListingStatus.AVAILABLE;
        this.hiddenReasonType = null;
    }


    // C11 - Bài đã hoàn tất giao dịch, không tự gỡ ẩn ADMIN.
    public void markSoldAfterOrderCompletion() {
        if (status != ListingStatus.IN_TRANSACTION) {
            throw new IllegalStateException(
                    "Listing is not in transaction"
            );
        }
        this.status = ListingStatus.SOLD;
        // Không tự sửa adminHidden, deleted, hiddenReasonType.
    }

    public void hideAfterSuccessfulReturn() {
        if (deleted
                || (status != ListingStatus.IN_TRANSACTION
                && status != ListingStatus.SOLD)) {
            throw new IllegalStateException(
                    "Listing cannot be hidden after return"
            );
        }

        this.status = ListingStatus.HIDDEN;
        this.hiddenReasonType = "RETURNED";

        // Không thay đổi adminHidden hoặc deleted.
    }

    public void hideByAdmin() {
        if (deleted) {
            throw new IllegalStateException(
                    "Deleted listing cannot be moderated"
            );
        }

        this.adminHidden = true;
    }

    //  Gỡ cờ ẩn vi phạm của ADMIN.
    public void unhideByAdmin() {
        if (deleted) {
            throw new IllegalStateException(
                    "Deleted listing cannot be moderated"
            );
        }
        this.adminHidden = false;
    }

    public void markSoldOutsideApp() {
        if (deleted
                || adminHidden
                || status != ListingStatus.AVAILABLE
                || hiddenReasonType != null) {
            throw new IllegalStateException(
                    "Listing cannot be marked as sold outside app"
            );
        }
        this.status = ListingStatus.SOLD;
        this.hiddenReasonType = null;
    }

}