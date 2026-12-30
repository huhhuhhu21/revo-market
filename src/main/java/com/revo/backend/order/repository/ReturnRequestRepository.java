
package com.revo.backend.order.repository;

import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.time.LocalDateTime;
import java.util.List;
public interface ReturnRequestRepository
        extends JpaRepository<ReturnRequest, Long> {

    Optional<ReturnRequest> findByOrder_Id(Long orderId);

    boolean existsByReturnShipper_IdAndStatus(Long returnShipperId, ReturnStatus status);

    @Query(
            value = """
        SELECT r
        FROM ReturnRequest r
        JOIN FETCH r.order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer
        JOIN FETCH o.seller
        WHERE r.status = com.revo.backend.order.entity.ReturnStatus.AWAITING_HANDOVER
          AND r.returnShipper IS NULL
          AND (:orderId IS NULL OR o.id = :orderId)
        ORDER BY r.returnDeadline ASC, r.id ASC
        """,
            countQuery = """
        SELECT COUNT(r)
        FROM ReturnRequest r
        WHERE r.status = com.revo.backend.order.entity.ReturnStatus.AWAITING_HANDOVER
          AND r.returnShipper IS NULL
          AND (:orderId IS NULL OR r.order.id = :orderId)
        """
    )
    Page<ReturnRequest> findShipperAvailableHandoverReturns(
            @Param("orderId") Long orderId,
            Pageable pageable
    );

    @Query(
            value = """
        SELECT r
        FROM ReturnRequest r
        JOIN FETCH r.order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer
        JOIN FETCH o.seller
        JOIN FETCH r.returnShipper
        WHERE r.returnShipper.id = :shipperId
          AND (:orderId IS NULL OR o.id = :orderId)
          AND (:status IS NULL OR r.status = :status)
        ORDER BY r.createdAt DESC, r.id DESC
        """,
            countQuery = """
        SELECT COUNT(r)
        FROM ReturnRequest r
        WHERE r.returnShipper.id = :shipperId
          AND (:orderId IS NULL OR r.order.id = :orderId)
          AND (:status IS NULL OR r.status = :status)
        """
    )
    Page<ReturnRequest> findShipperAssignedReturns(
            @Param("shipperId") Long shipperId,
            @Param("orderId") Long orderId,
            @Param("status") ReturnStatus status,
            Pageable pageable
    );


    @Query(
            value = """
        SELECT r.*
        FROM return_requests r
        WHERE (:status IS NULL OR r.status = :status)
          AND (:orderId IS NULL OR r.order_id = :orderId)
        ORDER BY
            CASE r.status
                WHEN 'PENDING' THEN 0
                WHEN 'PENDING_SELLER_RESPONSE' THEN 1
                WHEN 'AWAITING_HANDOVER' THEN 2
                WHEN 'RETURNING' THEN 3
                WHEN 'REJECTED' THEN 4
                WHEN 'HANDOVER_EXPIRED' THEN 5
                WHEN 'RETURNED' THEN 6
                ELSE 7
            END ASC,
            r.created_at ASC,
            r.id ASC
        """,
            countQuery = """
        SELECT COUNT(*)
        FROM return_requests r
        WHERE (:status IS NULL OR r.status = :status)
          AND (:orderId IS NULL OR r.order_id = :orderId)
        """,
            nativeQuery = true
    )
    Page<ReturnRequest> findAdminReturns(
            @Param("status") String status,
            @Param("orderId") Long orderId,
            Pageable pageable
    );

    // Tìm orderId của yêu cầu trả hàng.
    // Chưa khóa dữ liệu tại bước này.
    @Query("""
    SELECT r.order.id
    FROM ReturnRequest r
    WHERE r.id = :returnId
    """)
    Optional<Long> findOrderIdByReturnId(
            @Param("returnId") Long returnId
    );

    // Chỉ gọi sau khi đã khóa Order tương ứng.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
    SELECT r
    FROM ReturnRequest r
    WHERE r.id = :returnId
    """)
    Optional<ReturnRequest> findByIdForUpdate(
            @Param("returnId") Long returnId
    );

    @Query(value = """
    SELECT r.id
    FROM return_requests r
    WHERE r.status = 'AWAITING_HANDOVER'
      AND r.return_deadline IS NOT NULL
      AND r.return_deadline < :now
      AND r.handed_over_at IS NULL
      AND r.id > :afterId
    ORDER BY r.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findExpiredHandoverIds(
            @Param("now") LocalDateTime now,
            @Param("afterId") Long afterId
    );

    default List<Long> findExpiredHandoverIds(LocalDateTime now) {
        return findExpiredHandoverIds(now, 0L);
    }

    @Query(value = """
    SELECT r.id
    FROM return_requests r
    WHERE r.status = 'PENDING_SELLER_RESPONSE'
      AND r.seller_responded_at IS NULL
      AND r.seller_response_deadline IS NOT NULL
      AND r.seller_response_deadline < :now
      AND r.id > :afterId
    ORDER BY r.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findExpiredSellerResponseIds(
            @Param("now") LocalDateTime now,
            @Param("afterId") Long afterId
    );

    default List<Long> findExpiredSellerResponseIds(LocalDateTime now) {
        return findExpiredSellerResponseIds(now, 0L);
    }

}
