package com.revo.backend.payment.service;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.auth.service.AuthService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.dto.OrderPageResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.service.OrderService;
import com.revo.backend.order.service.PaymentExpirationService;
import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.purchase.dto.CreatePurchaseRequestRequest;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestItem;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestPage;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.service.PurchaseRequestService;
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
    private PurchaseRequestService purchaseRequestService;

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
    void c01PriceCapCodNotAutoAcceptedAndC05Online12hWith15mVnpayLink() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s1_" + tag + "@test.local", uniquePhone("091"));
        Long buyer1Id = insertUser("USER", "ACTIVE", "Buyer1 " + tag, "b1_" + tag + "@test.local", uniquePhone("092"));
        Long buyer2Id = insertUser("USER", "ACTIVE", "Buyer2 " + tag, "b2_" + tag + "@test.local", uniquePhone("093"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Laptop " + tag, 2_000_000L, true);

        // 1. C01 trả giá > giá niêm yết (cả COD lẫn ONLINE) -> 422 OFFERED_PRICE_EXCEEDS_LISTED_PRICE
        BusinessException codOver = assertThrows(
                BusinessException.class,
                () -> purchaseRequestService.create(buyer1Id, buildC01(listingId, 2_100_000L, PaymentMethod.COD))
        );
        assertEquals(ErrorCode.OFFERED_PRICE_EXCEEDS_LISTED_PRICE, codOver.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, codOver.getErrorCode().getHttpStatus());

        BusinessException onlineOver = assertThrows(
                BusinessException.class,
                () -> purchaseRequestService.create(buyer1Id, buildC01(listingId, 2_000_001L, PaymentMethod.ONLINE))
        );
        assertEquals(ErrorCode.OFFERED_PRICE_EXCEEDS_LISTED_PRICE, onlineOver.getErrorCode());

        // 2. C01 COD đúng giá niêm yết -> vẫn PENDING (KHÔNG auto-accept)
        PurchaseRequestResponse codReq = purchaseRequestService.create(
                buyer1Id, buildC01(listingId, 2_000_000L, PaymentMethod.COD)
        );
        assertEquals(PurchaseRequestStatus.PENDING, codReq.status());
        assertNull(codReq.orderId());
        assertTrue(codReq.canWithdraw());

        // 3. C01 ONLINE thấp hơn giá niêm yết -> PENDING, rồi C05 duyệt tạo đơn 12 giờ & reject yêu cầu khác ngay
        PurchaseRequestResponse onlineOffer = purchaseRequestService.create(
                buyer2Id, buildC01(listingId, 1_800_000L, PaymentMethod.ONLINE)
        );
        assertEquals(PurchaseRequestStatus.PENDING, onlineOffer.status());
        assertNull(onlineOffer.orderId());

        PurchaseRequestService.AcceptResult accepted =
                purchaseRequestService.accept(sellerId, String.valueOf(onlineOffer.id()));
        assertTrue(accepted.created());
        Long orderId = accepted.body().order().id();
        assertEquals(OrderStatus.PENDING_PAYMENT, accepted.body().order().status());

        OffsetDateTime orderCreatedAt = accepted.body().order().createdAt();
        OffsetDateTime orderExpiresAt = accepted.body().order().paymentExpiresAt();
        assertNotNull(orderExpiresAt);
        assertEquals(720L, Duration.between(orderCreatedAt, orderExpiresAt).toMinutes());

        // Yêu cầu COD của buyer1 đã bị từ chối ngay tại C05
        flushAndClear();
        String buyer1Status = jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, codReq.id()
        );
        assertEquals("REJECTED", buyer1Status);

        // 4. P01 tạo link VNPay: tuổi thọ link tối đa 15 phút (nhỏ hơn hạn 12 giờ của đơn)
        CreatePaymentResponse payment = vnpayService.createPaymentUrl(buyer2Id, orderId, "127.0.0.1");
        assertNotNull(payment.expiresAt());
        assertTrue(payment.expiresAt().isBefore(orderExpiresAt));
        long linkMinutesFromNow = Duration.between(OffsetDateTime.now(ZoneOffset.UTC), payment.expiresAt()).toMinutes();
        assertTrue(linkMinutesFromNow >= 13 && linkMinutesFromNow <= 15,
                "Expected link TTL ~15m, got minutes=" + linkMinutesFromNow);

        LocalDateTime txExpiresDb = jdbc.queryForObject(
                "SELECT expires_at FROM payment_transactions WHERE txn_ref = ?",
                (rs, rowNum) -> rs.getObject(1, LocalDateTime.class),
                payment.txnRef()
        );
        assertNotNull(txExpiresDb);
        assertTrue(txExpiresDb.isBefore(orderExpiresAt.toLocalDateTime()));
    }

    @Test
    @Transactional
    void c01InstantBuyAutoAcceptsEndsSelfPendingKeepsOthersAndUnlocksWhenExpired() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s2_" + tag + "@test.local", uniquePhone("094"));
        Long buyerAId = insertUser("USER", "ACTIVE", "BuyerA " + tag, "ba_" + tag + "@test.local", uniquePhone("095"));
        Long buyerBId = insertUser("USER", "ACTIVE", "BuyerB " + tag, "bb_" + tag + "@test.local", uniquePhone("096"));
        Long buyerCId = insertUser("USER", "ACTIVE", "BuyerC " + tag, "bc_" + tag + "@test.local", uniquePhone("097"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Camera " + tag, 3_000_000L, true);

        // Buyer A, B, C đều gửi yêu cầu trả giá PENDING
        PurchaseRequestResponse buyerAOld = purchaseRequestService.create(
                buyerAId, buildC01(listingId, 2_700_000L, PaymentMethod.ONLINE)
        );
        PurchaseRequestResponse buyerBReq = purchaseRequestService.create(
                buyerBId, buildC01(listingId, 2_800_000L, PaymentMethod.COD)
        );
        PurchaseRequestResponse buyerCReq = purchaseRequestService.create(
                buyerCId, buildC01(listingId, 2_850_000L, PaymentMethod.ONLINE)
        );

        // Buyer A chuyển sang Mua ngay ONLINE đúng giá 3.000.000
        PurchaseRequestResponse instantResp = purchaseRequestService.create(
                buyerAId, buildC01(listingId, 3_000_000L, PaymentMethod.ONLINE)
        );
        assertEquals(PurchaseRequestStatus.ACCEPTED, instantResp.status());
        assertNotNull(instantResp.orderId());
        assertNotNull(instantResp.respondedAt());
        assertFalse(instantResp.canAccept());
        assertFalse(instantResp.canReject());
        assertFalse(instantResp.canWithdraw());
        assertNull(instantResp.buyerReputation());
        assertNull(instantResp.estimatedPlatformFeeAmount());
        assertNull(instantResp.estimatedSellerPayoutAmount());

        Long instantOrderId = instantResp.orderId();
        OrderDetailResponse orderDetail = orderService.getOrderDetail(buyerAId, String.valueOf(instantOrderId));
        assertEquals(OrderStatus.PENDING_PAYMENT, orderDetail.status());
        assertEquals(15L, Duration.between(orderDetail.createdAt(), orderDetail.paymentExpiresAt()).toMinutes());

        flushAndClear();
        // Yêu cầu trả giá cũ của chính Buyer A tự chuyển ENDED
        assertEquals("ENDED", jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, buyerAOld.id()));
        // Bài đăng chuyển IN_TRANSACTION
        assertEquals("IN_TRANSACTION", jdbc.queryForObject(
                "SELECT status FROM product_listings WHERE id = ?", String.class, listingId));
        // Thông báo INSTANT_BUY_ORDER_CREATED gửi cho seller
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'ORDER' AND ref_id = ? AND type = 'INSTANT_BUY_ORDER_CREATED'",
                Integer.class, sellerId, instantOrderId));
        // Yêu cầu của Buyer B và C VẪN giữ nguyên PENDING (KHÔNG bị reject sớm)
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, buyerBReq.id()));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, buyerCReq.id()));

        // C03 & C04: canAccept = false cho yêu cầu của B khi bài đang IN_TRANSACTION
        ReceivedPurchaseRequestPage c03During = purchaseRequestService.getReceivedRequests(sellerId, "PENDING", 0, 10);
        ReceivedPurchaseRequestItem itemB = c03During.items().stream()
                .filter(i -> i.id().equals(buyerBReq.id())).findFirst().orElseThrow();
        assertFalse(itemB.canAccept());
        assertFalse(purchaseRequestService.getDetail(sellerId, String.valueOf(buyerBReq.id())).canAccept());

        // Seller gọi C05 trên yêu cầu B bị chặn 409 LISTING_NOT_AVAILABLE
        BusinessException acceptBlocked = assertThrows(
                BusinessException.class,
                () -> purchaseRequestService.accept(sellerId, String.valueOf(buyerBReq.id()))
        );
        assertEquals(ErrorCode.LISTING_NOT_AVAILABLE, acceptBlocked.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, acceptBlocked.getErrorCode().getHttpStatus());

        // Buyer C vẫn có thể tự rút yêu cầu của mình qua C07
        PurchaseRequestResponse withdrawnC = purchaseRequestService.withdraw(buyerCId, String.valueOf(buyerCReq.id()));
        assertEquals(PurchaseRequestStatus.ENDED, withdrawnC.status());

        // Kịch bản 1: Đơn mua ngay của Buyer A quá hạn 15 phút -> PaymentExpirationService hủy đơn, mở bán lại
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1).truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("UPDATE orders SET payment_expires_at = ? WHERE id = ?", Timestamp.valueOf(past), instantOrderId);
        flushAndClear();

        assertTrue(paymentExpirationService.cancelIfExpired(instantOrderId));
        flushAndClear();
        assertEquals("AVAILABLE", jdbc.queryForObject(
                "SELECT status FROM product_listings WHERE id = ?", String.class, listingId));

        // Yêu cầu của Buyer B mở khóa canAccept = true và seller duyệt C05 thành công!
        assertTrue(purchaseRequestService.getDetail(sellerId, String.valueOf(buyerBReq.id())).canAccept());
        PurchaseRequestService.AcceptResult acceptedB =
                purchaseRequestService.accept(sellerId, String.valueOf(buyerBReq.id()));
        assertTrue(acceptedB.created());
        assertEquals(OrderStatus.PENDING_PICKUP, acceptedB.body().order().status());
    }

    @Test
    @Transactional
    void c01InstantBuyVnpaySuccessRejectsOtherPendingRequestsWithNotifications() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s3_" + tag + "@test.local", uniquePhone("098"));
        Long buyerAId = insertUser("USER", "ACTIVE", "BuyerA " + tag, "ba3_" + tag + "@test.local", uniquePhone("099"));
        Long buyerBId = insertUser("USER", "ACTIVE", "BuyerB " + tag, "bb3_" + tag + "@test.local", uniquePhone("081"));
        Long buyerCId = insertUser("USER", "ACTIVE", "BuyerC " + tag, "bc3_" + tag + "@test.local", uniquePhone("082"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Watch " + tag, 1_500_000L, true);

        PurchaseRequestResponse reqB = purchaseRequestService.create(
                buyerBId, buildC01(listingId, 1_400_000L, PaymentMethod.COD)
        );
        PurchaseRequestResponse reqC = purchaseRequestService.create(
                buyerCId, buildC01(listingId, 1_450_000L, PaymentMethod.ONLINE)
        );

        PurchaseRequestResponse instantA = purchaseRequestService.create(
                buyerAId, buildC01(listingId, 1_500_000L, PaymentMethod.ONLINE)
        );
        Long orderId = instantA.orderId();

        // Tạo link VNPay và giả lập callback 00/00 thành công
        CreatePaymentResponse payResp = vnpayService.createPaymentUrl(buyerAId, orderId, "127.0.0.1");
        Map<String, String> ipnResult = vnpayService.handleVnpayCallback(
                buildSignedVnpayParams(payResp.txnRef(), payResp.amount(), "00", "00", "VNP10001")
        );
        assertEquals("00", ipnResult.get("RspCode"));

        flushAndClear();
        assertEquals("PENDING_PICKUP", jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals("HELD", jdbc.queryForObject(
                "SELECT cod_status FROM orders WHERE id = ?", String.class, orderId));

        // Yêu cầu của B và C bị chuyển sang REJECTED kèm thông báo
        assertEquals("REJECTED", jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, reqB.id()));
        assertEquals("REJECTED", jdbc.queryForObject(
                "SELECT status FROM purchase_requests WHERE id = ?", String.class, reqC.id()));

        Integer notifB = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'PURCHASE_REQUEST' AND ref_id = ? AND type = 'PURCHASE_REQUEST_UPDATED'",
                Integer.class, buyerBId, reqB.id()
        );
        Integer notifC = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'PURCHASE_REQUEST' AND ref_id = ? AND type = 'PURCHASE_REQUEST_UPDATED'",
                Integer.class, buyerCId, reqC.id()
        );
        assertEquals(1, notifB);
        assertEquals(1, notifC);
    }

    @Test
    @Transactional
    void sellerCannotCancelPendingPaymentCanPayDefendsStatusAndBuyerCancelReducesReputationInA14AndC03() {
        String tag = randomTag();
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "s4_" + tag + "@test.local", uniquePhone("083"));
        Long buyerId = insertUser("USER", "ACTIVE", "Buyer " + tag, "b4_" + tag + "@test.local", uniquePhone("084"));
        Long otherSellerId = insertUser("USER", "ACTIVE", "Seller2 " + tag, "s4b_" + tag + "@test.local", uniquePhone("085"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Speaker " + tag, 1_200_000L, true);

        // Tạo 1 đơn COMPLETED trước cho buyer để thấy receiveRate thay đổi từ 100.0 -> 50.0
        insertCompletedHistoricalOrder(categoryId, otherSellerId, buyerId);

        PurchaseRequestResponse instant = purchaseRequestService.create(
                buyerId, buildC01(listingId, 1_200_000L, PaymentMethod.ONLINE)
        );
        Long orderId = instant.orderId();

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

        // Buyer gọi C10 hủy thành công -> BUYER_CANCEL_BEFORE_PICKUP bị tính vào buyerFaultCanceledCount ở cả A14 và C03
        OrderService.CancelResult cancelResult =
                orderService.cancelOrder(buyerId, String.valueOf(orderId), "Đổi ý không mua nữa");
        assertEquals(OrderStatus.CANCELED, cancelResult.detail().status());

        flushAndClear();
        PublicUserProfileResponse publicProfile = authService.getPublicProfile(buyerId);
        assertEquals(1L, publicProfile.reputation().buyer().completedPurchasesCount());
        assertEquals(1L, publicProfile.reputation().buyer().buyerFaultCanceledCount());
        assertEquals(new BigDecimal("50.0"), publicProfile.reputation().buyer().receiveRate());

        // Kiểm tra C03 (truy vấn batch BuyerReputation) khớp 1:1 với A14
        Long anotherListingId = insertAvailableListing(otherSellerId, categoryId, "Keyboard " + tag, 900_000L, true);
        PurchaseRequestResponse newReq = purchaseRequestService.create(
                buyerId, buildC01(anotherListingId, 800_000L, PaymentMethod.COD)
        );
        ReceivedPurchaseRequestPage c03 = purchaseRequestService.getReceivedRequests(otherSellerId, "PENDING", 0, 10);
        ReceivedPurchaseRequestItem item = c03.items().stream()
                .filter(i -> i.id().equals(newReq.id())).findFirst().orElseThrow();
        assertEquals(1L, item.buyerReputation().completedPurchasesCount());
        assertEquals(1L, item.buyerReputation().buyerFaultCanceledCount());
        assertEquals(new BigDecimal("50.0"), item.buyerReputation().receiveRate());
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
        Long listing1Id = insertAvailableListing(sellerId, categoryId, "InstantItem " + tag, 1_000_000L, true);
        Long listing2Id = insertAvailableListing(sellerId, categoryId, "NegotiateItem " + tag, 1_200_000L, true);

        try {
            // 1. C01 Instant Buy -> sau commit gửi 2 email (buyer & seller)
            PurchaseRequestResponse instant = purchaseRequestService.create(
                    buyerId, buildC01(listing1Id, 1_000_000L, PaymentMethod.ONLINE)
            );
            Long order1Id = instant.orderId();
            ArgumentCaptor<SimpleMailMessage> c01Emails = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(javaMailSender, timeout(3000).times(2)).send(c01Emails.capture());
            List<String> c01Recipients = c01Emails.getAllValues().stream()
                    .map(m -> m.getTo()[0]).toList();
            assertTrue(c01Recipients.contains(buyerEmail));
            assertTrue(c01Recipients.contains(sellerEmail));

            reset(javaMailSender);

            // 2. Giả lập MailSendException ngay lúc VNPay callback 00/00 -> đơn VẪN commit PENDING_PICKUP/HELD!
            doThrow(new MailSendException("Simulated SMTP outage"))
                    .when(javaMailSender).send(any(SimpleMailMessage.class));

            CreatePaymentResponse payResp = vnpayService.createPaymentUrl(buyerId, order1Id, "127.0.0.1");
            Map<String, String> cb = vnpayService.handleVnpayCallback(
                    buildSignedVnpayParams(payResp.txnRef(), payResp.amount(), "00", "00", "VNP99901")
            );
            assertEquals("00", cb.get("RspCode"));

            // Đợi worker thread chạy và thử gửi đủ 2 email (đều throw MailSendException và bị nuốt)
            verify(javaMailSender, timeout(3000).times(2)).send(any(SimpleMailMessage.class));

            // Xác nhận MySQL thực sự đã commit trạng thái PENDING_PICKUP / HELD và payment_transactions SUCCESS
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

            // 4. C05 accept ONLINE (hạn 12h) -> gửi 2 email chờ thanh toán; sau đó hết hạn -> gửi 2 email hủy quá hạn
            reset(javaMailSender);
            PurchaseRequestResponse offer2 = purchaseRequestService.create(
                    buyerId, buildC01(listing2Id, 1_100_000L, PaymentMethod.ONLINE)
            );
            PurchaseRequestService.AcceptResult acc2 =
                    purchaseRequestService.accept(sellerId, String.valueOf(offer2.id()));
            Long order2Id = acc2.body().order().id();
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
            // Dọn dẹp toàn bộ bản ghi đã commit theo đúng thứ tự khóa ngoại.
            jdbc.update("DELETE FROM notifications WHERE user_id IN (?, ?)", sellerId, buyerId);
            jdbc.update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM orders WHERE seller_id = ? OR buyer_id = ?)", sellerId, buyerId);
            jdbc.update("DELETE FROM orders WHERE seller_id = ? OR buyer_id = ?", sellerId, buyerId);
            jdbc.update("DELETE FROM purchase_requests WHERE listing_id IN (?, ?)", listing1Id, listing2Id);
            jdbc.update("DELETE FROM product_listings WHERE id IN (?, ?)", listing1Id, listing2Id);
            jdbc.update("DELETE FROM categories WHERE id = ?", categoryId);
            jdbc.update("DELETE FROM users WHERE id IN (?, ?)", sellerId, buyerId);
        }
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static CreatePurchaseRequestRequest buildC01(Long listingId, long offeredPrice, PaymentMethod method) {
        return new CreatePurchaseRequestRequest(
                listingId,
                offeredPrice,
                method,
                null,
                "Nguyễn Văn Mua",
                "0912345678",
                "100 Lê Lợi",
                "Thành phố Hồ Chí Minh",
                "Phường Bến Thành"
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
            long listedPrice,
            boolean allowNegotiation
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, " +
                            "condition_grade, warranty_type, has_original_box, has_receipt, has_defects, allow_negotiation, province, ward, status) " +
                            "VALUES (?, ?, ?, 'Mô tả test sạch', ?, 'USED', 'GOOD', 'NONE', 0, 0, 0, ?, 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'AVAILABLE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            ps.setLong(4, listedPrice);
            ps.setInt(5, allowNegotiation ? 1 : 0);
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

        KeyHolder prKh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 1000000, 25000, 'Test', '0912345678', '10 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'ACCEPTED', ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setTimestamp(3, Timestamp.valueOf(base));
            ps.setTimestamp(4, Timestamp.valueOf(base.plusHours(48)));
            return ps;
        }, prKh);
        Long prId = prKh.getKey().longValue();

        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cod_collected_at, cod_settled_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', 'COMPLETED', 'SETTLED', 1025000, ?, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')"
            );
            ps.setLong(1, prId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setTimestamp(5, Timestamp.valueOf(base.plusHours(1)));
            ps.setTimestamp(6, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(7, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(8, Timestamp.valueOf(base.plusHours(3)));
            ps.setTimestamp(9, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(10, Timestamp.valueOf(base.plusDays(4)));
            ps.setTimestamp(11, Timestamp.valueOf(base));
            ps.setTimestamp(12, Timestamp.valueOf(base));
            return ps;
        });
    }
}
