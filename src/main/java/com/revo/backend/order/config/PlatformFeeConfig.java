package com.revo.backend.order.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cấu hình biểu phí sàn theo bậc giá giao dịch và mức trần phí tối đa (VND).
 * Fail-fast khi khởi động nếu ngưỡng hoặc tỷ lệ phần trăm không hợp lệ.
 */
@Component
public class PlatformFeeConfig {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final long lowThresholdVnd;
    private final long highThresholdVnd;
    private final BigDecimal lowRatePercent;
    private final BigDecimal midRatePercent;
    private final BigDecimal highRatePercent;
    private final long maxFeeVnd;

    public PlatformFeeConfig(
            @Value("${app.pricing.platform-fee.low-threshold-vnd:100000}") long lowThresholdVnd,
            @Value("${app.pricing.platform-fee.high-threshold-vnd:1000000}") long highThresholdVnd,
            @Value("${app.pricing.platform-fee.low-rate-percent:10.00}") BigDecimal lowRatePercent,
            @Value("${app.pricing.platform-fee.mid-rate-percent:5.00}") BigDecimal midRatePercent,
            @Value("${app.pricing.platform-fee.high-rate-percent:3.00}") BigDecimal highRatePercent,
            @Value("${app.pricing.platform-fee.max-fee-vnd:150000}") long maxFeeVnd
    ) {
        if (lowThresholdVnd <= 0) {
            throw new IllegalArgumentException(
                    "app.pricing.platform-fee.low-threshold-vnd must be > 0, got: " + lowThresholdVnd
            );
        }
        if (highThresholdVnd <= lowThresholdVnd) {
            throw new IllegalArgumentException(
                    "app.pricing.platform-fee.high-threshold-vnd (" + highThresholdVnd
                            + ") must be > low-threshold-vnd (" + lowThresholdVnd + ")"
            );
        }
        if (maxFeeVnd <= 0) {
            throw new IllegalArgumentException(
                    "app.pricing.platform-fee.max-fee-vnd must be > 0, got: " + maxFeeVnd
            );
        }

        this.lowThresholdVnd = lowThresholdVnd;
        this.highThresholdVnd = highThresholdVnd;
        this.lowRatePercent = validateRate(lowRatePercent, "app.pricing.platform-fee.low-rate-percent");
        this.midRatePercent = validateRate(midRatePercent, "app.pricing.platform-fee.mid-rate-percent");
        this.highRatePercent = validateRate(highRatePercent, "app.pricing.platform-fee.high-rate-percent");
        this.maxFeeVnd = maxFeeVnd;
    }

    private static BigDecimal validateRate(BigDecimal rate, String propertyName) {
        if (rate == null
                || rate.compareTo(BigDecimal.ZERO) <= 0
                || rate.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException(
                    propertyName + " must be in (0, 100], got: " + rate
            );
        }
        try {
            return rate.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException(
                    propertyName + " must have at most 2 decimal places, got: " + rate,
                    ex
            );
        }
    }

    public long getLowThresholdVnd() {
        return lowThresholdVnd;
    }

    public long getHighThresholdVnd() {
        return highThresholdVnd;
    }

    public BigDecimal getLowRatePercent() {
        return lowRatePercent;
    }

    public BigDecimal getMidRatePercent() {
        return midRatePercent;
    }

    public BigDecimal getHighRatePercent() {
        return highRatePercent;
    }

    public long getMaxFeeVnd() {
        return maxFeeVnd;
    }
}
