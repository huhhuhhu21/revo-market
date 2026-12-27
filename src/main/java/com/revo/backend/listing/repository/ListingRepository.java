package com.revo.backend.listing.repository;

import com.revo.backend.listing.entity.ProductListing;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ListingRepository
        extends JpaRepository<ProductListing, Long>,
        JpaSpecificationExecutor<ProductListing> {

    boolean existsByVideoUrl(String videoUrl);

    @Override
    @EntityGraph(attributePaths = {"category", "seller"})
    Page<ProductListing> findAll(
            Specification<ProductListing> spec,
            Pageable pageable
    );

    @Query(value = """
        SELECT COUNT(*)
        FROM purchase_requests
        WHERE listing_id = :listingId
          AND status = 'PENDING'
          AND expires_at >= UTC_TIMESTAMP(3)
        """, nativeQuery = true)
    long countPendingRequests(
            @Param("listingId") Long listingId
    );

    @Query(value = """
        SELECT COUNT(*)
        FROM orders
        WHERE listing_id = :listingId
          AND status IN (
              'PENDING_PICKUP',
              'IN_TRANSIT',
              'DELIVERED',
              'PENDING_PAYMENT'
          )
        """, nativeQuery = true)
    long countActiveOrders(
            @Param("listingId") Long listingId
    );

    @Query(value = """
        SELECT COUNT(*)
        FROM orders
        WHERE listing_id = :listingId
          AND buyer_id = :buyerId
          AND status IN (
              'PENDING_PICKUP',
              'IN_TRANSIT',
              'DELIVERED',
              'COMPLETED',
              'PENDING_PAYMENT'
          )
        """, nativeQuery = true)
    long countViewableOrdersForBuyer(
            @Param("listingId") Long listingId,
            @Param("buyerId") Long buyerId
    );

    /**
     * Truy vấn lô các listingId mà buyer có đơn hàng thuộc nhóm được phép xem bài đăng theo B03 (tránh N+1).
     */
    @Query(value = """
        SELECT DISTINCT o.listing_id
        FROM orders o
        WHERE o.listing_id IN (:listingIds)
          AND o.buyer_id = :buyerId
          AND o.status IN (
              'PENDING_PICKUP',
              'IN_TRANSIT',
              'DELIVERED',
              'COMPLETED',
              'PENDING_PAYMENT'
          )
        """, nativeQuery = true)
    List<Long> findViewableListingIdsForBuyer(
            @Param("listingIds") Collection<Long> listingIds,
            @Param("buyerId") Long buyerId
    );


    /**
     * Đọc scalar sellerId không khóa và không nạp entity vào L1 cache để khóa User trước Listing.
     */
    @Query("""
        SELECT p.seller.id FROM ProductListing p
        WHERE p.id = :listingId
        """)
    Optional<Long> findSellerIdById(
            @Param("listingId") Long listingId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM ProductListing p
        WHERE p.id = :listingId
        """)
    Optional<ProductListing> findByIdForUpdate(
            @Param("listingId") Long listingId
    );



    @Query(value = """
    SELECT pr.listing_id
    FROM purchase_requests pr
    WHERE pr.listing_id IN (:listingIds)
      AND pr.status = 'PENDING'
      AND pr.expires_at >= UTC_TIMESTAMP(3)
    GROUP BY pr.listing_id
    """, nativeQuery = true)
    List<Long> findListingIdsWithPendingRequests(
            @Param("listingIds") Collection<Long> listingIds
    );

    @Query(value = """
    SELECT o.listing_id
    FROM orders o
    WHERE o.listing_id IN (:listingIds)
      AND o.status IN (
          'PENDING_PICKUP',
          'IN_TRANSIT',
          'DELIVERED',
          'PENDING_PAYMENT'
      )
    GROUP BY o.listing_id
    """, nativeQuery = true)
    List<Long> findListingIdsWithActiveOrders(
            @Param("listingIds") Collection<Long> listingIds
    );


    @Query(value = """
    SELECT COUNT(*)
    FROM orders o
    JOIN return_requests r ON r.order_id = o.id
    WHERE o.listing_id = :listingId
      AND o.status = 'RETURNED'
      AND o.cod_status = 'REFUNDED'
      AND o.cod_refunded_at IS NOT NULL
      AND r.status = 'RETURNED'
      AND r.returned_at IS NOT NULL
    """, nativeQuery = true)
    long countSuccessfullyReturnedOrders(
            @Param("listingId") Long listingId
    );

    @Query(value = """
    SELECT COUNT(*)
    FROM orders o
    JOIN return_requests r ON r.order_id = o.id
    WHERE o.listing_id = :listingId
      AND r.status IN (
          'PENDING_SELLER_RESPONSE',
          'PENDING',
          'AWAITING_HANDOVER',
          'RETURNING'
      )
    """, nativeQuery = true)
    long countUnfinishedReturns(
            @Param("listingId") Long listingId
    );

    /**
     * Thống kê số bài đăng chưa xóa mềm theo lô cho từng seller phục vụ ADMIN kiểm duyệt (E13, chống N+1).
     * Cột trả về: [seller_id, total_listings, active_public_listings, admin_hidden_listings].
     */
    @Query(value = """
    SELECT
        seller_id,
        COUNT(*),
        COALESCE(SUM(CASE WHEN status = 'AVAILABLE' AND is_admin_hidden = 0 THEN 1 ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN is_admin_hidden = 1 THEN 1 ELSE 0 END), 0)
    FROM product_listings
    WHERE seller_id IN (:sellerIds)
      AND is_deleted = 0
    GROUP BY seller_id
    """, nativeQuery = true)
    List<Object[]> countModerationStatsBySellerIds(
            @Param("sellerIds") Collection<Long> sellerIds
    );

}