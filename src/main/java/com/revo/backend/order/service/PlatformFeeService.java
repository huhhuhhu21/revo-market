package com.revo.backend.order.service;

import com.revo.backend.order.config.PlatformFeeConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;

/**
 * Tính phí sàn theo bậc giá giao dịch (không tính trên phí giao hàng) và áp mức trần tối đa.
 */
@Service
public class PlatformFeeService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PlatformFeeConfig config;

    public PlatformFeeService(PlatformFeeConfig config) {
        this.config = config;
    }

    public record PlatformFeeBreakdown(
            BigDecimal ratePercent,
            long feeAmount,
            long sellerPayoutAmount
    ) {}

    /**
     * Tính phí sàn và số tiền người bán thực nhận:
     * - transactionPrice < lowThresholdVnd: lowRatePercent (10.00%)
     * - lowThresholdVnd <= transactionPrice <= highThresholdVnd: midRatePercent (5.00%)
     * - transactionPrice > highThresholdVnd: highRatePercent (3.00%)
     * Áp trần min(min(rawFee, maxFeeVnd), transactionPrice) và bảo toàn bất biến
     * sellerPayoutAmount + feeAmount == transactionPrice.
     */
    public PlatformFeeBreakdown calculate(long transactionPrice) {
        if (transactionPrice <= 0) {
            throw new IllegalArgumentException(
                    "transactionPrice must be > 0, got: " + transactionPrice
            );
        }

        BigDecimal rate;
        if (transactionPrice < config.getLowThresholdVnd()) {
            rate = config.getLowRatePercent();
        } else if (transactionPrice <= config.getHighThresholdVnd()) {
            rate = config.getMidRatePercent();
        } else {
            rate = config.getHighRatePercent();
        }

        long rawFee = BigDecimal.valueOf(transactionPrice)
                .multiply(rate)
                .divide(HUNDRED, 0, RoundingMode.HALF_UP)
                .longValueExact();

        long feeAmount = Math.min(Math.min(rawFee, config.getMaxFeeVnd()), transactionPrice);
        long sellerPayoutAmount = transactionPrice - feeAmount;

        return new PlatformFeeBreakdown(rate, feeAmount, sellerPayoutAmount);
    }
}
