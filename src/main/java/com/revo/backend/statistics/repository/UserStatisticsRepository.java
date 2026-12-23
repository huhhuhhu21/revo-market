package com.revo.backend.statistics.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * Truy vấn tổng hợp SQL thuần (COUNT/SUM) cho màn thống kê cá nhân USER (U01).
 * Không nạp Entity vào bộ nhớ và không tạo N+1 query.
 */
@Repository
public class UserStatisticsRepository {

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * Ảnh chụp hiện tại các bài đăng chưa xóa mềm của người dùng (không lọc theo period).
     */
    public UserListingCounts fetchUserListingCounts(Long userId) {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                SELECT
                    COALESCE(SUM(CASE WHEN status = 'AVAILABLE' THEN 1 ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN status = 'IN_TRANSACTION' THEN 1 ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN status = 'HIDDEN' THEN 1 ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN status = 'SOLD' THEN 1 ELSE 0 END), 0)
                FROM product_listings
                WHERE seller_id = :userId
                  AND is_deleted = 0
                """)
                .setParameter("userId", userId)
                .getSingleResult();

        return new UserListingCounts(
                toLong(row[0]),
                toLong(row[1]),
                toLong(row[2]),
                toLong(row[3])
        );
    }

    /**
     * Ảnh chụp hiện tại số yêu cầu mua PENDING còn hạn (nhận được & đã gửi), không lọc theo period.
     */
    public PendingRequestCounts fetchPendingRequestCounts(Long userId, LocalDateTime now) {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                SELECT
                    r.pending_received,
                    s.pending_sent
                FROM (
                    SELECT COUNT(*) AS pending_received
                    FROM purchase_requests pr
                    JOIN product_listings l ON l.id = pr.listing_id
                    WHERE l.seller_id = :userId
                      AND pr.status = 'PENDING'
                      AND pr.expires_at >= :now
                ) r
                CROSS JOIN (
                    SELECT COUNT(*) AS pending_sent
                    FROM purchase_requests
                    WHERE buyer_id = :userId
                      AND status = 'PENDING'
                      AND expires_at >= :now
                ) s
                """)
                .setParameter("userId", userId)
                .setParameter("now", now)
                .getSingleResult();

        return new PendingRequestCounts(
                toLong(row[0]),
                toLong(row[1])
        );
    }

    /**
     * Tổng hợp đơn hàng và tài chính bán/mua trong kỳ period bằng 1 truy vấn CROSS JOIN duy nhất.
     */
    public UserOrderAndFinanceCounts fetchUserOrderAndFinanceCounts(Long userId, LocalDateTime fromAt) {
        String periodCondition = fromAt == null ? "" : " AND created_at >= :fromAt";
        String sql = """
                SELECT
                    s.sell_processing,
                    s.sell_completed,
                    s.sell_canceled,
                    s.sell_returned,
                    s.settled_payout_vnd,
                    s.pending_payout_vnd,
                    s.total_platform_fee_vnd,
                    s.completed_gmv_vnd,
                    b.buy_processing,
                    b.buy_completed,
                    b.buy_canceled,
                    b.buy_returned,
                    b.completed_spent_vnd,
                    b.held_amount_vnd,
                    b.refunded_amount_vnd
                FROM (
                    SELECT
                        COALESCE(SUM(CASE WHEN status IN ('PENDING_PAYMENT', 'PENDING_PICKUP', 'IN_TRANSIT', 'DELIVERED') THEN 1 ELSE 0 END), 0) AS sell_processing,
                        COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS sell_completed,
                        COALESCE(SUM(CASE WHEN status = 'CANCELED' THEN 1 ELSE 0 END), 0) AS sell_canceled,
                        COALESCE(SUM(CASE WHEN status = 'RETURNED' THEN 1 ELSE 0 END), 0) AS sell_returned,
                        COALESCE(SUM(CASE WHEN cod_status = 'SETTLED' THEN seller_payout_amount ELSE 0 END), 0) AS settled_payout_vnd,
                        COALESCE(SUM(CASE WHEN cod_status = 'HELD' THEN seller_payout_amount ELSE 0 END), 0) AS pending_payout_vnd,
                        COALESCE(SUM(CASE WHEN cod_status = 'SETTLED' THEN platform_fee_amount ELSE 0 END), 0) AS total_platform_fee_vnd,
                        COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN transaction_price ELSE 0 END), 0) AS completed_gmv_vnd
                    FROM orders
                    WHERE seller_id = :userId""" + periodCondition + """
                ) s
                CROSS JOIN (
                    SELECT
                        COALESCE(SUM(CASE WHEN status IN ('PENDING_PAYMENT', 'PENDING_PICKUP', 'IN_TRANSIT', 'DELIVERED') THEN 1 ELSE 0 END), 0) AS buy_processing,
                        COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS buy_completed,
                        COALESCE(SUM(CASE WHEN status = 'CANCELED' THEN 1 ELSE 0 END), 0) AS buy_canceled,
                        COALESCE(SUM(CASE WHEN status = 'RETURNED' THEN 1 ELSE 0 END), 0) AS buy_returned,
                        COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN cod_amount ELSE 0 END), 0) AS completed_spent_vnd,
                        COALESCE(SUM(CASE WHEN cod_status = 'HELD' THEN cod_amount ELSE 0 END), 0) AS held_amount_vnd,
                        COALESCE(SUM(CASE WHEN cod_status = 'REFUNDED' THEN cod_amount ELSE 0 END), 0) AS refunded_amount_vnd
                    FROM orders
                    WHERE buyer_id = :userId""" + periodCondition + """
                ) b
                """;

        Query query = entityManager.createNativeQuery(sql)
                .setParameter("userId", userId);
        if (fromAt != null) {
            query.setParameter("fromAt", fromAt);
        }

        Object[] row = (Object[]) query.getSingleResult();
        return new UserOrderAndFinanceCounts(
                toLong(row[0]),
                toLong(row[1]),
                toLong(row[2]),
                toLong(row[3]),
                toLong(row[4]),
                toLong(row[5]),
                toLong(row[6]),
                toLong(row[7]),
                toLong(row[8]),
                toLong(row[9]),
                toLong(row[10]),
                toLong(row[11]),
                toLong(row[12]),
                toLong(row[13]),
                toLong(row[14])
        );
    }

    private static long toLong(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    public record UserListingCounts(
            long available,
            long inTransaction,
            long hidden,
            long sold
    ) {}

    public record PendingRequestCounts(
            long pendingReceivedRequests,
            long pendingSentRequests
    ) {}

    public record UserOrderAndFinanceCounts(
            long sellingProcessing,
            long sellingCompleted,
            long sellingCanceled,
            long sellingReturned,
            long settledPayoutVnd,
            long pendingPayoutVnd,
            long totalPlatformFeeVnd,
            long completedGmvVnd,
            long buyingProcessing,
            long buyingCompleted,
            long buyingCanceled,
            long buyingReturned,
            long completedSpentVnd,
            long heldAmountVnd,
            long refundedAmountVnd
    ) {}
}
