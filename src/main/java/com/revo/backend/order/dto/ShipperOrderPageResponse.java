package com.revo.backend.order.dto;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;

import java.time.OffsetDateTime;
import java.util.List;

public record ShipperOrderPageResponse(
        List<ShipperOrderItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {

    public record ShipperOrderItem(
            Long id,
            Long listingId,
            String listingTitle,
            Long buyerId,
            String buyerName,
            Long sellerId,
            String sellerName,
            String sellerPhone,
            String pickupAddressLine,
            String pickupProvince,
            String pickupWard,
            String recipientName,
            String recipientPhone,
            String deliveryAddressLine,
            String deliveryProvince,
            String deliveryWard,
            Long shipperId,
            OrderStatus status,
            CodStatus codStatus,
            PaymentMethod paymentMethod,
            Long transactionPrice,
            Long shippingFee,
            Long codAmount,
            OffsetDateTime pickupDeadline,
            OffsetDateTime pickedUpAt,
            OffsetDateTime deliveredAt,
            boolean hasCancellationPending,
            boolean canPickup,
            boolean canMarkPickupFailed,
            boolean canDeliver,
            boolean canMarkDeliveryFailed,
            boolean canCompleteReturnShipping,
            OffsetDateTime createdAt
    ) {}
}
