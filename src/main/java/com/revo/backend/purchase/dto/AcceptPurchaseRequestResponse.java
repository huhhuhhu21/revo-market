package com.revo.backend.purchase.dto;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record AcceptPurchaseRequestResponse(
        Long purchaseRequestId,
        PurchaseRequestStatus purchaseRequestStatus,
        OrderSummary order
) {
    public record OrderSummary(
            Long id,
            OrderStatus status,
            CodStatus codStatus,
            PaymentMethod paymentMethod,
            Long transactionPrice,
            Long shippingFee,
            Long codAmount,
            BigDecimal platformFeeRate,
            Long platformFeeAmount,
            Long sellerPayoutAmount,
            OffsetDateTime createdAt,
            OffsetDateTime pickupDeadline,
            OffsetDateTime paymentExpiresAt
    ) {}
}