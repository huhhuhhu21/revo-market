package com.revo.backend.location.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.location.config.ShippingPricingConfig;
import com.revo.backend.location.dto.ShippingFeeQuoteResponse;
import com.revo.backend.location.entity.ServiceWard;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ tính phí giao hàng theo quy tắc nội/ngoại thành TP.HCM.
 */
@Service
public class ShippingFeeService {

    private final ShippingPricingConfig pricingConfig;
    private final LocationService locationService;
    private final ListingRepository listingRepository;
    private final UserRepository userRepository;

    public ShippingFeeService(
            ShippingPricingConfig pricingConfig,
            LocationService locationService,
            ListingRepository listingRepository,
            UserRepository userRepository
    ) {
        this.pricingConfig = pricingConfig;
        this.locationService = locationService;
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
    }

    /**
     * Tính phí giao hàng giữa 2 đơn vị địa giới:
     * - Cùng phường/xã: sameWardVnd (15.000đ)
     * - Khác phường nhưng cả 2 đều INNER: innerVnd (25.000đ)
     * - Còn lại (có ít nhất 1 đầu OUTER): outerVnd (35.000đ)
     */
    public long calculateFee(ServiceWard from, ServiceWard to) {
        Objects.requireNonNull(from, "from ward must not be null");
        Objects.requireNonNull(to, "to ward must not be null");

        if (from.getId().equals(to.getId())) {
            return pricingConfig.getSameWardVnd();
        }
        if (from.getZone() == ServiceWard.ShippingZone.INNER
                && to.getZone() == ServiceWard.ShippingZone.INNER) {
            return pricingConfig.getInnerVnd();
        }
        return pricingConfig.getOuterVnd();
    }

    /**
     * L02: Báo giá phí giao hàng theo đúng 1 trong 2 chế độ:
     * (a) listingId + deliveryWard (không kèm fromWard/toWard)
     * (b) fromWard + toWard (không kèm listingId/deliveryWard)
     */
    @Transactional(readOnly = true)
    public ShippingFeeQuoteResponse quote(
            String rawListingId,
            String rawFromWard,
            String rawToWard,
            String rawDeliveryWard,
            Long viewerId
    ) {
        boolean anyListingParam = rawListingId != null || rawDeliveryWard != null;
        boolean anyWardPairParam = rawFromWard != null || rawToWard != null;

        // Phải chọn đúng 1 chế độ, không được thiếu hoặc truyền lẫn lộn tham số giữa 2 chế độ.
        if (anyListingParam == anyWardPairParam) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }

        ServiceWard from;
        ServiceWard to;

        if (anyListingParam) {
            if (isBlank(rawListingId) || isBlank(rawDeliveryWard)) {
                throw new BusinessException(ErrorCode.INVALID_FILTER);
            }
            Long listingId = parseListingId(rawListingId);
            ProductListing listing = requireViewableListing(listingId, viewerId);

            // Phường xuất phát của bài cũ cho phép tính phí cả khi ward bị tắt về sau.
            from = locationService.resolveWardForShipping(
                    listing.getProvince(),
                    listing.getWard()
            );
            to = locationService.requireActiveWard(
                    LocationService.DEFAULT_PROVINCE,
                    rawDeliveryWard
            );
        } else {
            if (isBlank(rawFromWard) || isBlank(rawToWard)) {
                throw new BusinessException(ErrorCode.INVALID_FILTER);
            }
            from = locationService.requireActiveWard(
                    LocationService.DEFAULT_PROVINCE,
                    rawFromWard
            );
            to = locationService.requireActiveWard(
                    LocationService.DEFAULT_PROVINCE,
                    rawToWard
            );
        }

        boolean sameWard = from.getId().equals(to.getId());
        long shippingFee = calculateFee(from, to);

        return new ShippingFeeQuoteResponse(
                from.getName(),
                from.getZone(),
                to.getName(),
                to.getZone(),
                sameWard,
                shippingFee
        );
    }

    /**
     * Đồng bộ chính xác quyền xem bài đăng của B03 (ListingService.getDetail):
     * bài ẩn/xóa hoặc không đủ quyền truy cập đều trả 404 LISTING_NOT_FOUND.
     */
    private ProductListing requireViewableListing(Long listingId, Long viewerId) {
        ProductListing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));

        if (listing.isDeleted()) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }

        User seller = listing.getSeller();

        boolean isOwner = viewerId != null && viewerId.equals(seller.getId());

        boolean publicVisible =
                !listing.isAdminHidden()
                        && seller.getStatus() == User.Status.ACTIVE
                        && (listing.getStatus() == ListingStatus.AVAILABLE
                        || listing.getStatus() == ListingStatus.SOLD);

        boolean isRelatedBuyer = false;
        boolean viewableOrderStatus =
                listing.getStatus() == ListingStatus.IN_TRANSACTION
                        || listing.getStatus() == ListingStatus.SOLD;

        if (!isOwner
                && !publicVisible
                && !listing.isAdminHidden()
                && viewableOrderStatus
                && viewerId != null) {
            isRelatedBuyer = listingRepository.countViewableOrdersForBuyer(listingId, viewerId) > 0;
        }

        boolean isActiveAdmin = false;
        if (!isOwner && !publicVisible && !isRelatedBuyer && viewerId != null) {
            isActiveAdmin = userRepository.findById(viewerId)
                    .map(u -> u.getRole() == User.Role.ADMIN && u.getStatus() == User.Status.ACTIVE)
                    .orElse(false);
        }

        if (!isOwner && !publicVisible && !isRelatedBuyer && !isActiveAdmin) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }

        return listing;
    }

    private static Long parseListingId(String raw) {
        String trimmed = raw.trim();
        if (!trimmed.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_LISTING_ID);
        }
        try {
            long id = Long.parseLong(trimmed);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.INVALID_LISTING_ID);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
