package com.revo.backend.order.service;

import com.revo.backend.order.dto.AdminDeliveryFailedRequest;
import com.revo.backend.order.dto.AdminOrderPageResponse;
import com.revo.backend.order.dto.AdminPickupFailedRequest;
import com.revo.backend.order.dto.AdminPickupRequest;
import com.revo.backend.order.dto.AdminPickupResponse;
import com.revo.backend.order.dto.AdminReturnShippingRequest;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class AdminPickupFailedIntegrationTest {

    @Autowired
    private AdminPickupService adminPickupService;

    @Autowired
    private AdminDeliveryService adminDeliveryService;

    @Autowired
    private AdminOrderService adminOrderService;

    @Autowired
    private AdminReturnShippingService adminReturnShippingService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldCancelCodOrderRecordEventsAndCountSellerFaultInRealMySql() {
        TestFixture f = createFixture("COD", "NOT_COLLECTED", false);

        OffsetDateTime actualAt = f.baseTime.plusMinutes(20).atOffset(ZoneOffset.UTC);
        AdminPickupResponse response = adminPickupService.markPickupFailed(
                f.adminId,
                String.valueOf(f.orderId),
                new AdminPickupFailedRequest(actualAt, "Người bán hẹn nhưng không bàn giao hàng")
        );

        assertEquals(OrderStatus.CANCELED, response.status());
        assertEquals(CodStatus.NO_COLLECTION, response.codStatus());
        assertEquals(2, response.shippingTimeline().size());
        assertEquals("PICKUP_FAILED", response.shippingTimeline().get(0).eventType());
        assertEquals("ORDER_CANCELED", response.shippingTimeline().get(1).eventType());

        String listingStatus = jdbc.queryForObject(
                "SELECT status FROM product_listings WHERE id = ?",
                String.class,
                f.listingId
        );
        assertEquals("AVAILABLE", listingStatus);

        String cancelCode = jdbc.queryForObject(
                "SELECT cancel_code FROM orders WHERE id = ?",
                String.class,
                f.orderId
        );
        assertEquals("PICKUP_FAILED", cancelCode);

        OrderRepository.UserReputationCounts sellerRep = orderRepository.findUserReputationCounts(f.sellerId);
        assertEquals(1L, sellerRep.sellerFaultCanceledCount());

        Integer notifCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE ref_type = 'ORDER' AND ref_id = ? AND type = 'ORDER_PICKUP_FAILED'",
                Integer.class,
                f.orderId
        );
        assertEquals(2, notifCount);

        // Idempotent retry
        AdminPickupResponse retry = adminPickupService.markPickupFailed(
                f.adminId,
                String.valueOf(f.orderId),
                new AdminPickupFailedRequest(actualAt, "Người bán hẹn nhưng không bàn giao hàng")
        );
        assertEquals(OrderStatus.CANCELED, retry.status());
        assertEquals(2, retry.shippingTimeline().size());
    }

    @Test
    void shouldCancelOnlineHeldOrderAndRefundInRealMySql() {
        TestFixture f = createFixture("ONLINE", "HELD", true);

        OffsetDateTime actualAt = f.baseTime.plusMinutes(30).atOffset(ZoneOffset.UTC);
        AdminPickupResponse response = adminPickupService.markPickupFailed(
                f.adminId,
                String.valueOf(f.orderId),
                new AdminPickupFailedRequest(actualAt, "Không liên lạc được với người bán")
        );

        assertEquals(OrderStatus.CANCELED, response.status());
        assertEquals(CodStatus.REFUNDED, response.codStatus());
        assertEquals(3, response.shippingTimeline().size());
        assertEquals("PICKUP_FAILED", response.shippingTimeline().get(0).eventType());
        assertEquals("ORDER_CANCELED", response.shippingTimeline().get(1).eventType());
        assertEquals("COD_REFUNDED", response.shippingTimeline().get(2).eventType());

        List<String> notifTypes = jdbc.queryForList(
                "SELECT type FROM notifications WHERE ref_type = 'ORDER' AND ref_id = ? ORDER BY id ASC",
                String.class,
                f.orderId
        );
        assertEquals(List.of("ORDER_PICKUP_FAILED", "ORDER_PICKUP_FAILED", "COD_REFUNDED"), notifTypes);
    }

    @Test
    void shouldFilterCancelPendingOrdersInAdminOrdersAfterDeliveryFailed() {
        TestFixture f = createFixture("COD", "NOT_COLLECTED", false);

        OffsetDateTime pickedAt = f.baseTime.plusMinutes(10).atOffset(ZoneOffset.UTC);
        adminPickupService.pickupOrder(f.adminId, String.valueOf(f.orderId), new AdminPickupRequest(pickedAt, null));

        // Trước khi giao thất bại: không nằm trong CANCEL_PENDING
        AdminOrderPageResponse beforeFail = adminOrderService.getAdminOrders(
                f.adminId, 0, 20, "CANCEL_PENDING", "ALL", String.valueOf(f.orderId)
        );
        assertEquals(0, beforeFail.totalElements());

        // Sau khi báo giao thất bại: xuất hiện trong CANCEL_PENDING với hasCancellationPending = true
        OffsetDateTime failedAt = f.baseTime.plusMinutes(25).atOffset(ZoneOffset.UTC);
        adminDeliveryService.markDeliveryFailed(
                f.adminId,
                String.valueOf(f.orderId),
                new AdminDeliveryFailedRequest(failedAt, "Khách không nghe máy 3 lần")
        );

        AdminOrderPageResponse duringReturn = adminOrderService.getAdminOrders(
                f.adminId, 0, 20, "CANCEL_PENDING", "ALL", String.valueOf(f.orderId)
        );
        assertEquals(1, duringReturn.totalElements());
        assertEquals(f.orderId, duringReturn.items().get(0).id());
        assertTrue(duringReturn.items().get(0).hasCancellationPending());

        // Sau khi xác nhận chuyển hoàn: rời khỏi CANCEL_PENDING
        OffsetDateTime returnedAt = f.baseTime.plusMinutes(40).atOffset(ZoneOffset.UTC);
        adminReturnShippingService.complete(
                f.adminId,
                String.valueOf(f.orderId),
                new AdminReturnShippingRequest(returnedAt, "Đã trả hàng cho người bán")
        );

        AdminOrderPageResponse afterReturn = adminOrderService.getAdminOrders(
                f.adminId, 0, 20, "CANCEL_PENDING", "ALL", String.valueOf(f.orderId)
        );
        assertEquals(0, afterReturn.totalElements());
    }

    private TestFixture createFixture(String paymentMethod, String codStatus, boolean paidOnline) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long adminId = insertUser("ADMIN", "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime codCollectedAt = paidOnline ? createdAt.plusMinutes(5) : null;
        Long requestId = insertPurchaseRequest(listingId, buyerId, paymentMethod, createdAt);
        Long orderId = insertOrder(requestId, listingId, buyerId, sellerId, paymentMethod, codStatus, createdAt, codCollectedAt);

        return new TestFixture(adminId, sellerId, buyerId, listingId, orderId, paidOnline ? codCollectedAt : createdAt);
    }

    private Long insertUser(String role, String fullName, String email) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, password_hash, status, email_verified, login_failed_at) " +
                            "VALUES (?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', 'ACTIVE', 1, JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertCategory(String name) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO categories (name, status) VALUES (?, 'ACTIVE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, name);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertListing(Long sellerId, Long categoryId, String title) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, province, ward, status) " +
                            "VALUES (?, ?, ?, 'Mô tả test', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'IN_TRANSACTION')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertPurchaseRequest(Long listingId, Long buyerId, String paymentMethod, LocalDateTime createdAt) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 1000000, 25000, 'Buyer Test', '0901234567', '123 Test', 'Thành phố Hồ Chí Minh', 'Phường Bình Thạnh', 'ACCEPTED', ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setTimestamp(3, Timestamp.valueOf(createdAt));
            ps.setTimestamp(4, Timestamp.valueOf(createdAt.plusHours(48)));
            ps.setString(5, paymentMethod);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertOrder(
            Long requestId,
            Long listingId,
            Long buyerId,
            Long sellerId,
            String paymentMethod,
            String codStatus,
            LocalDateTime createdAt,
            LocalDateTime codCollectedAt
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, cod_collected_at, shipping_history, " +
                            "created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bình Thạnh', 'Thành phố Hồ Chí Minh', " +
                            "'123 Test', '0901234567', 'PENDING_PICKUP', ?, 1025000, ?, JSON_ARRAY(), ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, requestId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setString(5, codStatus);
            if (codCollectedAt != null) {
                ps.setTimestamp(6, Timestamp.valueOf(codCollectedAt));
            } else {
                ps.setNull(6, java.sql.Types.TIMESTAMP);
            }
            ps.setTimestamp(7, Timestamp.valueOf(createdAt));
            ps.setTimestamp(8, Timestamp.valueOf(createdAt));
            ps.setString(9, paymentMethod);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private record TestFixture(
            Long adminId,
            Long sellerId,
            Long buyerId,
            Long listingId,
            Long orderId,
            LocalDateTime baseTime
    ) {}
}
