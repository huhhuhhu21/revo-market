package com.revo.backend.statistics.dto;

import java.time.OffsetDateTime;

/**
 * U01: Thống kê cá nhân (bán hàng & mua hàng) của người dùng hiện tại theo khoảng thời gian UTC.
 */
public record UserStatisticsResponse(
        String period,
        OffsetDateTime fromAt,
        OffsetDateTime toAt,
        SellingStats selling,
        BuyingStats buying
) {
    public record SellingStats(
            ListingStats listings,
            long pendingReceivedRequests,
            OrderGroupStats orders,
            SellingFinanceStats finance
    ) {}

    public record ListingStats(
            long total,
            long available,
            long inTransaction,
            long hidden,
            long sold
    ) {}

    public record OrderGroupStats(
            long total,
            long processing,
            long completed,
            long canceled,
            long returned
    ) {}

    public record SellingFinanceStats(
            long settledPayoutVnd,
            long pendingPayoutVnd,
            long totalPlatformFeeVnd,
            long completedGmvVnd
    ) {}

    public record BuyingStats(
            long pendingSentRequests,
            OrderGroupStats orders,
            BuyingFinanceStats finance
    ) {}

    public record BuyingFinanceStats(
            long completedSpentVnd,
            long heldAmountVnd,
            long refundedAmountVnd
    ) {}
}
