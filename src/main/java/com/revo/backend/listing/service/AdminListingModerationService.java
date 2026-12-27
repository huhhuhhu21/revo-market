package com.revo.backend.listing.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.dto.AdminHideListingRequest;
import com.revo.backend.listing.dto.AdminHideListingResponse;
import com.revo.backend.listing.dto.AdminListingDetailResponse;
import com.revo.backend.listing.dto.AdminListingPageResponse;
import com.revo.backend.listing.dto.AdminUnhideListingRequest;
import com.revo.backend.listing.dto.AdminUnhideListingResponse;
import com.revo.backend.listing.dto.ListingDetailResponse;
import com.revo.backend.listing.entity.ListingImage;
import com.revo.backend.listing.entity.ListingModeration;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingModerationRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.listing.repository.ListingSpecifications;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminListingModerationService {

    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final ListingImageRepository imageRepository;
    private final ListingModerationRepository moderationRepository;
    private final OrderRepository orderRepository;
    private final ListingTransactionEffectService effectService;
    private final NotificationRepository notificationRepository;
    private final MediaService mediaService;

    public AdminListingModerationService(
            UserRepository userRepository,
            ListingRepository listingRepository,
            ListingImageRepository imageRepository,
            ListingModerationRepository moderationRepository,
            OrderRepository orderRepository,
            ListingTransactionEffectService effectService,
            NotificationRepository notificationRepository,
            MediaService mediaService
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.imageRepository = imageRepository;
        this.moderationRepository = moderationRepository;
        this.orderRepository = orderRepository;
        this.effectService = effectService;
        this.notificationRepository = notificationRepository;
        this.mediaService = mediaService;
    }

    // =========================================================================
    // E09 — GET /api/v1/admin/listings (Danh sách bài phục vụ kiểm duyệt)
    // =========================================================================
    @Transactional(readOnly = true)
    public AdminListingPageResponse getAdminListings(
            Long adminId,
            String rawSellerId,
            String rawStatus,
            String rawAdminHidden,
            String rawIncludeDeleted,
            int page,
            int size
    ) {
        requireActiveAdmin(adminId);

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        // Parse và kiểm tra từng bộ lọc query
        Long sellerId = parseOptionalPositiveId(rawSellerId, ErrorCode.INVALID_FILTER);
        ListingStatus status = parseOptionalStatus(rawStatus);
        Boolean adminHidden = parseOptionalBoolean(rawAdminHidden);
        boolean includeDeleted = Boolean.TRUE.equals(
                parseOptionalBoolean(rawIncludeDeleted)
        );

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        Page<ProductListing> result = listingRepository.findAll(
                ListingSpecifications.adminListings(
                        sellerId,
                        status,
                        adminHidden,
                        includeDeleted
                ),
                pageable
        );

        List<Long> listingIds = result.getContent()
                .stream()
                .map(ProductListing::getId)
                .toList();

        if (listingIds.isEmpty()) {
            return new AdminListingPageResponse(
                    List.of(),
                    result.getNumber(),
                    result.getSize(),
                    result.getTotalElements(),
                    result.hasNext()
            );
        }

        // Nạp ảnh bìa theo lô cho cả trang, dùng HashMap bỏ qua URL null để tránh NPE
        Map<Long, String> thumbnails = new HashMap<>();
        for (ListingImage img : imageRepository.findCoverImages(listingIds)) {
            if (thumbnails.containsKey(img.getListingId())) {
                continue;
            }
            String url = mediaService.presignImageUrl(img.getImageUrl());
            if (url != null) {
                thumbnails.put(img.getListingId(), url);
            }
        }

        // Nạp bản ghi kiểm duyệt mới nhất theo lô cho cả trang (không tải cả lịch sử)
        Map<Long, ListingModeration> latestModerations =
                moderationRepository.findLatestByListingIds(listingIds)
                        .stream()
                        .collect(Collectors.toMap(
                                m -> m.getListing().getId(),
                                m -> m,
                                (first, ignored) -> first
                        ));

        List<AdminListingPageResponse.AdminListingItem> items =
                result.getContent()
                        .stream()
                        .map(listing -> toAdminListingItem(
                                listing,
                                thumbnails.get(listing.getId()),
                                latestModerations.get(listing.getId())
                        ))
                        .toList();

        return new AdminListingPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    // =========================================================================
    // E10 — GET /api/v1/admin/listings/{listingId} (Chi tiết bài kiểm duyệt)
    // =========================================================================
    @Transactional(readOnly = true)
    public AdminListingDetailResponse getAdminListingDetail(
            Long adminId,
            String rawListingId
    ) {
        requireActiveAdmin(adminId);
        Long listingId = parseListingId(rawListingId);

        ProductListing listing = listingRepository
                .findById(listingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));

        // Lấy toàn bộ ảnh hiện hành của bài, lọc bỏ ảnh có presigned URL null
        List<ListingDetailResponse.ImageInfo> images =
                imageRepository.findByListing_IdOrderBySortOrderAsc(listingId)
                        .stream()
                        .map(img -> {
                            String presignedUrl = mediaService.presignImageUrl(img.getImageUrl());
                            return presignedUrl == null
                                    ? null
                                    : new ListingDetailResponse.ImageInfo(
                                            img.getId(),
                                            presignedUrl,
                                            img.getSortOrder()
                                    );
                        })
                        .filter(Objects::nonNull)
                        .toList();

        // Lấy toàn bộ lịch sử ẩn / gỡ ẩn theo thứ tự mới nhất trước
        List<AdminHideListingResponse.CurrentModeration> history =
                moderationRepository
                        .findByListing_IdOrderByCreatedAtDescIdDesc(listingId)
                        .stream()
                        .map(AdminListingModerationService::toModerationDto)
                        .toList();

        AdminHideListingResponse.CurrentModeration currentModeration =
                history.isEmpty() ? null : history.get(0);

        User seller = listing.getSeller();
        boolean canHide = !listing.isDeleted() && !listing.isAdminHidden();
        boolean canUnhide = !listing.isDeleted() && listing.isAdminHidden();

        return new AdminListingDetailResponse(
                listing.getId(),
                new AdminListingDetailResponse.SellerSummary(
                        seller.getId(),
                        seller.getFullName(),
                        seller.getAvatarUrl(),
                        seller.getStatus().name()
                ),
                new ListingDetailResponse.CategoryInfo(
                        listing.getCategory().getId(),
                        listing.getCategory().getName(),
                        listing.getCategory().getStatus()
                ),
                listing.getTitle(),
                listing.getDescription(),
                listing.getListedPrice(),
                listing.getItemCondition(),
                listing.getConditionGrade(),
                listing.getBrand(),
                listing.getWarrantyType(),
                listing.getWarrantyUntil(),
                listing.getIncludedAccessories(),
                listing.isHasDefects(),
                listing.getKnownDefects(),
                listing.isAllowNegotiation(),
                listing.getProvince(),
                listing.getWard(),
                listing.getPickupAddressLine(),
                images,
                mediaService.presignVideoUrl(listing.getVideoUrl()),
                listing.getStatus(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                currentModeration,
                history,
                canHide,
                canUnhide,
                utc(listing.getCreatedAt()),
                utc(listing.getUpdatedAt())
        );
    }

    // =========================================================================
    // E11 — POST /api/v1/admin/listings/{listingId}/hide (Đã có sẵn)
    // =========================================================================
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminHideListingResponse hide(
            Long adminId,
            String rawListingId,
            AdminHideListingRequest request
    ) {
        Long listingId = parseListingId(rawListingId);
        if (request == null
                || request.reason() == null
                || request.reason().isBlank()) {
            throw new BusinessException(
                    ErrorCode.MODERATION_REASON_REQUIRED
            );
        }
        String reason = request.reason().trim();
        if (reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        User admin = requireActiveAdmin(adminId);

        List<OrderStatus> moderationStatuses = List.of(
                OrderStatus.PENDING_PICKUP,
                OrderStatus.IN_TRANSIT,
                OrderStatus.DELIVERED,
                OrderStatus.PENDING_PAYMENT
        );

        List<Long> orderIds =
                orderRepository.findModerationOrderIds(
                        listingId,
                        moderationStatuses
                );
        if (orderIds.size() > 1) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }
        Order order = null;
        if (!orderIds.isEmpty()) {
            order = orderRepository
                    .findByIdForUpdate(orderIds.get(0))
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.MODERATION_CONCURRENT_CHANGE
                    ));
        }

        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ALREADY_DELETED
            );
        }

        // Chống TOCTOU dưới READ_COMMITTED: truy vấn lại đơn đang mở sau khi đã khóa listing
        // để phát hiện đơn mới vừa được tạo hoặc đơn cũ bị hủy và thay bằng đơn mới.
        List<Long> latestOrderIds =
                orderRepository.findModerationOrderIds(
                        listingId,
                        moderationStatuses
                );
        if (latestOrderIds.size() > 1) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }
        Long lockedOrderId = order == null ? null : order.getId();
        Long latestOrderId = latestOrderIds.isEmpty() ? null : latestOrderIds.get(0);
        if (!Objects.equals(lockedOrderId, latestOrderId)) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }

        if (order == null
                && listing.getStatus()
                == ListingStatus.IN_TRANSACTION) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }
        if (listing.isAdminHidden()) {
            ListingModeration previous = moderationRepository
                    .findTopByListing_IdOrderByCreatedAtDescIdDesc(
                            listingId
                    )
                    .orElseThrow(() -> new IllegalStateException(
                            "Missing moderation history"
                    ));
            if ("HIDE".equals(previous.getAction())
                    && reason.equals(previous.getReason())) {
                boolean returnShippingPending = order != null
                        && order.getStatus() == OrderStatus.IN_TRANSIT
                        && !orderRepository.findCancellationRequests(order.getId()).isEmpty();
                return buildHideResponse(
                        listing,
                        previous,
                        new ListingTransactionEffectService.Effects(
                                0, false, returnShippingPending
                        )
                );
            }
            throw new BusinessException(
                    ErrorCode.LISTING_ALREADY_ADMIN_HIDDEN
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        listing.hideByAdmin();
        String systemReason =
                "Bài đăng bị ADMIN ẩn vì vi phạm.";
        ListingTransactionEffectService.Effects effects =
                effectService.applyLocked(
                        listing,
                        order,
                        systemReason,
                        now
                );

        listingRepository.saveAndFlush(listing);
        ListingModeration moderation =
                moderationRepository.saveAndFlush(
                        ListingModeration.hide(
                                listing,
                                admin,
                                reason,
                                now
                        )
                );

        notificationRepository.save(
                Notification.listingAdminHidden(
                        listing.getSeller(),
                        listingId
                )
        );

        return buildHideResponse(
                listing,
                moderation,
                effects
        );
    }

    // =========================================================================
    // E12 — POST /api/v1/admin/listings/{listingId}/unhide (Gỡ ẩn vi phạm)
    // =========================================================================
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminUnhideListingResponse unhide(
            Long adminId,
            String rawListingId,
            AdminUnhideListingRequest request
    ) {
        Long listingId = parseListingId(rawListingId);

        if (request == null
                || request.reason() == null
                || request.reason().isBlank()) {
            throw new BusinessException(
                    ErrorCode.MODERATION_REASON_REQUIRED
            );
        }
        String reason = request.reason().trim();
        if (reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        User admin = requireActiveAdmin(adminId);

        // 1. Khóa bài đăng trước khi kiểm tra cờ kiểm duyệt
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        // 2. Không kiểm duyệt bài đã xóa logic
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ALREADY_DELETED
            );
        }

        // 3. Nếu bài hiện không bị ẩn ADMIN: kiểm tra xem có phải retry cùng lý do không
        if (!listing.isAdminHidden()) {
            ListingModeration previous = moderationRepository
                    .findTopByListing_IdOrderByCreatedAtDescIdDesc(listingId)
                    .orElse(null);

            if (previous != null
                    && "UNHIDE".equals(previous.getAction())
                    && reason.equals(previous.getReason())) {
                return buildUnhideResponse(listing, previous);
            }
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_ADMIN_HIDDEN
            );
        }

        // 4. Gỡ cờ ẩn ADMIN; giữ nguyên status và hiddenReasonType của bài
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        listing.unhideByAdmin();
        listingRepository.saveAndFlush(listing);

        // 5. Ghi nhật ký kiểm duyệt UNHIDE trong cùng transaction
        ListingModeration moderation = moderationRepository.saveAndFlush(
                ListingModeration.unhide(
                        listing,
                        admin,
                        reason,
                        now
                )
        );

        // 6. Gửi thông báo trong ứng dụng cho người bán
        notificationRepository.save(
                Notification.listingAdminUnhidden(
                        listing.getSeller(),
                        listingId
                )
        );

        return buildUnhideResponse(listing, moderation);
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private User requireActiveAdmin(Long adminId) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return admin;
    }

    private static AdminListingPageResponse.AdminListingItem toAdminListingItem(
            ProductListing listing,
            String thumbnailUrl,
            ListingModeration latestModeration
    ) {
        return new AdminListingPageResponse.AdminListingItem(
                listing.getId(),
                listing.getSeller().getId(),
                listing.getSeller().getFullName(),
                listing.getTitle(),
                listing.getListedPrice(),
                listing.getItemCondition(),
                new ListingDetailResponse.CategoryInfo(
                        listing.getCategory().getId(),
                        listing.getCategory().getName(),
                        listing.getCategory().getStatus()
                ),
                listing.getProvince(),
                listing.getWard(),
                thumbnailUrl,
                listing.getStatus(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                latestModeration == null ? null : toModerationDto(latestModeration),
                utc(listing.getCreatedAt()),
                utc(listing.getUpdatedAt())
        );
    }

    private static AdminHideListingResponse buildHideResponse(
            ProductListing listing,
            ListingModeration moderation,
            ListingTransactionEffectService.Effects effects
    ) {
        return new AdminHideListingResponse(
                listing.getId(),
                listing.getSeller().getId(),
                listing.getTitle(),
                listing.getStatus(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                toModerationDto(moderation),
                effects.endedRequests(),
                effects.canceledOrder(),
                effects.returnShippingPending()
        );
    }

    private static AdminUnhideListingResponse buildUnhideResponse(
            ProductListing listing,
            ListingModeration moderation
    ) {
        // Bài chỉ hiện lại ở trang tìm kiếm công khai nếu thỏa đồng thời mọi điều kiện
        boolean publiclyVisible = !listing.isDeleted()
                && !listing.isAdminHidden()
                && listing.getStatus() == ListingStatus.AVAILABLE
                && listing.getHiddenReasonType() == null
                && listing.getSeller().getStatus() == User.Status.ACTIVE;

        return new AdminUnhideListingResponse(
                listing.getId(),
                listing.getSeller().getId(),
                listing.getTitle(),
                listing.getStatus(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                publiclyVisible,
                toModerationDto(moderation)
        );
    }

    private static AdminHideListingResponse.CurrentModeration toModerationDto(
            ListingModeration moderation
    ) {
        return new AdminHideListingResponse.CurrentModeration(
                moderation.getId(),
                moderation.getAction(),
                moderation.getReason(),
                moderation.getAdmin().getId(),
                utc(moderation.getCreatedAt())
        );
    }

    private static Long parseListingId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_LISTING_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.INVALID_LISTING_ID);
    }

    private static Long parseOptionalPositiveId(String raw, ErrorCode errorCode) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if (!value.matches("[0-9]+")) {
            throw new BusinessException(errorCode);
        }
        try {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(errorCode);
    }

    private static ListingStatus parseOptionalStatus(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return ListingStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_FILTER);
        }
    }

    private static Boolean parseOptionalBoolean(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> throw new BusinessException(ErrorCode.INVALID_FILTER);
        };
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}