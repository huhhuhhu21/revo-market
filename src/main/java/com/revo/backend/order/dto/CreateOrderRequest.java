package com.revo.backend.order.dto;

import com.revo.backend.order.entity.PaymentMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Payload đặt mua trực tiếp đúng giá niêm yết (POST /api/v1/orders).
 * Giá giao dịch luôn lấy từ product_listings.listed_price, không nhận giá đề xuất từ client.
 */
public record CreateOrderRequest(
        @NotNull
        @Positive
        Long listingId,

        PaymentMethod paymentMethod,

        @NotBlank
        @Size(max = 120)
        String recipientName,

        @NotBlank
        @Size(max = 20)
        String recipientPhone,

        @NotBlank
        @Size(max = 255)
        String deliveryAddressLine,

        @NotBlank
        @Size(max = 100)
        String deliveryProvince,

        @NotBlank
        @Size(max = 100)
        String deliveryWard,

        @Size(max = 2000)
        String note
) {}
