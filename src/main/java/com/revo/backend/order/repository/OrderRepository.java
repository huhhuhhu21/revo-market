package com.revo.backend.order.repository;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.order.entity.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import com.revo.backend.order.entity.OrderStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.revo.backend.order.entity.CodStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @Query(value = """
        SELECT COUNT(*)
        FROM users
        WHERE id = :buyerId
          AND address_line IS NOT NULL AND TRIM(address_line) <> ''
          AND province IS NOT NULL AND TRIM(province) <> ''
          AND ward IS NOT NULL AND TRIM(ward) <> ''
        """, nativeQuery = true)
    long countBuyerWithSavedAddress(@Param("buyerId") Long buyerId);

    @EntityGraph(attributePaths = {"listing", "buyer", "seller"})
    @Query("""
        SELECT o
        FROM Order o
        WHERE (
            (:role = 'ALL' AND (
                o.buyer.id = :userId OR o.seller.id = :userId
            ))
            OR (:role = 'BUYER' AND o.buyer.id = :userId)
            OR (:role = 'SELLER' AND o.seller.id = :userId)
        )
        AND o.status IN :statuses
        ORDER BY o.createdAt DESC, o.id DESC
        """)
    Page<Order> findVisibleOrdersPage(
            @Param("userId") Long userId,
            @Param("role") String role,
            @Param("statuses") List<OrderStatus> statuses,
            Pageable pageable
    );

    @Query("""
        SELECT o
        FROM Order o
        JOIN FETCH o.listing l
        JOIN FETCH o.buyer b
        JOIN FETCH o.seller s
        WHERE (
            (:role = 'ALL' AND (
                b.id = :userId OR s.id = :userId
            ))
            OR (:role = 'BUYER' AND b.id = :userId)
            OR (:role = 'SELLER' AND s.id = :userId)
        )
        AND o.status IN :statuses
        ORDER BY o.createdAt DESC, o.id DESC
        """)
    List<Order> findVisibleOrders(
            @Param("userId") Long userId,
            @Param("role") String role,
            @Param("statuses") List<OrderStatus> statuses
    );

    @Query(value = """
        SELECT
            o.id,

            EXISTS (
                SELECT 1
                FROM return_requests r
                WHERE r.order_id = o.id
                  AND r.status IN (
                      'PENDING_SELLER_RESPONSE',
                      'PENDING',
                      'AWAITING_HANDOVER',
                      'RETURNING'
                  )
            ),


            (o.status = 'IN_TRANSIT' AND JSON_CONTAINS(
                o.shipping_history,
                JSON_OBJECT(
                    'event_type', 'CANCEL_REQUESTED'
                )
            )),

            (
                SELECT r.id
                FROM return_requests r
                WHERE r.order_id = o.id
                LIMIT 1
            ),

            (
                SELECT r.status
                FROM return_requests r
                WHERE r.order_id = o.id
                LIMIT 1
            )

        FROM orders o
        WHERE o.id IN (:orderIds)
        """, nativeQuery = true)
    List<Object[]> findOrderUiConditions(
            @Param("orderIds") List<Long> orderIds
    );

    @Query("""
        SELECT o
        FROM Order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer b
        JOIN FETCH o.seller s
        LEFT JOIN FETCH o.shipper
        LEFT JOIN FETCH o.canceledBy
        WHERE o.id = :orderId
        """)
    Optional<Order> findOrderDetailById(
            @Param("orderId") Long orderId
    );

    @Query("""
        SELECT o
        FROM Order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer b
        JOIN FETCH o.seller s
        LEFT JOIN FETCH o.shipper
        LEFT JOIN FETCH o.canceledBy
        WHERE o.id = :orderId
          AND (
              b.id = :userId
              OR s.id = :userId
          )
        """)
    Optional<Order> findVisibleOrderDetail(
            @Param("orderId") Long orderId,
            @Param("userId") Long userId
    );

    @Query(value = """
        SELECT
            jt.event_type,
            jt.actual_at,
            jt.recorded_at,
            jt.actor_type
        FROM orders o
        CROSS JOIN JSON_TABLE(
            o.shipping_history,
            '$[*]'
            COLUMNS (
                seq_no FOR ORDINALITY,
                event_type VARCHAR(64)
                    PATH '$.event_type',
                actual_at VARCHAR(40)
                    PATH '$.actual_at',
                recorded_at VARCHAR(40)
                    PATH '$.recorded_at',
                actor_type VARCHAR(24)
                    PATH '$.actor_type'
            )
        ) AS jt
        WHERE o.id = :orderId
        ORDER BY jt.seq_no ASC
        """, nativeQuery = true)
    List<Object[]> findShippingTimeline(
            @Param("orderId") Long orderId
    );

    @Query(value = """
        SELECT r.id
        FROM return_requests r
        WHERE r.order_id = :orderId
        """, nativeQuery = true)
    Optional<Long> findReturnRequestId(
            @Param("orderId") Long orderId
    );

    @Query(value = """
        SELECT COUNT(*)
        FROM return_requests r
        WHERE r.order_id = :orderId
          AND (
              (r.status = 'AWAITING_HANDOVER' AND r.return_shipper_id IS NULL)
              OR r.return_shipper_id = :shipperId
          )
        """, nativeQuery = true)
    long countShipperVisibleReturnForOrder(
            @Param("orderId") Long orderId,
            @Param("shipperId") Long shipperId
    );


    @Query("""
    SELECT o.listing.id
    FROM Order o
    WHERE o.id = :orderId
    """)
    Optional<Long> findListingIdByOrderId(
            @Param("orderId") Long orderId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
    SELECT o
    FROM Order o
    WHERE o.id = :orderId
    """)
    Optional<Order> findByIdForUpdate(
            @Param("orderId") Long orderId
    );

    @Query(value = """
    SELECT jt.recorded_at, jt.reason, jt.actor_type
    FROM orders o
    JOIN JSON_TABLE(
        o.shipping_history,
        '$[*]'
        COLUMNS (
            seq_no FOR ORDINALITY,
            event_type VARCHAR(64) PATH '$.event_type',
            recorded_at VARCHAR(48) PATH '$.recorded_at',
            reason VARCHAR(2000) PATH '$.reason',
            actor_type VARCHAR(24) PATH '$.actor_type'
        )
    ) AS jt
    WHERE o.id = :orderId
      AND jt.event_type = 'CANCEL_REQUESTED'
    ORDER BY jt.seq_no DESC
    """, nativeQuery = true)
    List<Object[]> findCancellationRequests(
            @Param("orderId") Long orderId
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
            shipping_history,
            '$',
            JSON_OBJECT(
                'event_type', 'CANCEL_REQUESTED',
                'actual_at', :isoAt,
                'recorded_at', :isoAt,
                'actor_type', :actorType,
                'actor_user_id', :actorUserId,
                'admin_id', NULL,
                'cancel_code', :cancelCode,
                'reason', :reason
            )
        ),
        updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendCancelRequestedEvent(
            @Param("orderId") Long orderId,
            @Param("isoAt") String isoAt,
            @Param("actorType") String actorType,
            @Param("actorUserId") Long actorUserId,
            @Param("reason") String reason,
            @Param("cancelCode") String cancelCode,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
            shipping_history,
            '$',
            JSON_OBJECT(
                'event_type', :eventType,
                'actual_at', :isoAt,
                'recorded_at', :isoAt,
                'actor_type', :actorType,
                'actor_user_id', :actorUserId,
                'admin_id', NULL,
                'reason', :reason
            )
        ),
        updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShippingEvent(
            @Param("orderId") Long orderId,
            @Param("eventType") String eventType,
            @Param("isoAt") String isoAt,
            @Param("actorType") String actorType,
            @Param("actorUserId") Long actorUserId,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );


    boolean existsByShipper_IdAndStatus(Long shipperId, OrderStatus status);

    @Query(
            value = """
        SELECT o
        FROM Order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer
        JOIN FETCH o.seller
        WHERE o.status = com.revo.backend.order.entity.OrderStatus.PENDING_PICKUP
          AND o.shipper IS NULL
          AND (:orderId IS NULL OR o.id = :orderId)
        ORDER BY o.createdAt ASC, o.id ASC
        """,
            countQuery = """
        SELECT COUNT(o)
        FROM Order o
        WHERE o.status = com.revo.backend.order.entity.OrderStatus.PENDING_PICKUP
          AND o.shipper IS NULL
          AND (:orderId IS NULL OR o.id = :orderId)
        """
    )
    Page<Order> findShipperAvailablePickupOrders(
            @Param("orderId") Long orderId,
            Pageable pageable
    );

    @Query(
            value = """
        SELECT o
        FROM Order o
        JOIN FETCH o.listing
        JOIN FETCH o.buyer
        JOIN FETCH o.seller
        JOIN FETCH o.shipper
        WHERE o.shipper.id = :shipperId
          AND (:orderId IS NULL OR o.id = :orderId)
          AND (:status IS NULL OR o.status = :status)
        ORDER BY o.updatedAt DESC, o.id DESC
        """,
            countQuery = """
        SELECT COUNT(o)
        FROM Order o
        WHERE o.shipper.id = :shipperId
          AND (:orderId IS NULL OR o.id = :orderId)
          AND (:status IS NULL OR o.status = :status)
        """
    )
    Page<Order> findShipperAssignedOrders(
            @Param("shipperId") Long shipperId,
            @Param("orderId") Long orderId,
            @Param("status") OrderStatus status,
            Pageable pageable
    );

    @Query(
            value = """
        SELECT o.*
        FROM orders o
        WHERE o.shipper_id = :shipperId
          AND (:orderId IS NULL OR o.id = :orderId)
          AND o.status = 'IN_TRANSIT'
          AND JSON_CONTAINS(
              o.shipping_history,
              JSON_OBJECT('event_type', 'CANCEL_REQUESTED')
          )
        ORDER BY o.updated_at DESC, o.id DESC
        """,
            countQuery = """
        SELECT COUNT(*)
        FROM orders o
        WHERE o.shipper_id = :shipperId
          AND (:orderId IS NULL OR o.id = :orderId)
          AND o.status = 'IN_TRANSIT'
          AND JSON_CONTAINS(
              o.shipping_history,
              JSON_OBJECT('event_type', 'CANCEL_REQUESTED')
          )
        """,
            nativeQuery = true
    )
    Page<Order> findShipperCancelPendingOrders(
            @Param("shipperId") Long shipperId,
            @Param("orderId") Long orderId,
            Pageable pageable
    );

    @Query(
            value = """
        SELECT o
        FROM Order o
        JOIN FETCH o.buyer
        JOIN FETCH o.seller
        LEFT JOIN FETCH o.shipper
        WHERE (:orderId IS NULL OR o.id = :orderId)
          AND (:status IS NULL OR o.status = :status)
          AND (:codStatus IS NULL OR o.codStatus = :codStatus)
        """,
            countQuery = """
        SELECT COUNT(o)
        FROM Order o
        WHERE (:orderId IS NULL OR o.id = :orderId)
          AND (:status IS NULL OR o.status = :status)
          AND (:codStatus IS NULL OR o.codStatus = :codStatus)
        """
    )
    Page<Order> findAdminOrders(
            @Param("orderId") Long orderId,
            @Param("status") OrderStatus status,
            @Param("codStatus") CodStatus codStatus,
            Pageable pageable
    );

    @Query(
            value = """
        SELECT o.*
        FROM orders o
        WHERE (:orderId IS NULL OR o.id = :orderId)
          AND o.status = 'IN_TRANSIT'
          AND JSON_CONTAINS(
              o.shipping_history,
              JSON_OBJECT('event_type', 'CANCEL_REQUESTED')
          )
          AND (:codStatus IS NULL OR o.cod_status = :codStatus)
        ORDER BY o.created_at DESC, o.id DESC
        """,
            countQuery = """
        SELECT COUNT(*)
        FROM orders o
        WHERE (:orderId IS NULL OR o.id = :orderId)
          AND o.status = 'IN_TRANSIT'
          AND JSON_CONTAINS(
              o.shipping_history,
              JSON_OBJECT('event_type', 'CANCEL_REQUESTED')
          )
          AND (:codStatus IS NULL OR o.cod_status = :codStatus)
        """,
            nativeQuery = true
    )
    Page<Order> findAdminCancelPendingOrders(
            @Param("orderId") Long orderId,
            @Param("codStatus") String codStatus,
            Pageable pageable
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'PICKED_UP',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'reason', NULL,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShipperPickupEvent(
            @Param("orderId") Long orderId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("shipperId") Long shipperId,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );


    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'DELIVERED',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'reason', NULL,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShipperDeliveryEvent(
            @Param("orderId") Long orderId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("shipperId") Long shipperId,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_REQUESTED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'BUYER',
            'actor_user_id', :buyerId,
            'admin_id', NULL,
            'return_request_id', :returnId,
            'reason', NULL
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnRequestedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("buyerId") Long buyerId,
            @Param("isoAt") String isoAt,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_SELLER_AGREED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SELLER',
            'actor_user_id', :sellerId,
            'admin_id', NULL,
            'return_request_id', :returnId,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnSellerAgreedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("sellerId") Long sellerId,
            @Param("isoAt") String isoAt,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_SELLER_DISPUTED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SELLER',
            'actor_user_id', :sellerId,
            'admin_id', NULL,
            'return_request_id', :returnId,
            'reason', :reason
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnSellerDisputedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("sellerId") Long sellerId,
            @Param("isoAt") String isoAt,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_SELLER_RESPONSE_EXPIRED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SYSTEM',
            'actor_user_id', NULL,
            'admin_id', NULL,
            'return_request_id', :returnId,
            'seller_response_deadline', :deadlineIso,
            'reason', 'Qua han nguoi ban phan hoi yeu cau tra hang'
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnSellerResponseExpiredEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("isoAt") String isoAt,
            @Param("deadlineIso") String deadlineIso,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_APPROVED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'ADMIN',
            'admin_id', :adminId,
            'actor_user_id', NULL,
            'return_request_id', :returnId,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnApprovedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("adminId") Long adminId,
            @Param("isoAt") String isoAt,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_HANDOVER',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'return_request_id', :returnId,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnHandoverEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("shipperId") Long shipperId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_RECEIVED',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'return_request_id', :returnId,
            'note', :note
        ),
        '$',
        JSON_OBJECT(
            'event_type', 'COD_REFUNDED',
            'actual_at', :recordedAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SYSTEM',
            'admin_id', NULL,
            'actor_user_id', NULL,
            'return_request_id', :returnId,
            'amount', :codAmount
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnReceiptEvents(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("shipperId") Long shipperId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("codAmount") Long codAmount,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_REJECTED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'ADMIN',
            'admin_id', :adminId,
            'actor_user_id', NULL,
            'return_request_id', :returnId,
            'reason', :reason
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnRejectedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("adminId") Long adminId,
            @Param("isoAt") String isoAt,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Query(value = """
    SELECT
     jt.actor_type,
     jt.actor_user_id,
     jt.reason,
     COALESCE(jt.actual_at, jt.recorded_at),
     jt.admin_id,
     jt.cancel_code
    FROM orders o
    JOIN JSON_TABLE(
     o.shipping_history,
     '$[*]'
     COLUMNS (
      seq_no FOR ORDINALITY,
      event_type VARCHAR(64) PATH '$.event_type',
      actor_type VARCHAR(24) PATH '$.actor_type',
      actor_user_id BIGINT PATH '$.actor_user_id',
      reason VARCHAR(2000) PATH '$.reason',
      actual_at VARCHAR(48) PATH '$.actual_at',
      recorded_at VARCHAR(48) PATH '$.recorded_at',
      admin_id BIGINT PATH '$.admin_id',
      cancel_code VARCHAR(32) PATH '$.cancel_code'
     )
    ) jt
    WHERE o.id = :orderId
    AND jt.event_type = 'CANCEL_REQUESTED'
    ORDER BY jt.seq_no DESC
    LIMIT 1
    """, nativeQuery = true)
    List<Object[]> findReturnShippingCancellationBasis(
            @Param("orderId") Long orderId
    );

    @Query(value = """
    SELECT jt.actual_at
    FROM orders o
    JOIN JSON_TABLE(
        o.shipping_history,
        '$[*]'
        COLUMNS (
            seq_no FOR ORDINALITY,
            event_type VARCHAR(64)
                PATH '$.event_type',
            actual_at VARCHAR(48)
                PATH '$.actual_at'
        )
    ) jt
    WHERE o.id = :orderId
      AND jt.event_type = 'RETURN_SHIPPING_COMPLETED'
    ORDER BY jt.seq_no DESC
    LIMIT 1
    """, nativeQuery = true)
    List<String> findReturnShippingCompletedTimes(
            @Param("orderId") Long orderId
    );

    @Query(value = """
    SELECT COUNT(*)
    FROM orders o
    JOIN JSON_TABLE(
        o.shipping_history,
        '$[*]'
        COLUMNS (
            event_type VARCHAR(64)
                PATH '$.event_type'
        )
    ) jt
    WHERE o.id = :orderId
      AND jt.event_type IN (
          'DELIVERED',
          'DELIVERY_REPORTED_LATE',
          'RETURN_SHIPPING_CONFLICT'
      )
    """, nativeQuery = true)
    long countDeliveryEvidence(
            @Param("orderId") Long orderId
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_SHIPPING_COMPLETED',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'reason', :cancelReason,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShipperReturnShippingCompletedEvent(
            @Param("orderId") Long orderId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("shipperId") Long shipperId,
            @Param("cancelReason") String cancelReason,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );

    @Query(value = """
    SELECT o.id
    FROM orders o
    WHERE o.status = 'PENDING_PICKUP'
      AND o.picked_up_at IS NULL
      AND (
          (o.payment_method = 'COD' AND o.cod_status = 'NOT_COLLECTED' AND o.created_at < :cutoff)
          OR (o.payment_method = 'ONLINE' AND o.cod_status = 'HELD' AND COALESCE(o.cod_collected_at, o.created_at) < :cutoff)
      )
      AND o.id > :afterId
    ORDER BY o.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findExpiredPickupOrderIds(
            @Param("cutoff") LocalDateTime cutoff,
            @Param("afterId") Long afterId
    );

    default List<Long> findExpiredPickupOrderIds(LocalDateTime cutoff) {
        return findExpiredPickupOrderIds(cutoff, 0L);
    }

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'COD_REFUNDED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SYSTEM',
            'admin_id', NULL,
            'actor_user_id', NULL,
            'buyer_id', :buyerId,
            'amount', :refundAmount,
            'reason', :reason
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendCodRefundedEvent(
            @Param("orderId") Long orderId,
            @Param("buyerId") Long buyerId,
            @Param("refundAmount") Long refundAmount,
            @Param("isoAt") String isoAt,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_HANDOVER_EXPIRED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SYSTEM',
            'admin_id', NULL,
            'actor_user_id', NULL,
            'return_request_id', :returnId,
            'return_deadline', :deadlineIso,
            'reason', 'Qua han ban giao hang tra'
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnHandoverExpiredEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("isoAt") String isoAt,
            @Param("deadlineIso") String deadlineIso,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'RETURN_HANDOVER_FAILED',
            'actual_at', :actualAt,
            'recorded_at', :recordedAt,
            'actor_type', 'SHIPPER',
            'admin_id', NULL,
            'actor_user_id', :shipperId,
            'return_request_id', :returnId,
            'reason', :reason
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendReturnHandoverFailedEvent(
            @Param("orderId") Long orderId,
            @Param("returnId") Long returnId,
            @Param("shipperId") Long shipperId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Query(value = """
    SELECT o.id
    FROM orders o
    WHERE o.status = 'DELIVERED'
      AND o.cod_status = 'HELD'
      AND o.delivered_at IS NOT NULL
      AND COALESCE(o.delivered_recorded_at, o.delivered_at) <= :cutoff
      AND o.completed_at IS NULL
      AND o.cod_collected_at IS NOT NULL
      AND o.cod_settled_at IS NULL
      AND o.cod_refunded_at IS NULL
      AND o.id > :afterId
      AND NOT EXISTS (
          SELECT 1
          FROM return_requests r
          WHERE r.order_id = o.id
            AND r.status NOT IN (
                'REJECTED',
                'HANDOVER_EXPIRED'
            )
      )
    ORDER BY o.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findAutoCompletableOrderIds(
            @Param("cutoff") LocalDateTime cutoff,
            @Param("afterId") Long afterId
    );

    default List<Long> findAutoCompletableOrderIds(LocalDateTime cutoff) {
        return findAutoCompletableOrderIds(cutoff, 0L);
    }

    @Query(value = """
    SELECT o.id
    FROM orders o
    WHERE o.status = 'COMPLETED'
      AND o.cod_status = 'HELD'
      AND o.delivered_at IS NOT NULL
      AND COALESCE(o.delivered_recorded_at, o.delivered_at) <= :cutoff
      AND o.completed_at IS NOT NULL
      AND o.cod_collected_at IS NOT NULL
      AND o.cod_settled_at IS NULL
      AND o.cod_refunded_at IS NULL
      AND o.canceled_at IS NULL
      AND o.id > :afterId
      AND NOT EXISTS (
          SELECT 1
          FROM return_requests r
          WHERE r.order_id = o.id
            AND r.status NOT IN (
                'REJECTED',
                'HANDOVER_EXPIRED'
            )
      )
    ORDER BY o.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findCodSettlementCandidates(
            @Param("cutoff") LocalDateTime cutoff,
            @Param("afterId") Long afterId
    );

    default List<Long> findCodSettlementCandidates(LocalDateTime cutoff) {
        return findCodSettlementCandidates(cutoff, 0L);
    }

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'COD_SETTLED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'SYSTEM',
            'admin_id', NULL,
            'actor_user_id', NULL,
            'seller_id', :sellerId,
            'amount', :codAmount,
            'platform_fee_amount', :platformFeeAmount,
            'seller_payout_amount', :sellerPayoutAmount
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendCodSettledEvent(
            @Param("orderId") Long orderId,
            @Param("sellerId") Long sellerId,
            @Param("codAmount") Long codAmount,
            @Param("platformFeeAmount") Long platformFeeAmount,
            @Param("sellerPayoutAmount") Long sellerPayoutAmount,
            @Param("isoAt") String isoAt,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
        shipping_history,
        '$',
        JSON_OBJECT(
            'event_type', 'COD_SETTLED',
            'actual_at', :isoAt,
            'recorded_at', :isoAt,
            'actor_type', 'ADMIN',
            'admin_id', :adminId,
            'actor_user_id', NULL,
            'seller_id', :sellerId,
            'amount', :codAmount,
            'platform_fee_amount', :platformFeeAmount,
            'seller_payout_amount', :sellerPayoutAmount,
            'note', :note
        )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendAdminCodSettledEvent(
            @Param("orderId") Long orderId,
            @Param("sellerId") Long sellerId,
            @Param("codAmount") Long codAmount,
            @Param("platformFeeAmount") Long platformFeeAmount,
            @Param("sellerPayoutAmount") Long sellerPayoutAmount,
            @Param("adminId") Long adminId,
            @Param("isoAt") String isoAt,
            @Param("note") String note,
            @Param("now") LocalDateTime now
    );


    @Query("""
    SELECT o.id
    FROM Order o
    WHERE o.listing.id = :listingId
      AND o.status IN :statuses
    ORDER BY o.id
    """)
    List<Long> findModerationOrderIds(
            @Param("listingId") Long listingId,
            @Param("statuses") List<OrderStatus> statuses
    );

    @Query(value = """
    SELECT id
    FROM orders
    WHERE (buyer_id = :userId OR seller_id = :userId)
      AND status IN ('PENDING_PAYMENT','PENDING_PICKUP', 'IN_TRANSIT')
    ORDER BY id ASC
    """, nativeQuery = true)
    List<Long> findOrdersAffectedByRestriction(
            @Param("userId") Long userId
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
     shipping_history,
     '$',
     JSON_OBJECT(
      'event_type', 'PICKUP_FAILED',
      'actual_at', :actualAt,
      'recorded_at', :recordedAt,
      'actor_type', 'SHIPPER',
      'admin_id', NULL,
      'actor_user_id', :shipperId,
      'reason', :reason
     ),
     '$',
     JSON_OBJECT(
      'event_type', 'ORDER_CANCELED',
      'actual_at', :actualAt,
      'recorded_at', :recordedAt,
      'actor_type', 'SHIPPER',
      'admin_id', NULL,
      'actor_user_id', :shipperId,
      'cancel_code', 'PICKUP_FAILED',
      'reason', :reason
     )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShipperPickupFailedEvents(
            @Param("orderId") Long orderId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("shipperId") Long shipperId,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Modifying(flushAutomatically = true)
    @Query(value = """
    UPDATE orders
    SET shipping_history = JSON_ARRAY_APPEND(
     shipping_history,
     '$',
     JSON_OBJECT(
      'event_type', 'DELIVERY_FAILED',
      'actual_at', :actualAt,
      'recorded_at', :recordedAt,
      'actor_type', 'SHIPPER',
      'admin_id', NULL,
      'actor_user_id', :shipperId,
      'reason', :reason
     ),
     '$',
     JSON_OBJECT(
      'event_type', 'CANCEL_REQUESTED',
      'actual_at', :actualAt,
      'recorded_at', :recordedAt,
      'actor_type', 'SHIPPER',
      'admin_id', NULL,
      'actor_user_id', :shipperId,
      'cancel_code', 'DELIVERY_FAILED',
      'reason', :reason
     )
    ),
    updated_at = :now
    WHERE id = :orderId
    """, nativeQuery = true)
    int appendShipperDeliveryFailedEvents(
            @Param("orderId") Long orderId,
            @Param("actualAt") String actualAt,
            @Param("recordedAt") String recordedAt,
            @Param("shipperId") Long shipperId,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now
    );

    @Query(value = """
    SELECT o.id
    FROM orders o
    WHERE o.status = 'PENDING_PAYMENT'
    AND o.payment_expires_at IS NOT NULL
    AND o.payment_expires_at < :now
    AND o.id > :afterId
    ORDER BY o.id ASC
    LIMIT 100
    """, nativeQuery = true)
    List<Long> findExpiredPaymentOrderIds(
            @Param("now") LocalDateTime now,
            @Param("afterId") Long afterId
    );

    default List<Long> findExpiredPaymentOrderIds(LocalDateTime now) {
        return findExpiredPaymentOrderIds(now, 0L);
    }

    /**
     * Tổng hợp chỉ số uy tín bán/mua của 1 user bằng đúng 1 truy vấn SQL,
     * tận dụng covering index idx_orders_seller_status và idx_orders_buyer_status.
     */
    record UserReputationCounts(
            long completedSalesCount,
            long returnedSalesCount,
            long sellerFaultCanceledCount,
            long completedPurchasesCount,
            long deliveryFailedCount,
            long buyerFaultCanceledCount
    ) {}

    @Query(value = """
    SELECT
        s.completed_sales_count,
        s.returned_sales_count,
        s.seller_fault_canceled_count,
        b.completed_purchases_count,
        b.delivery_failed_count,
        b.buyer_fault_canceled_count
    FROM (
        SELECT
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' AND cod_status = 'SETTLED' THEN 1 ELSE 0 END), 0) AS completed_sales_count,
            COALESCE(SUM(CASE WHEN status = 'RETURNED' THEN 1 ELSE 0 END), 0) AS returned_sales_count,
            COALESCE(SUM(CASE WHEN status = 'CANCELED'
                              AND cancel_code IN ('SELLER_CANCEL_BEFORE_PICKUP', 'PICKUP_EXPIRED', 'PICKUP_FAILED')
                              THEN 1 ELSE 0 END), 0) AS seller_fault_canceled_count
        FROM orders
        WHERE seller_id = :userId
    ) s
    CROSS JOIN (
        SELECT
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' AND cod_status = 'SETTLED' THEN 1 ELSE 0 END), 0) AS completed_purchases_count,
            COALESCE(SUM(CASE WHEN status = 'CANCELED'
                              AND cancel_code = 'DELIVERY_FAILED'
                              THEN 1 ELSE 0 END), 0) AS delivery_failed_count,
            COALESCE(SUM(CASE WHEN status = 'CANCELED'
                              AND cancel_code IN ('BUYER_CANCEL_BEFORE_PICKUP', 'DELIVERY_FAILED', 'BUYER_CANCEL_IN_TRANSIT', 'PAYMENT_EXPIRED')
                              THEN 1 ELSE 0 END), 0) AS buyer_fault_canceled_count
        FROM orders
        WHERE buyer_id = :userId
    ) b
    """, nativeQuery = true)
    List<Object[]> findUserReputationRows(@Param("userId") Long userId);

    default UserReputationCounts findUserReputationCounts(Long userId) {
        List<Object[]> rows = findUserReputationRows(userId);
        if (rows == null || rows.isEmpty()) {
            return new UserReputationCounts(0L, 0L, 0L, 0L, 0L, 0L);
        }
        Object[] row = rows.get(0);
        return new UserReputationCounts(
                row[0] == null ? 0L : ((Number) row[0]).longValue(),
                row[1] == null ? 0L : ((Number) row[1]).longValue(),
                row[2] == null ? 0L : ((Number) row[2]).longValue(),
                row[3] == null ? 0L : ((Number) row[3]).longValue(),
                row[4] == null ? 0L : ((Number) row[4]).longValue(),
                row[5] == null ? 0L : ((Number) row[5]).longValue()
        );
    }

    /**
     * Truy vấn uy tín phía người mua theo lô cho một tập buyerIds (chống N+1 ở C03).
     */
    @Query(value = """
    SELECT
        buyer_id,
        COALESCE(SUM(CASE WHEN status = 'COMPLETED' AND cod_status = 'SETTLED' THEN 1 ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN status = 'CANCELED' AND cancel_code = 'DELIVERY_FAILED' THEN 1 ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN status = 'CANCELED'
            AND cancel_code IN ('BUYER_CANCEL_BEFORE_PICKUP', 'DELIVERY_FAILED', 'BUYER_CANCEL_IN_TRANSIT', 'PAYMENT_EXPIRED')
            THEN 1 ELSE 0 END), 0)
    FROM orders
    WHERE buyer_id IN (:buyerIds)
    GROUP BY buyer_id
    """, nativeQuery = true)
    List<Object[]> findBuyerReputationRows(@Param("buyerIds") Collection<Long> buyerIds);

    default Map<Long, PublicUserProfileResponse.BuyerReputation> findBuyerReputationsByBuyerIds(
            Collection<Long> buyerIds
    ) {
        Map<Long, PublicUserProfileResponse.BuyerReputation> result = new HashMap<>();
        if (buyerIds == null || buyerIds.isEmpty()) {
            return result;
        }
        for (Long buyerId : buyerIds) {
            if (buyerId != null) {
                result.putIfAbsent(
                        buyerId,
                        new PublicUserProfileResponse.BuyerReputation(0L, 0L, 0L, null)
                );
            }
        }
        if (result.isEmpty()) {
            return result;
        }
        for (Object[] row : findBuyerReputationRows(result.keySet())) {
            Long buyerId = ((Number) row[0]).longValue();
            long completedPurchases = row[1] == null ? 0L : ((Number) row[1]).longValue();
            long deliveryFailed = row[2] == null ? 0L : ((Number) row[2]).longValue();
            long buyerFaultCanceled = row[3] == null ? 0L : ((Number) row[3]).longValue();
            PublicUserProfileResponse.BuyerReputation buyerRep =
                    PublicUserProfileResponse.ReputationSummary.fromCounts(
                            0L, 0L, 0L,
                            completedPurchases,
                            deliveryFailed,
                            buyerFaultCanceled
                    ).buyer();
            result.put(buyerId, buyerRep);
        }
        return result;
    }
}