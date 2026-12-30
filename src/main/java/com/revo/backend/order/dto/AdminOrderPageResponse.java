
package com.revo.backend.order.dto;

import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.PaymentMethod;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record AdminOrderPageResponse(
        List<AdminOrderItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {

    public record AdminOrderItem(
            Long id,
            Long buyerId,
            Long sellerId,
            Long shipperId,
            OrderStatus status,
            CodStatus codStatus,
            PaymentMethod paymentMethod,
            Long transactionPrice,
            Long shippingFee,
            Long codAmount,
            BigDecimal platformFeeRate,
            Long platformFeeAmount,
            Long sellerPayoutAmount,
            OffsetDateTime pickedUpAt,
            OffsetDateTime deliveredAt,
            boolean hasCancellationPending,
            boolean canSettleCod,

            OffsetDateTime createdAt
    ) {}
}
