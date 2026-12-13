package com.revo.backend.statistics.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

/**
 * Truy vấn tổng hợp toàn thời gian trực tiếp bằng SQL (COUNT/SUM) cho màn thống kê ADMIN (G04).
 * Tránh tải bản ghi về Java và không khóa bảng.
 */
@Repository
public class AdminStatisticsRepository {

    @PersistenceContext
    private EntityManager entityManager;

    public UserCounts fetchUserCounts() {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
   SELECT
    COUNT(*) AS total_users,
    COALESCE(SUM(CASE WHEN status = 'RESTRICTED' THEN 1 ELSE 0 END), 0) AS restricted_users
   FROM users
   WHERE role = 'USER'
     AND email_verified = 1
     AND status IN ('ACTIVE', 'RESTRICTED')
   """).getSingleResult();

        return new UserCounts(
                toLong(row[0]),
                toLong(row[1])
        );
    }

    public ListingCounts fetchListingCounts() {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
   SELECT
    COALESCE(SUM(CASE WHEN is_deleted = 0 AND status = 'AVAILABLE' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN is_deleted = 0 AND status = 'IN_TRANSACTION' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN is_deleted = 0 AND status = 'HIDDEN' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN is_deleted = 0 AND status = 'SOLD' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN is_deleted = 1 THEN 1 ELSE 0 END), 0)
   FROM product_listings
   """).getSingleResult();

        return new ListingCounts(
                toLong(row[0]),
                toLong(row[1]),
                toLong(row[2]),
                toLong(row[3]),
                toLong(row[4])
        );
    }

    public OrderAndCodCounts fetchOrderAndCodCounts() {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
   SELECT
    COALESCE(SUM(CASE WHEN status IN ('PENDING_PAYMENT', 'PENDING_PICKUP', 'IN_TRANSIT', 'DELIVERED') THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN status = 'CANCELED' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN status = 'RETURNED' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'HELD' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'HELD' THEN cod_amount ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'SETTLED' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'SETTLED' THEN cod_amount ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'REFUNDED' THEN 1 ELSE 0 END), 0),
    COALESCE(SUM(CASE WHEN cod_status = 'REFUNDED' THEN cod_amount ELSE 0 END), 0)
   FROM orders
   """).getSingleResult();

        return new OrderAndCodCounts(
                toLong(row[0]),
                toLong(row[1]),
                toLong(row[2]),
                toLong(row[3]),
                toLong(row[4]),
                toLong(row[5]),
                toLong(row[6]),
                toLong(row[7]),
                toLong(row[8]),
                toLong(row[9])
        );
    }

    private static long toLong(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    public record UserCounts(long total, long restricted) {}

    public record ListingCounts(
            long available,
            long inTransaction,
            long hidden,
            long sold,
            long deletedCount
    ) {}

    public record OrderAndCodCounts(
            long processing,
            long completed,
            long canceled,
            long returned,
            long codHeldCount,
            long codHeldAmount,
            long codSettledCount,
            long codSettledAmount,
            long codRefundedCount,
            long codRefundedAmount
    ) {}
}