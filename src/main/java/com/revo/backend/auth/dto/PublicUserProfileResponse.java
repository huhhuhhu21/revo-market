
package com.revo.backend.auth.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;

public record PublicUserProfileResponse(
        Long id,
        String fullName,
        String avatarUrl,
        OffsetDateTime joinedAt,
        ReputationSummary reputation,
        String status,
        boolean isRestricted
) {
    public PublicUserProfileResponse(
            Long id,
            String fullName,
            String avatarUrl,
            OffsetDateTime joinedAt,
            ReputationSummary reputation
    ) {
        this(id, fullName, avatarUrl, joinedAt, reputation, "ACTIVE", false);
    }
    /**
     * Tổng hợp chỉ số uy tín công khai của người dùng theo 2 vai trò bán và mua.
     */
    public record ReputationSummary(
            long totalCompletedOrders,
            SellerReputation seller,
            BuyerReputation buyer
    ) {
        public static ReputationSummary fromCounts(
                long completedSalesCount,
                long returnedSalesCount,
                long sellerFaultCanceledCount,
                long completedPurchasesCount,
                long deliveryFailedCount,
                long buyerFaultCanceledCount
        ) {
            long sellerDenominator = completedSalesCount
                    + returnedSalesCount
                    + sellerFaultCanceledCount;
            BigDecimal fulfillmentRate = computePercentage(
                    completedSalesCount,
                    sellerDenominator
            );

            long buyerDenominator = completedPurchasesCount
                    + buyerFaultCanceledCount;
            BigDecimal receiveRate = computePercentage(
                    completedPurchasesCount,
                    buyerDenominator
            );

            return new ReputationSummary(
                    completedSalesCount + completedPurchasesCount,
                    new SellerReputation(
                            completedSalesCount,
                            returnedSalesCount,
                            sellerFaultCanceledCount,
                            fulfillmentRate
                    ),
                    new BuyerReputation(
                            completedPurchasesCount,
                            deliveryFailedCount,
                            buyerFaultCanceledCount,
                            receiveRate
                    )
            );
        }

        private static BigDecimal computePercentage(long numerator, long denominator) {
            if (denominator <= 0L) {
                return null;
            }
            return BigDecimal.valueOf(numerator)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP);
        }
    }

    public record SellerReputation(
            long completedSalesCount,
            long returnedSalesCount,
            long sellerFaultCanceledCount,
            BigDecimal fulfillmentRate
    ) {}

    public record BuyerReputation(
            long completedPurchasesCount,
            long deliveryFailedCount,
            long buyerFaultCanceledCount,
            BigDecimal receiveRate
    ) {}
}
