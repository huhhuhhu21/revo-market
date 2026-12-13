package com.revo.backend.purchase.dto;

import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import java.time.OffsetDateTime;

public record SentPurchaseRequestItem(
        Long id,
        PurchaseRequestResponse.ListingRef listing,
        Long offeredPrice,
        Long shippingFee,
        Long totalAmount,
        PaymentMethod paymentMethod,
        PurchaseRequestStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime expiresAt,
        Long orderId,
        boolean canWithdraw
) {}