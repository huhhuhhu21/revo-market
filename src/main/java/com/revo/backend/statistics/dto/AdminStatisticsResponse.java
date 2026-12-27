package com.revo.backend.statistics.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AdminStatisticsResponse(
        UsersStats users,
        ListingsStats listings,
        OrdersStats orders,
        CodStats cod,
        RevenueStats revenue
) {
    /**
     * Thống kê người dùng: chỉ tính tài khoản role USER đã xác minh (ACTIVE + RESTRICTED).
     */
    public record UsersStats(
            long total,
            long restricted
    ) {}

    /**
     * Thống kê bài đăng: byStatus chỉ tính bài chưa xóa mềm (giữ cả bài bị ADMIN ẩn),
     * deletedCount tách riêng và không cộng vào total.
     */
    public record ListingsStats(
            long total,
            ListingByStatus byStatus,
            long deletedCount
    ) {}

    public record ListingByStatus(
            @JsonProperty("AVAILABLE") long available,
            @JsonProperty("IN_TRANSACTION") long inTransaction,
            @JsonProperty("HIDDEN") long hidden,
            @JsonProperty("SOLD") long sold
    ) {}

    /**
     * Thống kê đơn hàng theo 4 nhóm nghiệp vụ.
     * Nhóm PROCESSING gồm PENDING_PAYMENT, PENDING_PICKUP, IN_TRANSIT, DELIVERED.
     */
    public record OrdersStats(
            long total,
            OrderByGroup byGroup
    ) {}

    public record OrderByGroup(
            @JsonProperty("PROCESSING") long processing,
            @JsonProperty("COMPLETED") long completed,
            @JsonProperty("CANCELED") long canceled,
            @JsonProperty("RETURNED") long returned
    ) {}

    /**
     * Thống kê tiền thu hộ / thanh toán tạm giữ mô phỏng theo cod_status.
     */
    public record CodStats(
            @JsonProperty("HELD") CodMetric held,
            @JsonProperty("SETTLED") CodMetric settled,
            @JsonProperty("REFUNDED") CodMetric refunded
    ) {}

    public record CodMetric(
            long orderCount,
            long amountVnd
    ) {}

    /**
     * Thống kê doanh thu sàn theo trạng thái quyết toán COD:
     * - recognized (SETTLED): đã quyết toán xong.
     * - pendingSettlement (HELD): đang tạm giữ, chờ quyết toán.
     * - refunded (REFUNDED): đã hoàn tiền cho người mua.
     */
    public record RevenueStats(
            RecognizedRevenue recognized,
            PendingSettlementRevenue pendingSettlement,
            RefundedRevenue refunded
    ) {}

    public record RecognizedRevenue(
            long orderCount,
            long gmvVnd,
            long platformFeeVnd,
            long shippingFeeVnd,
            long sellerPayoutVnd
    ) {}

    public record PendingSettlementRevenue(
            long orderCount,
            long gmvVnd,
            long estimatedPlatformFeeVnd,
            long shippingFeeVnd,
            long estimatedSellerPayoutVnd
    ) {}

    public record RefundedRevenue(
            long orderCount,
            long refundedAmountVnd
    ) {}
}