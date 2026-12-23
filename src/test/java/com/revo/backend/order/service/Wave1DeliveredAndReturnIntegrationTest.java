package com.revo.backend.order.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.dto.AdminDeliveryRequest;
import com.revo.backend.order.dto.AdminDeliveryResponse;
import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.service.PurchaseRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
class Wave1DeliveredAndReturnIntegrationTest {

    @Autowired
    private AdminDeliveryService adminDeliveryService;

    @Autowired
    private AutoCompletionService autoCompletionService;

    @Autowired
    private CodSettlementService codSettlementService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ReturnRequestService returnRequestService;

    @Autowired
    private PurchaseRequestService purchaseRequestService;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private byte[] validPngBytes;

    @BeforeEach
    void setUpR2Mocks() throws Exception {
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        validPngBytes = baos.toByteArray();

        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());
        when(s3Client.copyObject(any(CopyObjectRequest.class)))
                .thenReturn(CopyObjectResponse.builder().build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());
        when(s3Client.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> {
            HeadObjectRequest req = inv.getArgument(0);
            if (req.key().startsWith("staging/")) {
                return HeadObjectResponse.builder()
                        .contentLength((long) validPngBytes.length)
                        .contentType("image/png")
                        .build();
            }
            throw S3Exception.builder().statusCode(404).message("Not Found").build();
        });

        PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
        when(presigned.url()).thenReturn(URI.create("https://r2.test/presigned.png").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presigned);
    }

    @Test
    void restrictedBuyerUploadsReturnEvidenceSeesCanRequestReturnAndCreatesD01InRealMySql() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long restrictedBuyerId = insertUser("USER", "RESTRICTED", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime createdAt = now.minusHours(5);
        Long requestId = insertPurchaseRequest(listingId, restrictedBuyerId, "0912345678", "123 Lê Lợi", createdAt);
        Long orderId = insertDeliveredOrder(
                requestId, listingId, restrictedBuyerId, sellerId,
                "DELIVERED", createdAt, createdAt.plusHours(1),
                now.minusHours(2), now.minusHours(1), null,
                "0912345678", "123 Lê Lợi"
        );

        MockMultipartFile file = new MockMultipartFile("file", "return.png", "image/png", validPngBytes);

        // 1. RESTRICTED upload RETURN_EVIDENCE thành công
        MediaUploadResponse uploaded = mediaService.upload(restrictedBuyerId, file, "RETURN_EVIDENCE");
        assertNotNull(uploaded.uploadToken());

        // 2. RESTRICTED vẫn bị 403 khi upload LISTING_IMAGE và CHAT_MESSAGE
        BusinessException listingEx = assertThrows(
                BusinessException.class,
                () -> mediaService.upload(restrictedBuyerId, file, "LISTING_IMAGE")
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, listingEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, listingEx.getErrorCode().getHttpStatus());

        BusinessException chatEx = assertThrows(
                BusinessException.class,
                () -> mediaService.upload(restrictedBuyerId, file, "CHAT_MESSAGE")
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, chatEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, chatEx.getErrorCode().getHttpStatus());

        // 3. C09 trả canRequestReturn = true cho buyer RESTRICTED
        OrderDetailResponse detail = orderService.getOrderDetail(restrictedBuyerId, String.valueOf(orderId));
        assertTrue(detail.canRequestReturn());

        // 4. D01 tạo yêu cầu trả hàng thành công cho đơn DELIVERED
        ReturnRequestService.CreateResult created = returnRequestService.create(
                restrictedBuyerId,
                String.valueOf(orderId),
                new CreateReturnRequest(
                        "Sản phẩm bị nứt góc khi mở hộp",
                        List.of(new CreateReturnRequest.EvidenceImage(uploaded.uploadToken()))
                )
        );
        assertTrue(created.created());
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, created.response().status());
        assertEquals(orderId, created.response().orderId());

        String dbReturnStatus = jdbc.queryForObject(
                "SELECT status FROM return_requests WHERE order_id = ?",
                String.class,
                orderId
        );
        assertEquals("PENDING_SELLER_RESPONSE", dbReturnStatus);
    }

    @Test
    void d05WithBackdatedActualAtPreserves48hWindowForAutoCompleteAndD01InRealMySql() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime createdAt = now.minusHours(60);
        LocalDateTime pickedUpAt = now.minusHours(55);
        Long requestId = insertPurchaseRequest(listingId, buyerId, "0912345678", "123 Lê Lợi", createdAt);
        Long orderId = insertInTransitCodOrder(requestId, listingId, buyerId, sellerId, createdAt, pickedUpAt);

        // ADMIN gọi D05 với actualAt lùi quá khứ 50 giờ so với thời điểm hiện tại
        LocalDateTime backdatedActualAt = now.minusHours(50);
        LocalDateTime beforeDeliver = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1).truncatedTo(ChronoUnit.MILLIS);

        AdminDeliveryResponse delivered = adminDeliveryService.deliver(
                adminId,
                String.valueOf(orderId),
                new AdminDeliveryRequest(backdatedActualAt.atOffset(ZoneOffset.UTC), "Ghi nhận giao hàng muộn")
        );

        assertEquals(OrderStatus.DELIVERED, delivered.status());
        assertEquals(CodStatus.HELD, delivered.codStatus());
        assertEquals(backdatedActualAt.atOffset(ZoneOffset.UTC), delivered.deliveredAt());

        // Cột delivered_recorded_at trong MySQL phải là thời điểm hệ thống ghi nhận (>= beforeDeliver), không phải actualAt
        LocalDateTime recordedAtDb = jdbc.queryForObject(
                "SELECT delivered_recorded_at FROM orders WHERE id = ?",
                (rs, rowNum) -> rs.getObject(1, LocalDateTime.class),
                orderId
        );
        assertNotNull(recordedAtDb);
        assertFalse(recordedAtDb.isBefore(beforeDeliver));
        assertTrue(recordedAtDb.isAfter(backdatedActualAt.plusHours(48)));

        // Truy vấn AutoCompletionJob KHÔNG chọn đơn này và AutoCompletionService KHÔNG tự hoàn thành
        LocalDateTime autoCompleteCutoff = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2880);
        List<Long> candidates = orderRepository.findAutoCompletableOrderIds(autoCompleteCutoff, orderId - 1);
        assertFalse(candidates.contains(orderId));
        assertFalse(autoCompletionService.completeIfEligible(orderId));

        String statusAfterJob = jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
        assertEquals("DELIVERED", statusAfterJob);

        // Người mua vẫn thấy canRequestReturn = true và tạo được D01 trong cửa sổ 48h tính từ delivered_recorded_at
        OrderDetailResponse detail = orderService.getOrderDetail(buyerId, String.valueOf(orderId));
        assertTrue(detail.canRequestReturn());

        MockMultipartFile file = new MockMultipartFile("file", "evidence.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(buyerId, file, "RETURN_EVIDENCE");
        ReturnRequestService.CreateResult returnResult = returnRequestService.create(
                buyerId,
                String.valueOf(orderId),
                new CreateReturnRequest("Máy không lên nguồn", List.of(new CreateReturnRequest.EvidenceImage(uploaded.uploadToken())))
        );
        assertTrue(returnResult.created());
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, returnResult.response().status());
    }

    @Test
    void codSettlementUsesDeliveredRecordedAtInRealMySql() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime createdAt = now.minusHours(90);
        Long requestId = insertPurchaseRequest(listingId, buyerId, "0912345678", "123 Lê Lợi", createdAt);
        Long orderId = insertDeliveredOrder(
                requestId, listingId, buyerId, sellerId,
                "COMPLETED", createdAt, now.minusHours(85),
                now.minusHours(80), now.minusHours(20), now.minusHours(19),
                "0912345678", "123 Lê Lợi"
        );

        LocalDateTime settleCutoff = now.minusMinutes(4320);
        List<Long> candidates = orderRepository.findCodSettlementCandidates(settleCutoff, orderId - 1);
        assertFalse(candidates.contains(orderId));
        assertFalse(codSettlementService.settleIfEligible(orderId));

        String codStatus = jdbc.queryForObject("SELECT cod_status FROM orders WHERE id = ?", String.class, orderId);
        assertEquals("HELD", codStatus);
    }

    @Test
    void c04AndC09MaskDeliveryContactForSellerWhileBuyerAndAdminSeeFullDetailsInRealMySql() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime createdAt = now.minusHours(3);
        Long requestId = insertPurchaseRequest(listingId, buyerId, "0912345678", "123 Lê Lợi, Tầng 2", createdAt);
        Long orderId = insertDeliveredOrder(
                requestId, listingId, buyerId, sellerId,
                "DELIVERED", createdAt, now.minusHours(2),
                now.minusHours(1), now.minusHours(1), null,
                "0912345678", "123 Lê Lợi, Tầng 2"
        );

        // C04
        PurchaseRequestResponse sellerC04 = purchaseRequestService.getDetail(sellerId, String.valueOf(requestId));
        assertEquals("Buyer Test", sellerC04.deliveryContact().recipientName());
        assertEquals("09******78", sellerC04.deliveryContact().recipientPhone());
        assertNull(sellerC04.deliveryContact().deliveryAddressLine());
        assertEquals("Thành phố Hồ Chí Minh", sellerC04.deliveryContact().deliveryProvince());
        assertEquals("Phường Bình Thạnh", sellerC04.deliveryContact().deliveryWard());

        PurchaseRequestResponse buyerC04 = purchaseRequestService.getDetail(buyerId, String.valueOf(requestId));
        assertEquals("0912345678", buyerC04.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Tầng 2", buyerC04.deliveryContact().deliveryAddressLine());

        // C09
        OrderDetailResponse sellerC09 = orderService.getOrderDetail(sellerId, String.valueOf(orderId));
        assertEquals("Buyer Test", sellerC09.deliveryContact().recipientName());
        assertEquals("09******78", sellerC09.deliveryContact().recipientPhone());
        assertNull(sellerC09.deliveryContact().deliveryAddressLine());
        assertEquals("Thành phố Hồ Chí Minh", sellerC09.deliveryContact().deliveryProvince());
        assertEquals("Phường Bình Thạnh", sellerC09.deliveryContact().deliveryWard());

        OrderDetailResponse buyerC09 = orderService.getOrderDetail(buyerId, String.valueOf(orderId));
        assertEquals("0912345678", buyerC09.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Tầng 2", buyerC09.deliveryContact().deliveryAddressLine());

        OrderDetailResponse adminC09 = orderService.getOrderDetail(adminId, String.valueOf(orderId));
        assertEquals("0912345678", adminC09.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Tầng 2", adminC09.deliveryContact().deliveryAddressLine());
    }

    private Long insertUser(String role, String status, int emailVerified, String fullName, String email) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, password_hash, status, email_verified, login_failed_at) " +
                            "VALUES (?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', ?, ?, JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            ps.setString(4, status);
            ps.setInt(5, emailVerified);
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

    private Long insertPurchaseRequest(
            Long listingId,
            Long buyerId,
            String phone,
            String addressLine,
            LocalDateTime createdAt
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 1000000, 25000, 'Buyer Test', ?, ?, 'Thành phố Hồ Chí Minh', 'Phường Bình Thạnh', 'ACCEPTED', ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setString(3, phone);
            ps.setString(4, addressLine);
            ps.setTimestamp(5, Timestamp.valueOf(createdAt));
            ps.setTimestamp(6, Timestamp.valueOf(createdAt.plusHours(48)));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertInTransitCodOrder(
            Long requestId,
            Long listingId,
            Long buyerId,
            Long sellerId,
            LocalDateTime createdAt,
            LocalDateTime pickedUpAt
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, shipping_history, " +
                            "created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bình Thạnh', 'Thành phố Hồ Chí Minh', " +
                            "'123 Lê Lợi', '0912345678', 'IN_TRANSIT', 'NOT_COLLECTED', 1025000, ?, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, requestId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setTimestamp(5, Timestamp.valueOf(pickedUpAt));
            ps.setTimestamp(6, Timestamp.valueOf(createdAt));
            ps.setTimestamp(7, Timestamp.valueOf(createdAt));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertDeliveredOrder(
            Long requestId,
            Long listingId,
            Long buyerId,
            Long sellerId,
            String status,
            LocalDateTime createdAt,
            LocalDateTime pickedUpAt,
            LocalDateTime deliveredAt,
            LocalDateTime deliveredRecordedAt,
            LocalDateTime completedAt,
            String phone,
            String addressLine
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, " +
                            "delivered_recorded_at, completed_at, cod_collected_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bình Thạnh', 'Thành phố Hồ Chí Minh', " +
                            "?, ?, ?, 'HELD', 1025000, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, requestId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setString(5, addressLine);
            ps.setString(6, phone);
            ps.setString(7, status);
            ps.setTimestamp(8, Timestamp.valueOf(pickedUpAt));
            ps.setTimestamp(9, Timestamp.valueOf(deliveredAt));
            ps.setTimestamp(10, Timestamp.valueOf(deliveredRecordedAt));
            if (completedAt != null) {
                ps.setTimestamp(11, Timestamp.valueOf(completedAt));
            } else {
                ps.setNull(11, java.sql.Types.TIMESTAMP);
            }
            ps.setTimestamp(12, Timestamp.valueOf(deliveredRecordedAt));
            ps.setTimestamp(13, Timestamp.valueOf(createdAt));
            ps.setTimestamp(14, Timestamp.valueOf(createdAt));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }
}
