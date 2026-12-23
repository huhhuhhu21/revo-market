package com.revo.backend.purchase.dto;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import java.time.OffsetDateTime;

public record ReceivedPurchaseRequestItem(
        Long id,
        PurchaseRequestResponse.ListingRef listing,
        PurchaseRequestResponse.Party buyer,
        Long offeredPrice,
        Long shippingFee,
        Long totalAmount,
        PaymentMethod paymentMethod,
        PurchaseRequestStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime expiresAt,
        Long orderId,
        boolean canAccept,
        boolean canReject,
        PublicUserProfileResponse.BuyerReputation buyerReputation,
        Long estimatedPlatformFeeAmount,
        Long estimatedSellerPayoutAmount
) {}