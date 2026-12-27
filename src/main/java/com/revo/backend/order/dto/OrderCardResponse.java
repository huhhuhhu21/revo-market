package com.revo.backend.order.dto;

import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record OrderCardResponse(
        Long id,
        PurchaseRequestResponse.ListingRef listing,
        String roleInOrder,
        Long transactionPrice,
        Long shippingFee,
        Long codAmount,
        BigDecimal platformFeeRate,
        Long platformFeeAmount,
        Long sellerPayoutAmount,
        PaymentMethod paymentMethod,
        OrderStatus status,
        CodStatus codStatus,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        boolean canPay,
        boolean canCancel,
        boolean canConfirmCompletion,
        Long returnRequestId,
        String returnStatus,
        boolean hasCancellationPending
) {
    public OrderCardResponse(
            Long id,
            PurchaseRequestResponse.ListingRef listing,
            String roleInOrder,
            Long transactionPrice,
            Long shippingFee,
            Long codAmount,
            BigDecimal platformFeeRate,
            Long platformFeeAmount,
            Long sellerPayoutAmount,
            PaymentMethod paymentMethod,
            OrderStatus status,
            CodStatus codStatus,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            boolean canPay,
            boolean canCancel,
            boolean canConfirmCompletion
    ) {
        this(
                id,
                listing,
                roleInOrder,
                transactionPrice,
                shippingFee,
                codAmount,
                platformFeeRate,
                platformFeeAmount,
                sellerPayoutAmount,
                paymentMethod,
                status,
                codStatus,
                createdAt,
                updatedAt,
                canPay,
                canCancel,
                canConfirmCompletion,
                null,
                null,
                false
        );
    }
}