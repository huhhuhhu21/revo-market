package com.revo.backend.location.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cấu hình bảng giá phí giao hàng cố định theo địa giới TP.HCM (VND).
 * Fail-fast khi khởi động nếu có mức giá <= 0.
 */
@Component
public class ShippingPricingConfig {

    private final long sameWardVnd;
    private final long innerVnd;
    private final long outerVnd;

    public ShippingPricingConfig(
            @Value("${app.pricing.shipping.same-ward-vnd:15000}") long sameWardVnd,
            @Value("${app.pricing.shipping.inner-vnd:25000}") long innerVnd,
            @Value("${app.pricing.shipping.outer-vnd:35000}") long outerVnd
    ) {
        this.sameWardVnd = requirePositive(sameWardVnd, "app.pricing.shipping.same-ward-vnd");
        this.innerVnd = requirePositive(innerVnd, "app.pricing.shipping.inner-vnd");
        this.outerVnd = requirePositive(outerVnd, "app.pricing.shipping.outer-vnd");
    }

    private static long requirePositive(long value, String propertyName) {
        if (value <= 0) {
            throw new IllegalArgumentException(propertyName + " must be > 0, got: " + value);
        }
        return value;
    }

    public long getSameWardVnd() {
        return sameWardVnd;
    }

    public long getInnerVnd() {
        return innerVnd;
    }

    public long getOuterVnd() {
        return outerVnd;
    }
}
