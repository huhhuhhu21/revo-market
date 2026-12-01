package com.revo.backend.payment.dto;

import java.time.OffsetDateTime;

public record CreatePaymentResponse(
        Long orderId,
        String txnRef,
        String provider,
        Long amount,
        String paymentUrl,
        OffsetDateTime expiresAt
) {}