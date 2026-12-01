package com.revo.backend.order.dto;

import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;

import java.time.OffsetDateTime;

public record OrderCardResponse(
        Long id,
        PurchaseRequestResponse.ListingRef listing,
        String roleInOrder,
        Long transactionPrice,
        PaymentMethod paymentMethod,
        OrderStatus status,
        CodStatus codStatus,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        boolean canPay,
        boolean canCancel,
        boolean canConfirmCompletion
) {}