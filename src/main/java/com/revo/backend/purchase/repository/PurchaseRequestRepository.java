package com.revo.backend.purchase.repository;

import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
public interface PurchaseRequestRepository
        extends JpaRepository<PurchaseRequest, Long>,
        JpaSpecificationExecutor<PurchaseRequest> {

    // Chỉ gọi trong transaction đã khóa product_listings tương ứng.
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE purchase_requests
               SET status = 'EXPIRED'
             WHERE listing_id = :listingId
               AND status = 'PENDING'
               AND expires_at < :now
            """, nativeQuery = true)
    int expirePendingForListing(
            @Param("listingId") Long listingId,
            @Param("now") LocalDateTime now
    );

    @Query(value = """
            SELECT COUNT(*) FROM purchase_requests
             WHERE listing_id = :listingId
               AND buyer_id = :buyerId
               AND status = 'PENDING'
            """, nativeQuery = true)
    long countPendingForBuyer(
            @Param("listingId") Long listingId,
            @Param("buyerId") Long buyerId
    );

    @Query("""
            SELECT p.id
            FROM PurchaseRequest p
            WHERE p.listing.id = :listingId
              AND p.buyer.id = :buyerId
              AND p.status = :pendingStatus
              AND p.expiresAt >= :now
            ORDER BY p.id DESC
            """)
    List<Long> findActivePendingIdsForBuyer(
            @Param("listingId") Long listingId,
            @Param("buyerId") Long buyerId,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus,
            @Param("now") LocalDateTime now
    );

    // Tự rút yêu cầu trả giá cũ của chính người mua khi chuyển sang mua ngay đúng giá (C01 ONLINE).
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE purchase_requests
               SET status = 'ENDED'
             WHERE listing_id = :listingId
               AND buyer_id = :buyerId
               AND status = 'PENDING'
            """, nativeQuery = true)
    int endPendingForBuyerOnListing(
            @Param("listingId") Long listingId,
            @Param("buyerId") Long buyerId
    );

    // SRS yêu cầu người mua đã có địa chỉ hiện hành hợp lệ trên users.
    // Query native tránh sửa User.java chỉ để đọc ba cột sẵn có trong MySQL.
    @Query(value = """
            SELECT COUNT(*) FROM users
             WHERE id = :userId
               AND NULLIF(TRIM(address_line), '') IS NOT NULL
               AND NULLIF(TRIM(province), '') IS NOT NULL
               AND NULLIF(TRIM(ward), '') IS NOT NULL
            """, nativeQuery = true)
    long countBuyerWithSavedAddress(@Param("userId") Long userId);

    @Override
    @EntityGraph(attributePaths = {
            "listing",
            "listing.seller"
    })
    Page<PurchaseRequest> findAll(
            Specification<PurchaseRequest> spec,
            Pageable pageable
    );

    @Query(value = """
        SELECT
            purchase_request_id,
            id,
            status
        FROM orders
        WHERE purchase_request_id IN (:requestIds)
        """, nativeQuery = true)
    List<Object[]> findOrderLinks(
            @Param("requestIds") List<Long> requestIds
    );

    /**
     * C02: Phân trang yêu cầu mua đã gửi, hỗ trợ lọc đúng theo trạng thái hiệu lực
     * (PENDING quá hạn expiresAt được tính là EXPIRED).
     */
    @EntityGraph(attributePaths = {
            "listing",
            "listing.seller",
            "buyer"
    })
    @Query("""
            SELECT p
            FROM PurchaseRequest p
            WHERE p.buyer.id = :buyerId
              AND (
                  :filter IS NULL
                  OR (:filter = :pendingStatus AND p.status = :pendingStatus AND p.expiresAt >= :now)
                  OR (:filter = :expiredStatus AND (p.status = :expiredStatus OR (p.status = :pendingStatus AND p.expiresAt < :now)))
                  OR (:filter <> :pendingStatus AND :filter <> :expiredStatus AND p.status = :filter)
              )
            ORDER BY p.createdAt DESC, p.id DESC
            """)
    Page<PurchaseRequest> findSentPage(
            @Param("buyerId") Long buyerId,
            @Param("filter") PurchaseRequestStatus filter,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus,
            @Param("expiredStatus") PurchaseRequestStatus expiredStatus,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    /**
     * C03: Phân trang yêu cầu mua đã nhận của người bán, đồng bộ trạng thái hiệu lực PENDING/EXPIRED.
     */
    @EntityGraph(attributePaths = {
            "listing",
            "listing.seller",
            "buyer"
    })
    @Query("""
            SELECT p
            FROM PurchaseRequest p
            WHERE p.listing.seller.id = :sellerId
              AND (
                  :filter IS NULL
                  OR (:filter = :pendingStatus AND p.status = :pendingStatus AND p.expiresAt >= :now)
                  OR (:filter = :expiredStatus AND (p.status = :expiredStatus OR (p.status = :pendingStatus AND p.expiresAt < :now)))
                  OR (:filter <> :pendingStatus AND :filter <> :expiredStatus AND p.status = :filter)
              )
            ORDER BY p.createdAt DESC, p.id DESC
            """)
    Page<PurchaseRequest> findReceivedPage(
            @Param("sellerId") Long sellerId,
            @Param("filter") PurchaseRequestStatus filter,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus,
            @Param("expiredStatus") PurchaseRequestStatus expiredStatus,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {
            "listing",
            "listing.seller",
            "buyer"
    })
    List<PurchaseRequest> findByBuyer_IdOrderByCreatedAtDescIdDesc(
            Long buyerId
    );

    @EntityGraph(attributePaths = {
            "listing",
            "listing.seller",
            "buyer"
    })
    List<PurchaseRequest> findByListing_Seller_IdOrderByCreatedAtDescIdDesc(
            Long sellerId
    );

    // Chỉ đọc listingId để biết cần khóa bài nào trước.
// Chưa khóa request tại bước này.
    @Query("""
        SELECT p.listing.id
        FROM PurchaseRequest p
        WHERE p.id = :requestId
        """)
    Optional<Long> findListingIdByRequestId(
            @Param("requestId") Long requestId
    );

    // Chỉ được gọi sau khi transaction đã khóa listing.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p
        FROM PurchaseRequest p
        WHERE p.id = :requestId
        """)
    Optional<PurchaseRequest> findByIdForUpdate(
            @Param("requestId") Long requestId
    );

    // Tìm những người mua khác đang chờ xác nhận.
    @Query("""
        SELECT p.buyer.id
        FROM PurchaseRequest p
        WHERE p.listing.id = :listingId
          AND p.id <> :acceptedRequestId
          AND p.status = :pendingStatus
        """)
    List<Long> findOtherPendingBuyerIds(
            @Param("listingId") Long listingId,
            @Param("acceptedRequestId") Long acceptedRequestId,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
        UPDATE purchase_requests
        SET status = 'REJECTED'
        WHERE listing_id = :listingId
          AND id <> :acceptedRequestId
          AND status = 'PENDING'
        """, nativeQuery = true)
    int rejectOtherPending(
            @Param("listingId") Long listingId,
            @Param("acceptedRequestId") Long acceptedRequestId
    );

    @Query("""
        SELECT p.id
        FROM PurchaseRequest p
        WHERE p.listing.id = :listingId
          AND p.buyer.id = :buyerId
          AND p.id <> :acceptedRequestId
          AND p.status = :pendingStatus
        """)
    List<Long> findOtherPendingRequestIds(
            @Param("listingId") Long listingId,
            @Param("buyerId") Long buyerId,
            @Param("acceptedRequestId") Long acceptedRequestId,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus
    );

    @Query("""
        SELECT p.id, p.buyer.id
        FROM PurchaseRequest p
        WHERE p.listing.id = :listingId
          AND p.id <> :acceptedRequestId
          AND p.status = :pendingStatus
        """)
    List<Object[]> findOtherPendingRecipients(
            @Param("listingId") Long listingId,
            @Param("acceptedRequestId") Long acceptedRequestId,
            @Param("pendingStatus") PurchaseRequestStatus pendingStatus
    );


    @Query(value = """
    SELECT p.id
    FROM purchase_requests p
    WHERE p.status = 'PENDING'
      AND p.expires_at < :now
      AND p.id > :afterId
    ORDER BY p.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findExpiredPendingRequestIds(
            @Param("now") LocalDateTime now,
            @Param("afterId") Long afterId
    );

    default List<Long> findExpiredPendingRequestIds(LocalDateTime now) {
        return findExpiredPendingRequestIds(now, 0L);
    }

    /**
     * Truy vấn các yêu cầu mua đang chờ bằng tham số kiểu enum (tương thích Hibernate 7).
     */
    @Query("""
            SELECT p.id, p.buyer.id
            FROM PurchaseRequest p
            WHERE p.listing.id = :listingId
              AND p.status = :status
            ORDER BY p.id
            """)
    List<Object[]> findPendingForModeration(
            @Param("listingId") Long listingId,
            @Param("status") PurchaseRequestStatus status
    );

    default List<Object[]> findPendingForModeration(Long listingId) {
        return findPendingForModeration(listingId, PurchaseRequestStatus.PENDING);
    }

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE purchase_requests
    SET status = 'ENDED'
    WHERE listing_id = :listingId
      AND status = 'PENDING'
    """, nativeQuery = true)
    int endPendingForModeration(
            @Param("listingId") Long listingId
    );

    @Query(value = """
    SELECT p.id, p.listing_id
    FROM purchase_requests p
    JOIN product_listings l ON l.id = p.listing_id
    WHERE p.status = 'PENDING'
      AND (
          p.buyer_id = :userId
          OR l.seller_id = :userId
      )
    ORDER BY p.listing_id ASC, p.id ASC
    """, nativeQuery = true)
    List<Object[]> findPendingAffectedByRestriction(
            @Param("userId") Long userId
    );

}
