
package com.revo.backend.order.dto;

import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.PaymentMethod;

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
            OrderStatus status,
            CodStatus codStatus,
            PaymentMethod paymentMethod,
            Long transactionPrice,
            OffsetDateTime pickedUpAt,
            OffsetDateTime deliveredAt,
            boolean hasCancellationPending,

            OffsetDateTime createdAt
    ) {}
}
