package com.revo.backend.payment.service;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.auth.service.AuthService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.order.dto.CreateOrderRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.dto.OrderPageResponse;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.service.OrderService;
import com.revo.backend.order.service.PaymentExpirationService;
import com.revo.backend.payment.dto.CreatePaymentResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
class Wave6VnpayAutoAcceptAndEmailIntegrationTest {

    @Autowired
    private VnpayService vnpayService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentExpirationService paymentExpirationService;

    @Autowired
    private AuthService authService;

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager entityManager;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Value("${app.vnpay.tmn-code}")
    private String vnpayTmnCode;

    @Value("${app.vnpay.hash-secret}")
    private String vnpayHashSecret;

    @BeforeEach
    void resetMailMock() {
        reset(javaMailSender);
    }

    @Test
    @Transactional
    void directOrderCodCreatesPendingPickupAndOnlineCreates15mPendingPaymentWithVnpaySuccess() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s1_" + tag + "@test.local", uniquePhone("091"));
        Long buyer1Id = insertUser("USER", "ACTIVE", "Buyer1 " + tag, "b1_" + tag + "@test.local", uniquePhone("092"));
        Long buyer2Id = insertUser("USER", "ACTIVE", "Buyer2 " + tag, "b2_" + tag + "@test.local", uniquePhone("093"));
        Long categoryId = insertCategory("Cat " + tag);
        Long codListingId = insertAvailableListing(sellerId, categoryId, "Laptop COD " + tag, 2_000_000L);
        Long onlineListingId = insertAvailableListing(sellerId, categoryId, "Watch Online " + tag, 1_500_000L);

        // 1. Đặt mua COD trực tiếp -> PENDING_PICKUP ngay lập tức, giá = đúng listedPrice
        OrderDetailResponse codOrder = orderService.createOrder(
                buyer1Id, buildDirectOrder(codListingId, PaymentMethod.COD)
        );
        assertEquals(OrderStatus.PENDING_PICKUP, codOrder.status());
        assertEquals(2_000_000L, codOrder.transactionPrice());
        assertNull(codOrder.paymentExpiresAt());
        flushAndClear();
        assertEquals("IN_TRANSACTION", jdbc.queryForObject(
                "SELECT status FROM product_listings WHERE id = ?", String.class, codListingId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'ORDER' AND ref_id = ? AND type = 'ORDER_CREATED'",
                Integer.class, sellerId, codOrder.id()));

        // 2. Đặt mua ONLINE trực tiếp -> PENDING_PAYMENT hạn 15 phút
        OrderDetailResponse onlineOrder = orderService.createOrder(
                buyer2Id, buildDirectOrder(onlineListingId, PaymentMethod.ONLINE)
        );
        assertEquals(OrderStatus.PENDING_PAYMENT, onlineOrder.status());
        assertEquals(1_500_000L, onlineOrder.transactionPrice());
        assertNotNull(onlineOrder.paymentExpiresAt());
        assertEquals(15L, Duration.between(onlineOrder.createdAt(), onlineOrder.paymentExpiresAt()).toMinutes());

        // 3. P01 tạo link VNPay và giả lập callback 00/00 thành công
        CreatePaymentResponse payment = vnpayService.createPaymentUrl(buyer2Id, onlineOrder.id(), "127.0.0.1");
        assertNotNull(payment.expiresAt());
        long linkMinutesFromNow = Duration.between(OffsetDateTime.now(ZoneOffset.UTC), payment.expiresAt()).toMinutes();
        assertTrue(linkMinutesFromNow >= 13 && linkMinutesFromNow <= 15,
                "Expected link TTL ~15m, got minutes=" + linkMinutesFromNow);

        Map<String, String> ipnResult = vnpayService.handleVnpayCallback(
                buildSignedVnpayParams(payment.txnRef(), payment.amount(), "00", "00", "VNP10001")
        );
        assertEquals("00", ipnResult.get("RspCode"));

