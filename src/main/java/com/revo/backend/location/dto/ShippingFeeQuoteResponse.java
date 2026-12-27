package com.revo.backend.location.dto;

import com.revo.backend.location.entity.ServiceWard;

/**
 * L02: Phản hồi ước tính phí giao hàng giữa hai phường/xã TP.HCM.
 */
public record ShippingFeeQuoteResponse(
        String fromWard,
        ServiceWard.ShippingZone fromZone,
        String toWard,
        ServiceWard.ShippingZone toZone,
        boolean sameWard,
        long shippingFee
) {}
