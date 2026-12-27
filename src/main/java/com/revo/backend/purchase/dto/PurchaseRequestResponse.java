package com.revo.backend.purchase.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
public record PurchaseRequestResponse(
        Long id,
        ListingRef listing,
        Party buyer,
        Party seller,
        Long offeredPrice,
        Long shippingFee,
        Long totalAmount,
        PaymentMethod paymentMethod,
        String note,
        PurchaseRequestStatus status,
        DeliveryContact deliveryContact,
        OffsetDateTime createdAt,
        OffsetDateTime expiresAt,
        OffsetDateTime respondedAt,
        Long orderId,
        boolean canAccept,
        boolean canReject,
        boolean canWithdraw,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PublicUserProfileResponse.BuyerReputation buyerReputation,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long estimatedPlatformFeeAmount,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long estimatedSellerPayoutAmount
) {
    public record ListingRef(Long id, String currentTitle, boolean detailAccessible) {}
    public record Party(Long id, String fullName) {}
    public record DeliveryContact(
            String recipientName,
            String recipientPhone,
            String deliveryAddressLine,
            String deliveryProvince,
            String deliveryWard
    ) {}

    public static PurchaseRequestResponse fromCreated(PurchaseRequest request) {
        var listing = request.getListing();
        var buyer = request.getBuyer();
        var seller = listing.getSeller();
        long shippingFee = request.getShippingFee() == null ? 0L : request.getShippingFee();
        long totalAmount = Math.addExact(request.getOfferedPrice(), shippingFee);
        return new PurchaseRequestResponse(
                request.getId(),
                new ListingRef(listing.getId(), listing.getTitle(), true),
                new Party(buyer.getId(), buyer.getFullName()),
                new Party(seller.getId(), seller.getFullName()),
                request.getOfferedPrice(),
                shippingFee,
                totalAmount,
                request.getPaymentMethod(),
                request.getNote(),
                request.getStatus(),
                new DeliveryContact(
                        request.getRecipientName(),
                        request.getRecipientPhone(),
                        request.getDeliveryAddressLine(),
                        request.getDeliveryProvince(),
                        request.getDeliveryWard()
                ),
                request.getCreatedAt().atOffset(ZoneOffset.UTC),
                request.getExpiresAt().atOffset(ZoneOffset.UTC),
                request.getRespondedAt() == null
                        ? null : request.getRespondedAt().atOffset(ZoneOffset.UTC),
                null,   // C05 chưa tạo đơn.
                false,  // Người gửi C01 là BUYER, không có quyền accept.
                false,
                true,   // Có thể rút khi đang PENDING và chưa hết hạn.
                null,
                null,
                null
        );
    }

    /**
     * C01 mua ngay ONLINE đúng giá niêm yết: yêu cầu được tự động chấp nhận và tạo đơn PENDING_PAYMENT ngay.
     */
    public static PurchaseRequestResponse fromAutoAccepted(PurchaseRequest request, Long orderId) {
        var listing = request.getListing();
        var buyer = request.getBuyer();
        var seller = listing.getSeller();
        long shippingFee = request.getShippingFee() == null ? 0L : request.getShippingFee();
        long totalAmount = Math.addExact(request.getOfferedPrice(), shippingFee);
        return new PurchaseRequestResponse(
                request.getId(),
                new ListingRef(listing.getId(), listing.getTitle(), true),
                new Party(buyer.getId(), buyer.getFullName()),
                new Party(seller.getId(), seller.getFullName()),
                request.getOfferedPrice(),
                shippingFee,
                totalAmount,
                request.getPaymentMethod(),
                request.getNote(),
                PurchaseRequestStatus.ACCEPTED,
                new DeliveryContact(
                        request.getRecipientName(),
                        request.getRecipientPhone(),
                        request.getDeliveryAddressLine(),
                        request.getDeliveryProvince(),
                        request.getDeliveryWard()
                ),
                request.getCreatedAt().atOffset(ZoneOffset.UTC),
                request.getExpiresAt().atOffset(ZoneOffset.UTC),
                request.getRespondedAt() == null
                        ? null
                        : request.getRespondedAt().atOffset(ZoneOffset.UTC),
                orderId,
                false,
                false,
                false,
                null,
                null,
                null
        );
    }



}
