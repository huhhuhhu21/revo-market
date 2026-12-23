package com.revo.backend.order.dto;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record AdminSettleCodResponse(
        Long id,
        Long buyerId,
        Long sellerId,
        OrderStatus status,
        CodStatus codStatus,
        Long transactionPrice,
        Long shippingFee,
        Long codAmount,
        BigDecimal platformFeeRate,
        Long platformFeeAmount,
        Long sellerPayoutAmount,
        OffsetDateTime completedAt,
        OffsetDateTime codSettledAt,
        List<OrderDetailResponse.ShippingEvent> shippingTimeline
) {}