        flushAndClear();
        assertEquals("PENDING_PICKUP", jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, onlineOrder.id()));
        assertEquals("HELD", jdbc.queryForObject(
                "SELECT cod_status FROM orders WHERE id = ?", String.class, onlineOrder.id()));
    }

    @Test
    @Transactional
    void expiredOnlineDirectOrderReleasesListingForNextBuyer() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s2_" + tag + "@test.local", uniquePhone("094"));
        Long buyerAId = insertUser("USER", "ACTIVE", "BuyerA " + tag, "ba_" + tag + "@test.local", uniquePhone("095"));
        Long buyerBId = insertUser("USER", "ACTIVE", "BuyerB " + tag, "bb_" + tag + "@test.local", uniquePhone("096"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Camera " + tag, 3_000_000L);

        OrderDetailResponse orderA = orderService.createOrder(
                buyerAId, buildDirectOrder(listingId, PaymentMethod.ONLINE)
        );
        assertEquals(OrderStatus.PENDING_PAYMENT, orderA.status());

        // Khi bài đang IN_TRANSACTION, Buyer B không thể đặt mua trùng
        BusinessException blocked = assertThrows(
                BusinessException.class,
                () -> orderService.createOrder(buyerBId, buildDirectOrder(listingId, PaymentMethod.COD))
        );
        assertEquals(ErrorCode.LISTING_NOT_AVAILABLE, blocked.getErrorCode());

        // Đơn của Buyer A quá hạn 15 phút -> PaymentExpirationService hủy đơn và mở lại bài
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1).truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("UPDATE orders SET payment_expires_at = ? WHERE id = ?", Timestamp.valueOf(past), orderA.id());
        flushAndClear();

        assertTrue(paymentExpirationService.cancelIfExpired(orderA.id()));
        flushAndClear();
        assertEquals("AVAILABLE", jdbc.queryForObject(
                "SELECT status FROM product_listings WHERE id = ?", String.class, listingId));

        // Buyer B đặt mua thành công sau khi bài được mở lại
        OrderDetailResponse orderB = orderService.createOrder(
                buyerBId, buildDirectOrder(listingId, PaymentMethod.COD)
        );
        assertEquals(OrderStatus.PENDING_PICKUP, orderB.status());
    }

    @Test
    @Transactional
    void sellerCannotCancelPendingPaymentCanPayDefendsStatusAndBuyerCancelReducesReputationInA14() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s4_" + tag + "@test.local", uniquePhone("083"));
        Long buyerId = insertUser("USER", "ACTIVE", "Buyer " + tag, "b4_" + tag + "@test.local", uniquePhone("084"));
        Long otherSellerId = insertUser("USER", "ACTIVE", "Seller2 " + tag, "s4b_" + tag + "@test.local", uniquePhone("085"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Speaker " + tag, 1_200_000L);

        // Tạo 1 đơn COMPLETED+SETTLED trước cho buyer để thấy receiveRate thay đổi từ 100.0 -> 50.0
        insertCompletedHistoricalOrder(categoryId, otherSellerId, buyerId);

        OrderDetailResponse order = orderService.createOrder(
                buyerId, buildDirectOrder(listingId, PaymentMethod.ONLINE)
        );
        Long orderId = order.id();

        // Kiểm tra cờ canPay & canCancel trên C08 & C09
        OrderDetailResponse sellerC09 = orderService.getOrderDetail(sellerId, String.valueOf(orderId));
        assertFalse(sellerC09.canCancel());
        assertFalse(sellerC09.canPay());

        OrderPageResponse sellerC08 = orderService.getOrders(sellerId, "SELLER", "PROCESSING", 0, 10);
        assertFalse(sellerC08.items().stream().filter(i -> i.id().equals(orderId)).findFirst().orElseThrow().canCancel());

        OrderDetailResponse buyerC09 = orderService.getOrderDetail(buyerId, String.valueOf(orderId));
        assertTrue(buyerC09.canCancel());
        assertTrue(buyerC09.canPay());

        // Phòng thủ canPay: nếu bài đăng bị admin ẩn, canPay phải thành false
        jdbc.update("UPDATE product_listings SET is_admin_hidden = 1 WHERE id = ?", listingId);
        flushAndClear();
        assertFalse(orderService.getOrderDetail(buyerId, String.valueOf(orderId)).canPay());
        assertFalse(orderService.getOrders(buyerId, "BUYER", "PROCESSING", 0, 10)
                .items().stream().filter(i -> i.id().equals(orderId)).findFirst().orElseThrow().canPay());
        jdbc.update("UPDATE product_listings SET is_admin_hidden = 0 WHERE id = ?", listingId);
        flushAndClear();

        // Seller gọi C10 trên đơn PENDING_PAYMENT -> 403 SELLER_CANNOT_CANCEL_PENDING_PAYMENT
        BusinessException sellerCancelEx = assertThrows(
                BusinessException.class,
                () -> orderService.cancelOrder(sellerId, String.valueOf(orderId), "Không muốn bán nữa")
        );
        assertEquals(ErrorCode.SELLER_CANNOT_CANCEL_PENDING_PAYMENT, sellerCancelEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, sellerCancelEx.getErrorCode().getHttpStatus());

        // Buyer gọi C10 hủy thành công -> BUYER_CANCEL_BEFORE_PICKUP bị tính vào buyerFaultCanceledCount ở A14
        OrderService.CancelResult cancelResult =
                orderService.cancelOrder(buyerId, String.valueOf(orderId), "Đổi ý không mua nữa");
        assertEquals(OrderStatus.CANCELED, cancelResult.detail().status());

        flushAndClear();
        PublicUserProfileResponse publicProfile = authService.getPublicProfile(buyerId);
        assertEquals(1L, publicProfile.reputation().buyer().completedPurchasesCount());
        assertEquals(1L, publicProfile.reputation().buyer().buyerFaultCanceledCount());
        assertEquals(new BigDecimal("50.0"), publicProfile.reputation().buyer().receiveRate());
    }

    /**
     * Test KHÔNG gắn @Transactional để xác minh thật sự TransactionSynchronization.afterCommit()
     * kích hoạt emailTaskExecutor bất đồng bộ sau commit, và lỗi SMTP không bao giờ rollback giao dịch VNPay.
     */
    @Test
    void asyncPaymentEmailsFireAfterCommitAndSmtpFailureDoesNotRollbackVnpayCallback() {
        String tag = randomTag();
        String sellerEmail = "async_s_" + tag + "@test.local";
        String buyerEmail = "async_b_" + tag + "@test.local";
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, sellerEmail, uniquePhone("086"));
        Long buyerId = insertUser("USER", "ACTIVE", "Buyer " + tag, buyerEmail, uniquePhone("087"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listing1Id = insertAvailableListing(sellerId, categoryId, "DirectOnline1 " + tag, 1_000_000L);
        Long listing2Id = insertAvailableListing(sellerId, categoryId, "DirectOnline2 " + tag, 1_200_000L);

        try {
            // 1. Tạo đơn ONLINE -> sau commit gửi 2 email (buyer & seller)
            OrderDetailResponse order1 = orderService.createOrder(
                    buyerId, buildDirectOrder(listing1Id, PaymentMethod.ONLINE)
            );
            Long order1Id = order1.id();
            ArgumentCaptor<SimpleMailMessage> createEmails = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(javaMailSender, timeout(3000).times(2)).send(createEmails.capture());
            List<String> createRecipients = createEmails.getAllValues().stream()
                    .map(m -> m.getTo()[0]).toList();
            assertTrue(createRecipients.contains(buyerEmail));
            assertTrue(createRecipients.contains(sellerEmail));

            reset(javaMailSender);

            // 2. Giả lập MailSendException ngay lúc VNPay callback 00/00 -> đơn VẪN commit PENDING_PICKUP/HELD!
            doThrow(new MailSendException("Simulated SMTP outage"))
                    .when(javaMailSender).send(any(SimpleMailMessage.class));

            CreatePaymentResponse payResp = vnpayService.createPaymentUrl(buyerId, order1Id, "127.0.0.1");
            Map<String, String> cb = vnpayService.handleVnpayCallback(
                    buildSignedVnpayParams(payResp.txnRef(), payResp.amount(), "00", "00", "VNP99901")
            );
            assertEquals("00", cb.get("RspCode"));

            verify(javaMailSender, timeout(3000).times(2)).send(any(SimpleMailMessage.class));

            assertEquals("PENDING_PICKUP", jdbc.queryForObject(
                    "SELECT status FROM orders WHERE id = ?", String.class, order1Id));
            assertEquals("HELD", jdbc.queryForObject(
                    "SELECT cod_status FROM orders WHERE id = ?", String.class, order1Id));
            assertEquals("SUCCESS", jdbc.queryForObject(
                    "SELECT status FROM payment_transactions WHERE txn_ref = ?", String.class, payResp.txnRef()));

            // 3. Hủy đơn ONLINE đã HELD qua C10 -> gửi email hoàn tiền cho buyer sau commit
            reset(javaMailSender);
            orderService.cancelOrder(buyerId, String.valueOf(order1Id), "Cần hủy đơn đã thanh toán");
            ArgumentCaptor<SimpleMailMessage> refundCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(javaMailSender, timeout(3000).times(1)).send(refundCaptor.capture());
            assertArrayEquals(new String[]{buyerEmail}, refundCaptor.getValue().getTo());
            assertTrue(refundCaptor.getValue().getSubject().contains("hoan tien"));

            // 4. Tạo đơn ONLINE thứ 2 rồi hết hạn -> gửi 2 email hủy quá hạn
            reset(javaMailSender);
            OrderDetailResponse order2 = orderService.createOrder(
                    buyerId, buildDirectOrder(listing2Id, PaymentMethod.ONLINE)
            );
            Long order2Id = order2.id();
            verify(javaMailSender, timeout(3000).times(2)).send(any(SimpleMailMessage.class));

            reset(javaMailSender);
            jdbc.update(
                    "UPDATE orders SET payment_expires_at = ? WHERE id = ?",
                    Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2).truncatedTo(ChronoUnit.MILLIS)),
                    order2Id
            );
            assertTrue(paymentExpirationService.cancelIfExpired(order2Id));
            ArgumentCaptor<SimpleMailMessage> expCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(javaMailSender, timeout(3000).times(2)).send(expCaptor.capture());
            List<String> expRecipients = expCaptor.getAllValues().stream()
                    .map(m -> m.getTo()[0]).toList();
            assertTrue(expRecipients.contains(buyerEmail));
            assertTrue(expRecipients.contains(sellerEmail));
        } finally {
            jdbc.update("DELETE FROM notifications WHERE user_id IN (?, ?)", sellerId, buyerId);
            jdbc.update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM orders WHERE seller_id = ? OR buyer_id = ?)", sellerId, buyerId);
            jdbc.update("DELETE FROM orders WHERE seller_id = ? OR buyer_id = ?", sellerId, buyerId);
            jdbc.update("DELETE FROM product_listings WHERE id IN (?, ?)", listing1Id, listing2Id);
            jdbc.update("DELETE FROM categories WHERE id = ?", categoryId);
            jdbc.update("DELETE FROM users WHERE id IN (?, ?)", sellerId, buyerId);
        }
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static CreateOrderRequest buildDirectOrder(Long listingId, PaymentMethod method) {
        return new CreateOrderRequest(
                listingId,
                method,
                "Nguyễn Văn Mua",
                "0912345678",
                "100 Lê Lợi",
                "Thành phố Hồ Chí Minh",
                "Phường Bến Thành",
                null
        );
    }

    private Map<String, String> buildSignedVnpayParams(
            String txnRef,
            long amountVnd,
            String responseCode,
            String transactionStatus,
            String gatewayTxnNo
    ) {
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Amount", String.valueOf(amountVnd * 100L));
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_OrderInfo", "Thanh toan don hang");
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TmnCode", vnpayTmnCode);
        params.put("vnp_TransactionNo", gatewayTxnNo);
        params.put("vnp_TransactionStatus", transactionStatus);
        params.put("vnp_TxnRef", txnRef);

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        params.put("vnp_SecureHash", hmacSha512(vnpayHashSecret, sb.toString()));
        return params;
    }

    private static String hmacSha512(String key, String data) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA512");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(hmac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private static String randomTag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static String uniquePhone(String prefix3) {
        int random7 = Math.abs(UUID.randomUUID().hashCode()) % 10_000_000;
        return prefix3 + String.format("%07d", random7);
    }

    private Long insertUser(String role, String status, String fullName, String email, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, " +
                            "address_line, province, ward, login_failed_at) " +
                            "VALUES (?, ?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', ?, 1, 1, " +
                            "'100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            ps.setString(4, phone);
            ps.setString(5, status);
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

    private Long insertAvailableListing(
            Long sellerId,
            Long categoryId,
            String title,
            long listedPrice
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, " +
                            "condition_grade, warranty_type, has_defects, province, ward, status) " +
                            "VALUES (?, ?, ?, 'Mô tả test sạch', ?, 'USED', 'GOOD', 'NONE', 0, 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'AVAILABLE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            ps.setLong(4, listedPrice);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertCompletedHistoricalOrder(Long categoryId, Long sellerId, Long buyerId) {
        LocalDateTime base = LocalDateTime.now(ZoneOffset.UTC).minusDays(10).truncatedTo(ChronoUnit.MILLIS);

        KeyHolder listingKh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, province, ward, status) " +
                            "VALUES (?, ?, 'Lịch sử', 'Mô tả lịch sử', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'SOLD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            return ps;
        }, listingKh);
        Long listingId = listingKh.getKey().longValue();

        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cod_collected_at, cod_settled_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', 'COMPLETED', 'SETTLED', 1025000, ?, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')"
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setLong(3, sellerId);
            ps.setTimestamp(4, Timestamp.valueOf(base.plusHours(1)));
            ps.setTimestamp(5, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(6, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(7, Timestamp.valueOf(base.plusHours(3)));
            ps.setTimestamp(8, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(9, Timestamp.valueOf(base.plusDays(4)));
            ps.setTimestamp(10, Timestamp.valueOf(base));
            ps.setTimestamp(11, Timestamp.valueOf(base));
            return ps;
        });
    }
}
