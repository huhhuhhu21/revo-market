package com.revo.backend.order.dto;

import com.revo.backend.order.entity.ReturnStatus;

import java.time.OffsetDateTime;
import java.util.List;

public record ShipperReturnPageResponse(
        List<ShipperReturnItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {

    public record ShipperReturnItem(
            Long id,
            Long orderId,
            Long listingId,
            String listingTitle,
            Long buyerId,
            String buyerName,
            String buyerPickupPhone,
            String buyerPickupAddressLine,
            String buyerPickupProvince,
            String buyerPickupWard,
            Long sellerId,
            String sellerName,
            String sellerPhone,
            String sellerReturnAddressLine,
            String sellerReturnProvince,
            String sellerReturnWard,
            Long returnShipperId,
            ReturnStatus status,
            String reason,
            OffsetDateTime returnDeadline,
            OffsetDateTime handedOverAt,
            OffsetDateTime returnedAt,
            boolean canRecordHandover,
            boolean canRecordHandoverFailed,
            boolean canRecordReceipt,
            OffsetDateTime createdAt
    ) {}
}
