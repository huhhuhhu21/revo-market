package com.revo.backend.listing.service;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.listing.dto.*;
import com.revo.backend.listing.entity.*;
import com.revo.backend.listing.repository.*;
import com.revo.backend.location.entity.ServiceWard;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ListingService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;
    private static final long MAX_LISTED_PRICE = 100_000_000_000L;

    private final ListingRepository listingRepository;
    private final ListingImageRepository imageRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final MediaService mediaService;
    private final EntityManager entityManager;

    private final PurchaseRequestRepository purchaseRequestRepository;
    private final NotificationRepository notificationRepository;
    private final LocationService locationService;
    private final ContactLeakFilter contactLeakFilter;
    private final OrderRepository orderRepository;

    public ListingService(
            ListingRepository listingRepository,
            ListingImageRepository imageRepository,
            UserRepository userRepository,
            CategoryRepository categoryRepository,
            MediaService mediaService,
            EntityManager entityManager,
            PurchaseRequestRepository purchaseRequestRepository,
            NotificationRepository notificationRepository,
            LocationService locationService,
            ContactLeakFilter contactLeakFilter,
            OrderRepository orderRepository
    ) {
        this.listingRepository = listingRepository;
        this.imageRepository = imageRepository;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.mediaService = mediaService;
        this.entityManager = entityManager;
        this.purchaseRequestRepository = purchaseRequestRepository;
        this.notificationRepository = notificationRepository;
        this.locationService = locationService;
        this.contactLeakFilter = contactLeakFilter;
        this.orderRepository = orderRepository;
    }

    @Transactional(readOnly = true)
    public ListingSearchResponse search(ListingSearchRequest request) {

        int size = parseSize(request.size());
        int page = parsePage(request.page(), size);

        String keyword = optionalText(request.q(), 100);

        Long categoryId = positiveLong(
                request.categoryId(), ErrorCode.INVALID_FILTER
        );

        Long minPrice = positiveLong(
                request.minPrice(), ErrorCode.INVALID_PRICE_RANGE
        );

        Long maxPrice = positiveLong(
                request.maxPrice(), ErrorCode.INVALID_PRICE_RANGE
        );

        if (minPrice != null && maxPrice != null
                && minPrice > maxPrice) {
            throw new BusinessException(
                    ErrorCode.INVALID_PRICE_RANGE
            );
        }

        ItemCondition condition = parseCondition(request.condition());
        String province = optionalText(request.province(), 100);
        String ward = optionalText(request.ward(), 100);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        Page<ProductListing> result = listingRepository.findAll(
                ListingSpecifications.publiclyVisible(
                        keyword, categoryId, minPrice, maxPrice,
                        condition, province, ward
                ),
                pageable
        );

        List<Long> ids = result.getContent()
                .stream()
                .map(ProductListing::getId)
                .toList();

        Map<Long, String> thumbnails = loadCoverThumbnails(ids);

        List<ListingSearchResponse.ListingCard> items =
                result.getContent()
                        .stream()
                        .map(listing -> toCard(
                                listing,
                                thumbnails.get(listing.getId())
                        ))
                        .toList();

        return new ListingSearchResponse(
                items,
                page,
                size,
                result.getTotalElements(),
                result.hasNext()
        );
    }

    /**
     * Nạp ảnh bìa theo lô và bỏ qua giá trị URL null để tránh NullPointerException khi gom Map.
     */
    private Map<Long, String> loadCoverThumbnails(List<Long> listingIds) {
        if (listingIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> thumbnails = new HashMap<>();
        for (ListingImage image : imageRepository.findCoverImages(listingIds)) {
            if (thumbnails.containsKey(image.getListingId())) {
                continue;
            }
            String url = mediaService.presignImageUrl(image.getImageUrl());
            if (url != null) {
                thumbnails.put(image.getListingId(), url);
            }
        }
        return thumbnails;
    }

    private ListingSearchResponse.ListingCard toCard(
            ProductListing listing,
            String thumbnailUrl
    ) {
        return new ListingSearchResponse.ListingCard(
                listing.getId(),
                listing.getTitle(),
                listing.getListedPrice(),
                listing.getItemCondition(),
                listing.getConditionGrade(),
                listing.getBrand(),
                listing.isAllowNegotiation(),
                new ListingSearchResponse.CategoryCard(
                        listing.getCategory().getId(),
                        listing.getCategory().getName()
                ),
                listing.getProvince(),
                listing.getWard(),
                thumbnailUrl,
                listing.getStatus(),
                listing.getCreatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    private static int parseSize(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PAGE_SIZE;
        }
        try {
            int size = Integer.parseInt(raw.trim());
            if (size < 1 || size > MAX_PAGE_SIZE) {
                throw new NumberFormatException();
            }
            return size;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }
    }

    private static int parsePage(String raw, int size) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            int page = Integer.parseInt(raw.trim());
            if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
                throw new NumberFormatException();
            }
            return page;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }
    }

    private static Long positiveLong(
            String raw,
            ErrorCode errorCode
    ) {
        if (raw == null) {
            return null;
        }

        try {
            long value = Long.parseLong(raw.trim());

            if (value <= 0) {
                throw new NumberFormatException();
            }

            return value;
        } catch (NumberFormatException ex) {
            throw new BusinessException(errorCode);
        }
    }

    private static ItemCondition parseCondition(String raw) {
        if (raw == null) {
            return null;
        }

        try {
            return ItemCondition.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static String optionalText(String raw, int maxLength) {
        if (raw == null) {
            return null;
        }

        String normalized = raw.trim();

        if (normalized.length() > maxLength) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }

        return normalized.isEmpty() ? null : normalized;
    }

    @Transactional(readOnly = true)
    public ListingDetailResponse getDetail(
            String rawListingId,
            Long viewerId
    ) {
        // 1. Kiểm tra ID.
        Long listingId = parseListingId(rawListingId);

        // 2. Tìm bài đăng.
        ProductListing listing = listingRepository
                .findById(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        // 3. Bài đã xóa logic không được xem qua B03.
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }

        User seller = listing.getSeller();

        boolean isOwner = viewerId != null
                && viewerId.equals(seller.getId());

        // 4. Kiểm tra bài đủ điều kiện công khai.
        boolean publicVisible =
                !listing.isAdminHidden()
                        && seller.getStatus() == User.Status.ACTIVE
                        && (
                        listing.getStatus() == ListingStatus.AVAILABLE
                                || listing.getStatus() == ListingStatus.SOLD
                );

        // 5. Kiểm tra người mua của đơn đang xử lý.
        boolean isRelatedBuyer = false;

        boolean viewableOrderStatus =
                listing.getStatus() == ListingStatus.IN_TRANSACTION
                        || listing.getStatus() == ListingStatus.SOLD;

        if (!isOwner
                && !publicVisible
                && !listing.isAdminHidden()
                && viewableOrderStatus
                && viewerId != null) {

            isRelatedBuyer =
                    listingRepository.countViewableOrdersForBuyer(
                            listingId,
                            viewerId
                    ) > 0;
        }

        // 5b. ADMIN ACTIVE được phép xem chi tiết bài chưa xóa (kể cả bài bị ẩn hoặc không công khai).
        boolean isActiveAdmin = false;
        if (!isOwner && !publicVisible && !isRelatedBuyer && viewerId != null) {
            isActiveAdmin = userRepository.findById(viewerId)
                    .map(u -> u.getRole() == User.Role.ADMIN && u.getStatus() == User.Status.ACTIVE)
                    .orElse(false);
        }

        // 6. Không đủ quyền thì trả 404.
        if (!isOwner && !publicVisible && !isRelatedBuyer && !isActiveAdmin) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }

        // 7. Lấy hình ảnh (bỏ qua ảnh có URL presign null để tránh phần tử null trong JSON).
        List<ListingDetailResponse.ImageInfo> images =
                imageRepository
                        .findByListing_IdOrderBySortOrderAsc(listingId)
                        .stream()
                        .map(image -> {
                            String presignedUrl = mediaService.presignImageUrl(image.getImageUrl());
                            return presignedUrl == null
                                    ? null
                                    : new ListingDetailResponse.ImageInfo(
                                            image.getId(),
                                            presignedUrl,
                                            image.getSortOrder()
                                    );
                        })
                        .filter(Objects::nonNull)
                        .toList();

        // 8. Chỉ tính quyền quản lý khi là chủ bài.
        OwnerActions actions = isOwner
                ? resolveOwnerActions(listing)
                : null;

        // 8b. Tóm tắt uy tín phía người bán cho B03 (không kèm phoneVerified).
        OrderRepository.UserReputationCounts sellerCounts =
                orderRepository.findUserReputationCounts(seller.getId());
        PublicUserProfileResponse.SellerReputation sellerReputation =
                PublicUserProfileResponse.ReputationSummary.fromCounts(
                        sellerCounts.completedSalesCount(),
                        sellerCounts.returnedSalesCount(),
                        sellerCounts.sellerFaultCanceledCount(),
                        sellerCounts.completedPurchasesCount(),
                        sellerCounts.deliveryFailedCount(),
                        sellerCounts.buyerFaultCanceledCount()
                ).seller();

        // 8c. Kiểm tra người xem hiện tại có yêu cầu mua PENDING còn hạn trên bài này không.
        Long myPendingPurchaseRequestId = null;
        if (!isOwner
                && viewerId != null
                && listing.getStatus() == ListingStatus.AVAILABLE) {
            List<Long> pendingIds = purchaseRequestRepository.findActivePendingIdsForBuyer(
                    listingId,
                    viewerId,
                    PurchaseRequestStatus.PENDING,
                    LocalDateTime.now(ZoneOffset.UTC)
            );
            if (!pendingIds.isEmpty()) {
                myPendingPurchaseRequestId = pendingIds.get(0);
            }
        }

        // 9. Chuyển Entity sang DTO.
        return new ListingDetailResponse(
                listing.getId(),

                new ListingDetailResponse.SellerInfo(
                        seller.getId(),
                        seller.getFullName(),
                        seller.getAvatarUrl(),
                        seller.getCreatedAt() == null
                                ? null
                                : seller.getCreatedAt().atOffset(ZoneOffset.UTC),
                        sellerReputation,
                        seller.getStatus().name(),
                        seller.getStatus() == User.Status.RESTRICTED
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
                (isOwner || isActiveAdmin) ? listing.getPickupAddressLine() : null,
                listing.getStatus(),
                images,
                mediaService.presignVideoUrl(listing.getVideoUrl()),

                listing.getCreatedAt().atOffset(ZoneOffset.UTC),
                listing.getUpdatedAt().atOffset(ZoneOffset.UTC),

                myPendingPurchaseRequestId,

                isOwner ? listing.getHiddenReasonType() : null,
                isOwner ? listing.isAdminHidden() : null,
                isOwner ? listing.isDeleted() : null,

                isOwner ? actions.canEdit() : null,
                isOwner ? actions.canHide() : null,
                isOwner ? actions.canRestore() : null,
                isOwner ? actions.canDelete() : null,
                isOwner ? actions.canMarkSold() : null,
                isOwner ? actions.lockReason() : null
        );
    }
    private static Long parseListingId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_LISTING_ID
            );
        }

        try {
            long id = Long.parseLong(raw);

            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }

        throw new BusinessException(
                ErrorCode.INVALID_LISTING_ID
        );
    }
    private record OwnerActions(
            boolean canEdit,
            boolean canHide,
            boolean canRestore,
            boolean canDelete,
            boolean canMarkSold,
            String lockReason
    ) {}


    private OwnerActions resolveOwnerActions(
            ProductListing listing
    ) {
        return resolveOwnerActions(
                listing,
                listingRepository.countPendingRequests(
                        listing.getId()
                ) > 0,
                listingRepository.countActiveOrders(
                        listing.getId()
                ) > 0
        );
    }

    private OwnerActions resolveOwnerActions(
            ProductListing listing,
            boolean hasPending,
            boolean hasActiveOrder
    ) {
        boolean activeSeller =
                listing.getSeller().getStatus()
                        == User.Status.ACTIVE;

        boolean adminHidden = listing.isAdminHidden();

        boolean unlocked =
                activeSeller
                        && !adminHidden
                        && !hasPending
                        && !hasActiveOrder;


        boolean available =
                listing.getStatus() == ListingStatus.AVAILABLE;

        boolean hidden =
                listing.getStatus() == ListingStatus.HIDDEN;

        boolean restorableReason = hidden
                && (
                "SELLER".equals(listing.getHiddenReasonType())
                        || "RETURNED".equals(listing.getHiddenReasonType())
        );

        boolean hasContactPhone = listing.getSeller().hasVerifiedPhone();

        boolean categoryActive =
                listing.getCategory().getStatus()
                        == CategoryStatus.ACTIVE;

        boolean canEdit =
                unlocked
                        && (available || restorableReason)
                        && listing.getSeller().isEmailVerified()
                        && hasContactPhone;

        boolean canHide =
                unlocked && available;


        boolean canRestore =
                unlocked
                        && restorableReason
                        && listing.getSeller().isEmailVerified()
                        && hasContactPhone
                        && categoryActive;


        // Tách riêng canDelete khỏi canEdit: chủ bài vẫn được xóa bài dù chưa cập nhật SĐT
        boolean canDelete =
                unlocked && (available || restorableReason);

        // Có thể kết thúc yêu cầu PENDING khi mark-sold.
        boolean canMarkSold =
                activeSeller
                        && !adminHidden
                        && !hasActiveOrder
                        && available;

        String lockReason = null;

        if (adminHidden) {
            lockReason = "Bài đăng đang bị ADMIN ẩn.";
        } else if (!activeSeller) {
            lockReason = "Tài khoản không đủ quyền thao tác.";
        } else if (hasPending || hasActiveOrder) {
            lockReason = "Bài đang có yêu cầu mua hoặc đơn xử lý.";
        } else if (listing.getStatus() == ListingStatus.SOLD) {
            lockReason = "Bài đã bán không thể chỉnh sửa.";
        } else if ((available || restorableReason) && !listing.getSeller().isEmailVerified()) {
            lockReason = "Tài khoản chưa xác minh email.";
        } else if ((available || restorableReason) && !hasContactPhone) {
            lockReason = "Vui lòng xác minh số điện thoại liên hệ.";
        } else if (restorableReason && !categoryActive) {
            lockReason = "Danh mục đã ngừng hoạt động.";
        }

        return new OwnerActions(
                canEdit,
                canHide,
                canRestore,
                canDelete,
                canMarkSold,
                lockReason
        );
    }

    @Transactional
    public ListingDetailResponse create(
            Long sellerId,
            CreateListingRequest request
    ) {
        // 1. Khóa người bán để tránh hai request
        // cùng sử dụng một uploadToken.
        User seller = userRepository
                .findByIdForUpdate(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (seller.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (seller.getStatus() != User.Status.ACTIVE
                || !seller.isEmailVerified()) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        // Yêu cầu SĐT đã xác minh OTP (A12–A13) trước khi đăng bài.
        if (!seller.hasVerifiedPhone()) {
            throw new BusinessException(
                    ErrorCode.CONTACT_PHONE_REQUIRED
            );
        }

        // 2. Kiểm tra danh mục.
        Category category = categoryRepository
                .findByIdForListing(request.categoryId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CATEGORY_NOT_FOUND
                ));

        if (category.getStatus() != CategoryStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.CATEGORY_INACTIVE
            );
        }

        // 3. Kiểm tra giá là số nguyên VND dương.
        long price;

        try {
            price = request.listedPrice().longValueExact();

            if (price <= 0 || price > MAX_LISTED_PRICE) {
                throw new ArithmeticException();
            }

        } catch (ArithmeticException ex) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        // 4. Chuẩn hóa các chuỗi, kiểm tra 8 trường mô tả chi tiết, lọc rò rỉ liên hệ/địa chỉ
        //    TRƯỚC khi xác thực ảnh R2, và xác thực địa giới TP.HCM đang phục vụ.
        String title = request.title().trim();
        String description = request.description().trim();

        ConditionGrade conditionGrade = request.conditionGrade();
        if (conditionGrade == null || !isConditionGradeValid(request.itemCondition(), conditionGrade)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String brand = trimToNull(request.brand());
        if (brand != null && brand.length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        WarrantyType warrantyType = request.warrantyType() == null
                ? WarrantyType.NONE
                : request.warrantyType();
        LocalDate warrantyUntil = request.warrantyUntil();
        if (warrantyType == WarrantyType.NONE && warrantyUntil != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (warrantyUntil != null && warrantyUntil.isBefore(LocalDate.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String includedAccessories = trimToNull(request.includedAccessories());
        if (includedAccessories != null && includedAccessories.length() > 500) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        if (request.hasDefects() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        boolean hasDefects = request.hasDefects();
        String knownDefects = trimToNull(request.knownDefects());
        if (knownDefects != null && knownDefects.length() > 500) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (hasDefects && knownDefects == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (!hasDefects && knownDefects != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        boolean allowNegotiation = request.allowNegotiation() == null || request.allowNegotiation();

        contactLeakFilter.validate(title);
        contactLeakFilter.validate(description);
        contactLeakFilter.validate(brand);
        contactLeakFilter.validate(includedAccessories);
        contactLeakFilter.validate(knownDefects);

        ServiceWard canonicalWard = locationService.requireActiveWard(
                request.province(),
                request.ward()
        );
        String province = canonicalWard.getProvince();
        String ward = canonicalWard.getName();

        String pickupAddressLine = trimToNull(request.pickupAddressLine());
        if (pickupAddressLine == null || pickupAddressLine.length() > 255) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // 5. Kiểm tra danh sách ảnh và thứ tự.
        List<CreateListingRequest.ImageInput> images =
                new ArrayList<>(request.images());

        images.sort(
                Comparator.comparing(
                        CreateListingRequest.ImageInput::sortOrder
                )
        );

        for (int i = 0; i < images.size(); i++) {
            if (!Objects.equals(
                    images.get(i).sortOrder(),
                    i + 1
            )) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }
        }

        // 6. Xác minh tất cả token trước khi ghi dữ liệu.
        Set<String> uniqueKeys = new HashSet<>();

        List<MediaService.ListingTicket> tickets =
                new ArrayList<>();

        for (CreateListingRequest.ImageInput image : images) {

            MediaService.ListingTicket ticket =
                    mediaService.validateListingTicket(
                            image.uploadToken(),
                            sellerId
                    );

            if (!uniqueKeys.add(ticket.destinationKey())) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            if (imageRepository.existsByImageUrl(
                    ticket.destinationKey()
            )) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            tickets.add(ticket);
        }

        String rawVideoToken = trimToNull(request.videoUploadToken());
        MediaService.ListingTicket videoTicket = null;
        if (rawVideoToken != null) {
            videoTicket = mediaService.validateListingVideoTicket(rawVideoToken, sellerId);
            if (listingRepository.existsByVideoUrl(videoTicket.destinationKey())) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
        }

        // 7. Tạo bài đăng.
        ProductListing listing = ProductListing.create(
                seller,
                category,
                title,
                description,
                price,
                request.itemCondition(),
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
                pickupAddressLine
        );
        if (videoTicket != null) {
            listing.updateVideoUrl(videoTicket.destinationKey());
        }

        listingRepository.saveAndFlush(listing);

        // 8. Copy từng ảnh và video (nếu có) từ staging sang nơi chính thức.
        List<ListingImage> listingImages =
                new ArrayList<>();

        for (int i = 0; i < tickets.size(); i++) {

            MediaService.ListingTicket ticket = tickets.get(i);

            mediaService.promoteListingImage(ticket);

            listingImages.add(
                    ListingImage.create(
                            listing,
                            ticket.destinationKey(),
                            i + 1
                    )
            );
        }

        if (videoTicket != null) {
            mediaService.promoteListingVideo(videoTicket);
        }

        // 9. Lưu 1–8 ảnh trong cùng transaction với bài.
        imageRepository.saveAllAndFlush(listingImages);

        // 10. Tải lại các thời điểm do MySQL sinh ra.
        entityManager.refresh(listing);

        // 11. Dùng lại DTO B03 để trả chi tiết bài vừa tạo.
        return getDetail(
                listing.getId().toString(),
                sellerId
        );
    }

    @Transactional
    public ListingDetailResponse update(
            Long sellerId,
            String rawListingId,
            JsonNode patch
    ) {
        // 1. Kiểm tra cấu trúc PATCH.
        validatePatchFields(patch);

        Long listingId = parseListingId(rawListingId);

        // 2. Khóa chia sẻ tài khoản (User[S] -> Listing[X]) để đồng bộ với AdminRestrictionService
        //    mà vẫn tương thích với S-lock của INSERT notifications.
        User seller = userRepository
                .findByIdForShare(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (!seller.isEmailVerified()
                || seller.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (!seller.hasVerifiedPhone()) {
            throw new BusinessException(
                    ErrorCode.CONTACT_PHONE_REQUIRED
            );
        }

        // 3. Khóa bài đăng.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }

        if (!listing.getSeller().getId().equals(sellerId)) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        if (listing.isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        // 4. Chỉ AVAILABLE hoặc HIDDEN hợp lệ được sửa.
        boolean editable =
                listing.getStatus() == ListingStatus.AVAILABLE
                        || (
                        listing.getStatus() == ListingStatus.HIDDEN
                                && (
                                "SELLER".equals(listing.getHiddenReasonType())
                                        || "RETURNED".equals(listing.getHiddenReasonType())
                        )
                );

        if (!editable) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_EDITABLE
            );
        }

        // 5. Chốt yêu cầu đã quá hạn trước, rồi kiểm tra yêu cầu mua / đơn đang xử lý.
        purchaseRequestRepository.expirePendingForListing(
                listingId,
                LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS)
        );
        if (listingRepository.countPendingRequests(listingId) > 0
                || listingRepository.countActiveOrders(listingId) > 0) {
            throw new BusinessException(
                    ErrorCode.LISTING_LOCKED
            );
        }

        // 6. Kiểm tra dữ liệu thay đổi và lọc rò rỉ liên hệ/địa chỉ trước khi xử lý ảnh R2.
        String title = patchText(patch, "title", 100);
        String description = patchText(patch, "description", 2000);
        if (title != null) {
            contactLeakFilter.validate(title);
        }
        if (description != null) {
            contactLeakFilter.validate(description);
        }
        String patchedProvince = patchText(patch, "province", 100);
        String patchedWard = patchText(patch, "ward", 100);
        String patchedPickupAddressLine = patchText(patch, "pickupAddressLine", 255);

        String province = null;
        String ward = null;
        // Chỉ xác thực địa giới mới khi cặp hiệu lực thay đổi so với bài hiện tại,
        // tránh chặn sửa bài cũ nếu phường/xã trước đó bị tắt phục vụ về sau.
        if (patch.has("province") || patch.has("ward")) {
            String effectiveProvince = patchedProvince != null
                    ? patchedProvince
                    : listing.getProvince();
            String effectiveWard = patchedWard != null
                    ? patchedWard
                    : listing.getWard();

            boolean locationChanged =
                    !Objects.equals(
                            LocationService.normalizeLocationName(effectiveProvince),
                            LocationService.normalizeLocationName(listing.getProvince())
                    )
                    || !Objects.equals(
                            LocationService.normalizeLocationName(effectiveWard),
                            LocationService.normalizeLocationName(listing.getWard())
                    );

            if (locationChanged) {
                ServiceWard canonicalWard = locationService.requireActiveWard(
                        effectiveProvince,
                        effectiveWard
                );
                province = canonicalWard.getProvince();
                ward = canonicalWard.getName();
            }
        }

        Long price = patchPositiveLong(
                patch, "listedPrice"
        );
        if (price != null && price > MAX_LISTED_PRICE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        ItemCondition condition = patchCondition(patch);

        // 6b. Hợp nhất và kiểm tra 8 trường mô tả chi tiết với dữ liệu hiện tại của bài đăng.
        ItemCondition effectiveCondition = condition != null ? condition : listing.getItemCondition();
        ConditionGrade effectiveGrade = patch.has("conditionGrade")
                ? patchConditionGrade(patch)
                : listing.getConditionGrade();
        if (effectiveGrade != null && !isConditionGradeValid(effectiveCondition, effectiveGrade)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        boolean brandPatched = patch.has("brand");
        String effectiveBrand = brandPatched
                ? patchNullableText(patch.get("brand"), 80)
                : listing.getBrand();

        WarrantyType effectiveWarrantyType = patch.has("warrantyType")
                ? patchWarrantyType(patch)
                : (listing.getWarrantyType() == null ? WarrantyType.NONE : listing.getWarrantyType());
        boolean warrantyUntilPatched = patch.has("warrantyUntil");
        LocalDate effectiveWarrantyUntil;
        if (warrantyUntilPatched) {
            effectiveWarrantyUntil = patchNullableDate(patch.get("warrantyUntil"));
        } else if (effectiveWarrantyType == WarrantyType.NONE) {
            // Đổi bảo hành về NONE mà không gửi warrantyUntil -> tự động xóa ngày hết hạn cũ.
            effectiveWarrantyUntil = null;
        } else {
            effectiveWarrantyUntil = listing.getWarrantyUntil();
        }
        if (effectiveWarrantyType == WarrantyType.NONE && effectiveWarrantyUntil != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (warrantyUntilPatched
                && effectiveWarrantyUntil != null
                && effectiveWarrantyUntil.isBefore(LocalDate.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        boolean accessoriesPatched = patch.has("includedAccessories");
        String effectiveIncludedAccessories = accessoriesPatched
                ? patchNullableText(patch.get("includedAccessories"), 500)
                : listing.getIncludedAccessories();

        boolean effectiveHasDefects = patch.has("hasDefects")
                ? patchBoolean(patch, "hasDefects")
                : listing.isHasDefects();
        boolean knownDefectsPatched = patch.has("knownDefects");
        String effectiveKnownDefects;
        if (knownDefectsPatched) {
            effectiveKnownDefects = patchNullableText(patch.get("knownDefects"), 500);
        } else if (!effectiveHasDefects) {
            // Đổi hasDefects sang false mà không gửi knownDefects -> tự động xóa mô tả lỗi cũ.
            effectiveKnownDefects = null;
        } else {
            effectiveKnownDefects = listing.getKnownDefects();
        }
        if (!effectiveHasDefects && effectiveKnownDefects != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (effectiveHasDefects && effectiveKnownDefects == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        boolean effectiveAllowNegotiation = patch.has("allowNegotiation")
                ? patchBoolean(patch, "allowNegotiation")
                : listing.isAllowNegotiation();

        // Lọc rò rỉ liên hệ/địa chỉ cho các trường text chi tiết có mặt trong patch TRƯỚC resolvePatchImages.
        if (brandPatched && effectiveBrand != null) {
            contactLeakFilter.validate(effectiveBrand);
        }
        if (accessoriesPatched && effectiveIncludedAccessories != null) {
            contactLeakFilter.validate(effectiveIncludedAccessories);
        }
        if (knownDefectsPatched && effectiveKnownDefects != null) {
            contactLeakFilter.validate(effectiveKnownDefects);
        }

        // Chỉ kiểm tra danh mục ACTIVE khi client đổi sang categoryId khác với hiện tại.
        Category category = null;

        if (patch.has("categoryId")) {
            Long newCategoryId = patchPositiveLong(
                    patch, "categoryId"
            );

            category = categoryRepository
                    .findByIdForListing(newCategoryId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.CATEGORY_NOT_FOUND
                    ));

            boolean categoryChanged = !newCategoryId.equals(listing.getCategory().getId());
            if (categoryChanged && category.getStatus() != CategoryStatus.ACTIVE) {
                throw new BusinessException(
                        ErrorCode.CATEGORY_INACTIVE
                );
            }
        }

        // 7. Chuẩn bị danh sách ảnh mới nếu request có images và video mới nếu có videoUploadToken.
        List<SelectedImage> selectedImages = null;

        if (patch.has("images")) {
            selectedImages = resolvePatchImages(
                    listingId,
                    sellerId,
                    patch.get("images")
            );
        }

        boolean videoPatched = patch.has("videoUploadToken");
        MediaService.ListingTicket newVideoTicket = null;
        String newVideoKey = null;
        if (videoPatched) {
            JsonNode videoNode = patch.get("videoUploadToken");
            if (videoNode != null && !videoNode.isNull()) {
                if (!videoNode.isTextual()) {
                    throw new BusinessException(ErrorCode.VALIDATION_ERROR);
                }
                String token = videoNode.textValue().trim();
                if (!token.isEmpty()) {
                    newVideoTicket = mediaService.validateListingVideoTicket(token, sellerId);
                    if (listingRepository.existsByVideoUrl(newVideoTicket.destinationKey())) {
                        throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
                    }
                    newVideoKey = newVideoTicket.destinationKey();
                }
            }
        }

        // 8. Cập nhật nội dung bài.
        listing.applyEditablePatch(
                title,
                description,
                category,
                price,
                condition,
                province,
                ward,
                patchedPickupAddressLine
        );
        listing.applyDetailFields(
                effectiveGrade,
                effectiveBrand,
                effectiveWarrantyType,
                effectiveWarrantyUntil,
                effectiveIncludedAccessories,
                effectiveHasDefects,
                effectiveKnownDefects,
                effectiveAllowNegotiation
        );

        // 9. Chỉ thay ảnh nếu client có gửi images.
        if (selectedImages != null) {

            // Đưa ảnh mới từ staging sang nơi chính thức.
            for (SelectedImage selected : selectedImages) {
                if (selected.newTicket() != null) {
                    mediaService.promoteListingImage(
                            selected.newTicket()
                    );
                }
            }

            // Xóa quan hệ ảnh cũ trước để tránh vi phạm
            // UNIQUE(listing_id, sort_order) khi đổi thứ tự.
            List<ListingImage> oldImages =
                    imageRepository
                            .findByListing_IdOrderBySortOrderAsc(
                                    listingId
                            );

            imageRepository.deleteAll(oldImages);
            imageRepository.flush();

            // Tạo lại danh sách quan hệ ảnh cuối cùng.
            List<ListingImage> replacement = new ArrayList<>();

            for (int i = 0; i < selectedImages.size(); i++) {
                SelectedImage selected = selectedImages.get(i);

                replacement.add(
                        ListingImage.create(
                                listing,
                                selected.imageUrl(),
                                i + 1
                        )
                );
            }

            imageRepository.saveAllAndFlush(replacement);

            // Dọn best-effort các ảnh listings/ cũ không còn được tham chiếu sau khi transaction commit
            Set<String> keptUrls = new HashSet<>();
            for (ListingImage img : replacement) {
                keptUrls.add(img.getImageUrl());
            }
            List<String> removedKeys = oldImages.stream()
                    .map(ListingImage::getImageUrl)
                    .filter(url -> url != null && url.startsWith("listings/") && !keptUrls.contains(url))
                    .distinct()
                    .toList();
            if (!removedKeys.isEmpty() && TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                for (String key : removedKeys) {
                                    mediaService.deleteListingImageBestEffort(key);
                                }
                            }
                        }
                );
            }
        }

        // 9b. Cập nhật hoặc gỡ video bài đăng nếu client có gửi videoUploadToken.
        if (videoPatched) {
            String oldVideoUrl = listing.getVideoUrl();
            if (newVideoTicket != null) {
                mediaService.promoteListingVideo(newVideoTicket);
            }
            listing.updateVideoUrl(newVideoKey);

            // Dọn best-effort video cũ trên R2 sau khi transaction commit nếu bị thay hoặc gỡ.
            if (oldVideoUrl != null
                    && !Objects.equals(oldVideoUrl, newVideoKey)
                    && TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                mediaService.deleteListingVideoBestEffort(oldVideoUrl);
                            }
                        }
                );
            }
        }

        // 10. Lưu và trả kết quả.
        listingRepository.saveAndFlush(listing);
        entityManager.refresh(listing);

        return getDetail(
                listingId.toString(),
                sellerId
        );
    }

    private void validatePatchFields(JsonNode patch) {
        if (patch == null
                || !patch.isObject()
                || patch.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        Set<String> allowedFields = Set.of(
                "title",
                "description",
                "categoryId",
                "listedPrice",
                "itemCondition",
                "conditionGrade",
                "brand",
                "warrantyType",
                "warrantyUntil",
                "includedAccessories",
                "hasDefects",
                "knownDefects",
                "allowNegotiation",
                "province",
                "ward",
                "pickupAddressLine",
                "images",
                "videoUploadToken"
        );

        for (String field : patch.propertyNames()) {
            if (!allowedFields.contains(field)) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR
                );
            }
        }
    }

    private String patchText(
            JsonNode patch,
            String field,
            int maxLength
    ) {
        JsonNode value = patch.get(field);

        if (value == null) {
            return null;
        }

        if (!value.isTextual()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        String normalized = value.textValue().trim();

        if (normalized.isEmpty()
                || normalized.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        return normalized;
    }

    private Long patchPositiveLong(
            JsonNode patch,
            String field
    ) {
        JsonNode value = patch.get(field);

        if (value == null) {
            return null;
        }

        if (!value.isIntegralNumber()
                || !value.canConvertToLong()
                || value.longValue() <= 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        return value.longValue();
    }

    private ItemCondition patchCondition(JsonNode patch) {
        JsonNode value = patch.get("itemCondition");

        if (value == null) {
            return null;
        }

        if (!value.isTextual()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        return switch (value.textValue().trim().toUpperCase(Locale.ROOT)) {
            case "NEW" -> ItemCondition.NEW;
            case "USED" -> ItemCondition.USED;
            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        };
    }

    private static boolean isConditionGradeValid(ItemCondition condition, ConditionGrade grade) {
        if (condition == null || grade == null) {
            return false;
        }
        if (condition == ItemCondition.NEW) {
            return grade == ConditionGrade.UNOPENED;
        }
        return grade != ConditionGrade.UNOPENED;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ConditionGrade patchConditionGrade(JsonNode patch) {
        JsonNode value = patch.get("conditionGrade");
        if (value == null || !value.isTextual()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        try {
            return ConditionGrade.valueOf(value.textValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }

    private WarrantyType patchWarrantyType(JsonNode patch) {
        JsonNode value = patch.get("warrantyType");
        if (value == null || !value.isTextual()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        try {
            return WarrantyType.valueOf(value.textValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }

    private LocalDate patchNullableDate(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String text = value.textValue().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }

    private String patchNullableText(JsonNode value, int maxLength) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String normalized = value.textValue().trim();
        if (normalized.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private boolean patchBoolean(JsonNode patch, String field) {
        JsonNode value = patch.get(field);
        if (value == null || !value.isBoolean()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        return value.booleanValue();
    }
    private record SelectedImage(
            String imageUrl,
            MediaService.ListingTicket newTicket
    ) {}

    private List<SelectedImage> resolvePatchImages(
            Long listingId,
            Long sellerId,
            JsonNode imagesNode
    ) {
        // 1. Kiểm tra số lượng ảnh.
        if (imagesNode == null
                || !imagesNode.isArray()
                || imagesNode.size() < 1
                || imagesNode.size() > 8) {
            throw new BusinessException(
                    ErrorCode.INVALID_IMAGE_SET
            );
        }

        // 2. Lấy các ảnh thực sự thuộc bài đăng.
        Map<Long, ListingImage> existingImages =
                new HashMap<>();

        for (ListingImage image :
                imageRepository
                        .findByListing_IdOrderBySortOrderAsc(
                                listingId
                        )) {
            existingImages.put(
                    image.getId(),
                    image
            );
        }

        Set<Long> usedImageIds = new HashSet<>();
        Set<String> usedNewKeys = new HashSet<>();

        // Mỗi vị trí tương ứng sortOrder từ 1 đến N.
        SelectedImage[] ordered =
                new SelectedImage[imagesNode.size()];

        // 3. Duyệt từng ảnh do client gửi.
        for (JsonNode imageNode : imagesNode) {

            if (!imageNode.isObject()
                    || imageNode.size() != 2) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            boolean hasImageId = imageNode.has("imageId");
            boolean hasUploadToken =
                    imageNode.has("uploadToken");

            // Bắt buộc đúng một trong hai.
            if (hasImageId == hasUploadToken) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            JsonNode orderNode = imageNode.get("sortOrder");

            if (orderNode == null || !orderNode.isInt()) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            int sortOrder = orderNode.intValue();

            if (sortOrder < 1
                    || sortOrder > ordered.length
                    || ordered[sortOrder - 1] != null) {
                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            SelectedImage selected;

            if (hasImageId) {

                // 4A. Giữ một ảnh đã thuộc bài.
                JsonNode idNode = imageNode.get("imageId");

                if (!idNode.isIntegralNumber()
                        || !idNode.canConvertToLong()
                        || idNode.longValue() <= 0) {
                    throw new BusinessException(
                            ErrorCode.INVALID_IMAGE_SET
                    );
                }

                Long imageId = idNode.longValue();

                ListingImage existing =
                        existingImages.get(imageId);

                if (existing == null
                        || !usedImageIds.add(imageId)) {
                    throw new BusinessException(
                            ErrorCode.INVALID_IMAGE_SET
                    );
                }

                selected = new SelectedImage(
                        existing.getImageUrl(),
                        null
                );

            } else {

                // 4B. Thêm ảnh mới đã upload bằng B06.
                JsonNode tokenNode =
                        imageNode.get("uploadToken");

                if (!tokenNode.isTextual()
                        || tokenNode.textValue().isBlank()) {
                    throw new BusinessException(
                            ErrorCode.INVALID_IMAGE_SET
                    );
                }

                MediaService.ListingTicket ticket =
                        mediaService.validateListingTicket(
                                tokenNode.textValue(),
                                sellerId
                        );

                if (!usedNewKeys.add(
                        ticket.destinationKey()
                )) {
                    throw new BusinessException(
                            ErrorCode.INVALID_IMAGE_SET
                    );
                }

                if (imageRepository.existsByImageUrl(
                        ticket.destinationKey()
                )) {
                    throw new BusinessException(
                            ErrorCode.UPLOAD_TOKEN_INVALID
                    );
                }

                selected = new SelectedImage(
                        ticket.destinationKey(),
                        ticket
                );
            }

            ordered[sortOrder - 1] = selected;
        }

        return Arrays.asList(ordered);
    }

    @Transactional
    public void delete(
            Long sellerId,
            String rawListingId
    ) {
        // 1. Kiểm tra listingId.
        Long listingId = parseListingId(rawListingId);

        // 2. Khóa chia sẻ tài khoản người dùng (User[S] -> Listing[X]).
        User seller = userRepository
                .findByIdForShare(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // 3. Khóa bài đăng.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        // 4. Kiểm tra bài đã xóa trước để không lộ bài đã xóa của người khác qua 403 NOT_LISTING_OWNER.
        boolean isOwner = listing.getSeller().getId().equals(sellerId);
        if (listing.isDeleted()) {
            if (isOwner) {
                return;
            }
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }

        // 5. Kiểm tra quyền sở hữu.
        if (!isOwner) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        // 6. Không cho xóa bài đang bị ADMIN ẩn.
        if (listing.isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        // 7. Bài SOLD không thể bị xóa.
        if (listing.getStatus() == ListingStatus.SOLD) {
            throw new BusinessException(
                    ErrorCode.SOLD_LISTING_IMMUTABLE
            );
        }

        // 8. Chỉ cho xóa AVAILABLE hoặc HIDDEN hợp lệ.
        boolean deletable =
                listing.getStatus() == ListingStatus.AVAILABLE
                        || (
                        listing.getStatus() == ListingStatus.HIDDEN
                                && (
                                "SELLER".equals(
                                        listing.getHiddenReasonType()
                                )
                                        || "RETURNED".equals(
                                        listing.getHiddenReasonType()
                                )
                        )
                );

        if (!deletable) {
            throw new BusinessException(
                    ErrorCode.LISTING_LOCKED
            );
        }

        // 9. Chốt yêu cầu đã quá hạn trước, rồi kiểm tra yêu cầu mua và đơn hàng đang xử lý.
        purchaseRequestRepository.expirePendingForListing(
                listingId,
                LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS)
        );
        if (listingRepository.countPendingRequests(listingId) > 0
                || listingRepository.countActiveOrders(listingId) > 0) {

            throw new BusinessException(
                    ErrorCode.LISTING_LOCKED
            );
        }

        // 10. Xóa logic.
        listing.softDelete();

        // 11. Ghi thay đổi vào MySQL.
        listingRepository.saveAndFlush(listing);
    }


    @Transactional(readOnly = true)
    public MyListingsResponse getMyListings(
            Long sellerId,
            String rawPage,
            String rawSize,
            String rawStatus
    ) {
        User seller = userRepository.findById(sellerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        int size = parseSize(rawSize);
        int page = parsePage(rawPage, size);

        ListingStatus status = null;

        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalizedStatus = rawStatus.trim().toUpperCase(Locale.ROOT);
            if (!normalizedStatus.equals("ALL")) {
                try {
                    status = ListingStatus.valueOf(normalizedStatus);
                } catch (IllegalArgumentException ex) {
                    throw new BusinessException(
                            ErrorCode.INVALID_STATUS_FILTER
                    );
                }
            }
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        Page<ProductListing> result = listingRepository.findAll(
                ListingSpecifications.ownedBy(sellerId, status),
                pageable
        );

        List<Long> ids = result.getContent()
                .stream()
                .map(ProductListing::getId)
                .toList();

        if (ids.isEmpty()) {
            return new MyListingsResponse(
                    List.of(),
                    page,
                    size,
                    result.getTotalElements(),
                    result.hasNext()
            );
        }

        Map<Long, String> thumbnails = loadCoverThumbnails(ids);

        Set<Long> pendingIds = new HashSet<>(
                listingRepository.findListingIdsWithPendingRequests(ids)
        );

        Set<Long> activeOrderIds = new HashSet<>(
                listingRepository.findListingIdsWithActiveOrders(ids)
        );

        List<MyListingsResponse.OwnerListingCard> items =
                result.getContent().stream()
                        .map(listing -> {
                            OwnerActions actions = resolveOwnerActions(
                                    listing,
                                    pendingIds.contains(listing.getId()),
                                    activeOrderIds.contains(listing.getId())
                            );

                            return toOwnerCard(
                                    listing,
                                    thumbnails.get(listing.getId()),
                                    actions
                            );
                        })
                        .toList();

        return new MyListingsResponse(
                items,
                page,
                size,
                result.getTotalElements(),
                result.hasNext()
        );
    }

    private MyListingsResponse.OwnerListingCard toOwnerCard(
            ProductListing listing,
            String thumbnailUrl,
            OwnerActions actions
    ) {
        ListingSearchResponse.ListingCard card =
                toCard(listing, thumbnailUrl);

        return new MyListingsResponse.OwnerListingCard(
                card.id(),
                card.title(),
                card.listedPrice(),
                card.itemCondition(),
                card.conditionGrade(),
                card.brand(),
                card.allowNegotiation(),
                card.category(),
                card.province(),
                card.ward(),
                card.thumbnailUrl(),
                card.status(),
                card.createdAt(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                actions.canEdit(),
                actions.canHide(),
                actions.canRestore(),
                actions.canDelete(),
                actions.canMarkSold(),
                actions.lockReason()
        );
    }


    @Transactional(readOnly = true)
    public ListingSearchResponse getSellerPublicListings(
            Long sellerId,
            String rawPage,
            String rawSize,
            String rawStatus
    ) {
        int size = parseSize(rawSize);
        int page = parsePage(rawPage, size);

        ListingStatus status = null;

        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalizedStatus = rawStatus.trim().toUpperCase(Locale.ROOT);
            if (!normalizedStatus.equals("ALL")) {
                if (normalizedStatus.equals("AVAILABLE")) {
                    status = ListingStatus.AVAILABLE;
                } else if (normalizedStatus.equals("SOLD")) {
                    status = ListingStatus.SOLD;
                } else {
                    throw new BusinessException(
                            ErrorCode.INVALID_STATUS_FILTER
                    );
                }
            }
        }

        // Kiểm tra người dùng theo chính sách hồ sơ công khai.
        User seller = userRepository.findById(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.USER_NOT_FOUND
                ));

        if (seller.getRole() != User.Role.USER
                || seller.getStatus()
                == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.USER_NOT_FOUND
            );
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        Page<ProductListing> result = listingRepository.findAll(
                ListingSpecifications.publicSellerListings(
                        sellerId,
                        status
                ),
                pageable
        );

        List<Long> ids = result.getContent()
                .stream()
                .map(ProductListing::getId)
                .toList();

        // Dùng lại cơ chế lấy và ký URL ảnh của B02.
        Map<Long, String> thumbnails = loadCoverThumbnails(ids);

        List<ListingSearchResponse.ListingCard> items =
                result.getContent()
                        .stream()
                        .map(listing -> toCard(
                                listing,
                                thumbnails.get(listing.getId())
                        ))
                        .toList();

        return new ListingSearchResponse(
                items,
                page,
                size,
                result.getTotalElements(),
                result.hasNext()
        );
    }

    @Transactional
    public ListingDetailResponse hide(
            Long sellerId,
            String rawListingId
    ) {
        // 1. Kiểm tra ID bài đăng.
        Long listingId = parseListingId(rawListingId);

        // 2. Khóa chia sẻ tài khoản (User[S] -> Listing[X]).
        User seller = userRepository
                .findByIdForShare(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // 3. Khóa bài đăng để tránh thao tác đồng thời.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        // 4. Kiểm tra bài đã xóa trước để không lộ bài đã xóa của người khác qua 403.
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }

        if (!listing.getSeller().getId().equals(sellerId)) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        if (listing.isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        // 5. Chốt yêu cầu đã quá hạn trước, rồi kiểm tra yêu cầu mua hoặc đơn đang xử lý.
        purchaseRequestRepository.expirePendingForListing(
                listingId,
                LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS)
        );
        boolean hasPendingRequest =
                listingRepository.countPendingRequests(
                        listingId
                ) > 0;

        boolean hasActiveOrder =
                listingRepository.countActiveOrders(
                        listingId
                ) > 0;

        if (hasPendingRequest || hasActiveOrder) {
            throw new BusinessException(
                    ErrorCode.LISTING_LOCKED
            );
        }

        // 6. Retry an toàn: đã tự ẩn thì giữ nguyên.
        if (listing.getStatus() == ListingStatus.HIDDEN
                && "SELLER".equals(
                listing.getHiddenReasonType()
        )) {
            return getDetail(rawListingId, sellerId);
        }

        // 7. Chỉ AVAILABLE mới được chuyển sang HIDDEN.
        if (listing.getStatus() != ListingStatus.AVAILABLE
                || listing.getHiddenReasonType() != null) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_HIDEABLE
            );
        }

        // 8. Chuyển trạng thái bài đăng.
        listing.hideBySeller();

        listingRepository.saveAndFlush(listing);

        // Đọc lại updatedAt do MySQL quản lý.
        entityManager.refresh(listing);

        // 9. Trả DTO chi tiết với quyền của chủ bài.
        return getDetail(rawListingId, sellerId);
    }

    @Transactional
    public ListingDetailResponse restore(
            Long sellerId,
            String rawListingId
    ) {
        // 1. Kiểm tra ID bài đăng.
        Long listingId = parseListingId(rawListingId);

        // 2. Khóa chia sẻ tài khoản (User[S] -> Listing[X]).
        User seller = userRepository
                .findByIdForShare(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // 3. Khóa bài đăng để tránh cập nhật đồng thời.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        // 4. Kiểm tra bài đã xóa trước để không lộ bài đã xóa của người khác qua 403.
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }

        if (!listing.getSeller().getId().equals(sellerId)) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        if (listing.isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        // 5. Nếu đã AVAILABLE, trả lại hiện trạng.
        // Không cập nhật updatedAt khi gọi lại.
        if (listing.getStatus() == ListingStatus.AVAILABLE
                && listing.getHiddenReasonType() == null) {
            return getDetail(rawListingId, sellerId);
        }

        // 6. Chỉ HIDDEN với lý do hợp lệ mới được khôi phục.
        boolean sellerHidden =
                "SELLER".equals(listing.getHiddenReasonType());

        boolean returnedHidden =
                "RETURNED".equals(listing.getHiddenReasonType());

        if (listing.getStatus() != ListingStatus.HIDDEN
                || (!sellerHidden && !returnedHidden)) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_RESTORABLE
            );
        }

        // 7. Kiểm tra điều kiện tài khoản như B07.
        if (!seller.isEmailVerified()) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        // Yêu cầu SĐT đã xác minh OTP (A12–A13) khi khôi phục bài đăng.
        if (!seller.hasVerifiedPhone()) {
            throw new BusinessException(
                    ErrorCode.CONTACT_PHONE_REQUIRED
            );
        }

        // 8. Danh mục phải đang hoạt động.
        Category category = categoryRepository
                .findByIdForListing(
                        listing.getCategory().getId()
                )
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CATEGORY_NOT_FOUND
                ));

        if (category.getStatus() != CategoryStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.CATEGORY_INACTIVE
            );
        }

        // 9. Chốt yêu cầu đã quá hạn trước, rồi kiểm tra yêu cầu mua hoặc đơn đang xử lý.
        purchaseRequestRepository.expirePendingForListing(
                listingId,
                LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS)
        );
        boolean hasPendingRequests =
                listingRepository.countPendingRequests(
                        listingId
                ) > 0;

        boolean hasActiveOrders =
                listingRepository.countActiveOrders(
                        listingId
                ) > 0;

        if (hasPendingRequests || hasActiveOrders) {
            throw new BusinessException(
                    ErrorCode.LISTING_LOCKED
            );
        }

        // 10. Không còn quy trình trả hàng dang dở.
        if (listingRepository.countUnfinishedReturns(
                listingId
        ) > 0) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_RESTORABLE
            );
        }

        // 11. Nếu ẩn do RETURNED, phải có kết quả trả
        // hàng và hoàn COD thành công.
        if (returnedHidden
                && listingRepository
                .countSuccessfullyReturnedOrders(
                        listingId
                ) == 0) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_RESTORABLE
            );
        }

        // 12. Khôi phục bài đăng.
        listing.restoreForSale();

        listingRepository.saveAndFlush(listing);

        // Đồng bộ updatedAt do MySQL quản lý.
        entityManager.refresh(listing);

        // 13. Trả DTO chi tiết của chủ bài.
        return getDetail(rawListingId, sellerId);
    }

    @Transactional
    public ListingDetailResponse markSold(
            Long sellerId,
            String rawListingId
    ) {
        Long listingId = parseListingId(rawListingId);

        // Khóa chia sẻ tài khoản (User[S] -> Listing[X]) chống deadlock với INSERT notifications.
        User seller = userRepository
                .findByIdForShare(sellerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));
        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));
        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_FOUND
            );
        }
        if (!listing.getSeller().getId().equals(sellerId)) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }
        if (listing.isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        // Idempotent retry: nếu đã SOLD và không bị khóa bởi đơn/trả hàng đang xử lý
        if (listing.getStatus() == ListingStatus.SOLD) {
            if (listingRepository.countActiveOrders(listingId) > 0
                    || listingRepository.countUnfinishedReturns(listingId) > 0) {
                throw new BusinessException(
                        ErrorCode.ACTIVE_ORDER_EXISTS
                );
            }
            return getDetail(rawListingId, sellerId);
        }

        if (listingRepository.countActiveOrders(listingId) > 0
                || listingRepository.countUnfinishedReturns(listingId) > 0
                || listing.getStatus() == ListingStatus.IN_TRANSACTION) {
            throw new BusinessException(
                    ErrorCode.ACTIVE_ORDER_EXISTS
            );
        }

        if (listing.getStatus() != ListingStatus.AVAILABLE
                || listing.getHiddenReasonType() != null) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_MARKABLE_SOLD
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // Chốt các yêu cầu đã quá hạn về EXPIRED trước để không gửi thông báo nhầm
        purchaseRequestRepository.expirePendingForListing(listingId, now);

        List<Object[]> pendingRequests =
                purchaseRequestRepository.findPendingForModeration(listingId);
        int endedCount =
                purchaseRequestRepository.endPendingForModeration(listingId);
        if (endedCount != pendingRequests.size()) {
            throw new IllegalStateException(
                    "Pending purchase request count mismatch for listing: " + listingId
            );
        }

        listing.markSoldOutsideApp();
        listingRepository.saveAndFlush(listing);

        if (!pendingRequests.isEmpty()) {
            List<Notification> notifications = new ArrayList<>();
            for (Object[] row : pendingRequests) {
                Long requestId = ((Number) row[0]).longValue();
                Long buyerId = ((Number) row[1]).longValue();
                User buyer = userRepository.getReferenceById(buyerId);
                notifications.add(
                        Notification.purchaseRequestUpdated(
                                buyer,
                                requestId,
                                "Yêu cầu mua đã kết thúc vì người bán đã đánh dấu sản phẩm đã bán."
                        )
                );
            }
            notificationRepository.saveAll(notifications);
        }

        entityManager.refresh(listing);
        return getDetail(rawListingId, sellerId);
    }


}