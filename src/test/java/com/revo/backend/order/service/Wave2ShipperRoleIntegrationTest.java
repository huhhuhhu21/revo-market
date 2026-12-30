package com.revo.backend.order.service;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.dto.AuthSessionResponse;
import com.revo.backend.auth.dto.CreateShipperRequest;
import com.revo.backend.auth.dto.LoginRequest;
import com.revo.backend.auth.dto.RefreshTokenRequest;
import com.revo.backend.auth.dto.UpdateShipperStatusRequest;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.service.AdminShipperService;
import com.revo.backend.auth.service.AdminUserService;
import com.revo.backend.auth.service.AuthService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.dto.AdminDeliveryFailedRequest;
import com.revo.backend.order.dto.AdminDeliveryRequest;
import com.revo.backend.order.dto.AdminPickupRequest;
import com.revo.backend.order.dto.AdminReturnHandoverRequest;
import com.revo.backend.order.dto.AdminReturnReceiptRequest;
import com.revo.backend.order.dto.AdminReturnShippingRequest;
import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.dto.SellerReturnResponseRequest;
import com.revo.backend.order.dto.ShipperOrderPageResponse;
import com.revo.backend.order.dto.ShipperReturnPageResponse;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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

/**
 * Kiểm thử tích hợp Đợt 2 (Revo V1.5):
 * - ADMIN tạo/khóa/mở khóa tài khoản SHIPPER, chặn khóa khi đang giữ đơn IN_TRANSIT hoặc đơn trả RETURNING.
 * - Gán shipper_id & return_shipper_id, chống nhiều shipper thao tác chồng chéo (403 ORDER/RETURN_ASSIGNED_TO_OTHER_SHIPPER).
 * - Tách quyền tuyệt đối: ADMIN không còn quyền thao tác giao nhận (403 FORBIDDEN).
 * - Shipper xem hàng đợi AVAILABLE/MINE, xem đầy đủ pickupContact & deliveryContact ở C09, nhưng không xem đơn người khác.
 */
@SpringBootTest
@Transactional
class Wave2ShipperRoleIntegrationTest {

    @Autowired
    private AdminShipperService adminShipperService;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private AuthService authService;

    @Autowired
    private ShipperOrderService shipperOrderService;

    @Autowired
    private ShipperReturnListService shipperReturnListService;

    @Autowired
    private ShipperPickupService shipperPickupService;

    @Autowired
    private ShipperDeliveryService shipperDeliveryService;

    @Autowired
    private ShipperReturnShippingService shipperReturnShippingService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ReturnRequestService returnRequestService;

    @Autowired
    private MediaService mediaService;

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
    void fullShipperLifecycleOwnershipLockProtectionAndRbacIsolationInRealMySql() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long adminId = insertUser("ADMIN", "Admin " + tag, "admin_" + tag + "@test.local", null);
        Long sellerId = insertUser("USER", "Seller " + tag, "seller_" + tag + "@test.local", "090" + random7Digits());
        Long buyerId = insertUser("USER", "Buyer " + tag, "buyer_" + tag + "@test.local", "091" + random7Digits());
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Laptop " + tag);

        // 1. ADMIN tạo 2 tài khoản SHIPPER & kiểm tra lọc role=SHIPPER trên E13
        String s1Email = "shipper1_" + tag + "@revo.local";
        String s1Phone = "098" + random7Digits();
        AdminUserPageResponse.AdminUserItem s1 = adminShipperService.createShipper(
                adminId,
                new CreateShipperRequest("Shipper Một", s1Email, s1Phone, "Shipper@123")
        );
        assertEquals(User.Role.SHIPPER, s1.role());
        assertEquals(User.Status.ACTIVE, s1.status());
        assertTrue(s1.emailVerified());
        assertTrue(s1.phoneVerified());

        // Trùng email/phone -> 409 CONTACT_ALREADY_USED
        BusinessException dupEx = assertThrows(
                BusinessException.class,
                () -> adminShipperService.createShipper(
                        adminId,
                        new CreateShipperRequest("Shipper Trùng", s1Email, "097" + random7Digits(), "Shipper@123")
                )
        );
        assertEquals(ErrorCode.CONTACT_ALREADY_USED, dupEx.getErrorCode());

        String s2Email = "shipper2_" + tag + "@revo.local";
        String s2Phone = "096" + random7Digits();
        AdminUserPageResponse.AdminUserItem s2 = adminShipperService.createShipper(
                adminId,
                new CreateShipperRequest("Shipper Hai", s2Email, s2Phone, "Shipper@123")
        );
        Long shipper1Id = s1.id();
        Long shipper2Id = s2.id();

        AdminUserPageResponse shipperList = adminUserService.getUsers(
                adminId, s1Email, null, "SHIPPER", null, null, null, 0, 20
        );
        assertEquals(1, shipperList.totalElements());
        assertEquals(shipper1Id, shipperList.items().get(0).id());

        // Shipper 1 đăng nhập thành công
        AuthSessionResponse s1Session = authService.login(new LoginRequest(s1Email, "Shipper@123"));
        assertEquals("SHIPPER", s1Session.user().role());

        // 2. Tạo đơn PENDING_PICKUP -> cả 2 shipper đều thấy trong hàng đợi AVAILABLE kèm địa chỉ lấy/giao đầy đủ
        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Long orderId = insertPendingPickupOrder(listingId, buyerId, sellerId, createdAt);

        ShipperOrderPageResponse avail = shipperOrderService.getShipperOrders(
                shipper1Id, "AVAILABLE", null, String.valueOf(orderId), 0, 20
        );
        assertEquals(1, avail.totalElements());
        assertTrue(avail.items().get(0).canPickup());
        assertEquals("45 Nguyễn Huệ", avail.items().get(0).pickupAddressLine());
        assertEquals("123 Lê Lợi", avail.items().get(0).deliveryAddressLine());

        // C09 trả đầy đủ pickupContact & deliveryContact cho Shipper, ẩn pickupContact với Buyer
        OrderDetailResponse shipperDetailBefore = orderService.getOrderDetail(shipper1Id, String.valueOf(orderId));
        assertNotNull(shipperDetailBefore.pickupContact());
        assertEquals("45 Nguyễn Huệ", shipperDetailBefore.pickupContact().pickupAddressLine());
        assertEquals("123 Lê Lợi", shipperDetailBefore.deliveryContact().deliveryAddressLine());

        OrderDetailResponse buyerDetail = orderService.getOrderDetail(buyerId, String.valueOf(orderId));
        assertNull(buyerDetail.pickupContact());

        // 3. ADMIN không còn quyền thao tác lấy hàng -> 403 FORBIDDEN
        OffsetDateTime pickedAt = createdAt.plusMinutes(15).atOffset(ZoneOffset.UTC);
        BusinessException adminPickupEx = assertThrows(
                BusinessException.class,
                () -> shipperPickupService.pickupOrder(adminId, String.valueOf(orderId), new AdminPickupRequest(pickedAt, null))
        );
        assertEquals(ErrorCode.FORBIDDEN, adminPickupEx.getErrorCode());

        // 4. Shipper 1 lấy hàng -> gán shipper_id = shipper1Id, biến mất khỏi AVAILABLE, xuất hiện trong MINE
        var picked = shipperPickupService.pickupOrder(
                shipper1Id, String.valueOf(orderId), new AdminPickupRequest(pickedAt, "Đã nhận máy")
        );
        assertEquals(OrderStatus.IN_TRANSIT, picked.status());
        assertEquals(shipper1Id, picked.shipperId());

        assertEquals(0, shipperOrderService.getShipperOrders(shipper2Id, "AVAILABLE", null, String.valueOf(orderId), 0, 20).totalElements());
        assertEquals(1, shipperOrderService.getShipperOrders(shipper1Id, "MINE", "IN_TRANSIT", String.valueOf(orderId), 0, 20).totalElements());

        // Shipper 2 cố xem chi tiết hoặc giao / báo thất bại đơn của Shipper 1 -> bị chặn!
        BusinessException s2ViewEx = assertThrows(
                BusinessException.class,
                () -> orderService.getOrderDetail(shipper2Id, String.valueOf(orderId))
        );
        assertEquals(ErrorCode.ORDER_NOT_FOUND, s2ViewEx.getErrorCode());

        OffsetDateTime deliverAt = createdAt.plusMinutes(30).atOffset(ZoneOffset.UTC);
        BusinessException s2DeliverEx = assertThrows(
                BusinessException.class,
                () -> shipperDeliveryService.deliver(shipper2Id, String.valueOf(orderId), new AdminDeliveryRequest(deliverAt, null))
        );
        assertEquals(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER, s2DeliverEx.getErrorCode());

        BusinessException s2FailEx = assertThrows(
                BusinessException.class,
                () -> shipperDeliveryService.markDeliveryFailed(shipper2Id, String.valueOf(orderId), new AdminDeliveryFailedRequest(deliverAt, "Thử cướp đơn"))
        );
        assertEquals(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER, s2FailEx.getErrorCode());

        // 5. ADMIN cố khóa Shipper 1 khi đang giữ đơn IN_TRANSIT -> 409 SHIPPER_HAS_ACTIVE_TASKS
        BusinessException lockWhileInTransit = assertThrows(
                BusinessException.class,
                () -> adminShipperService.updateShipperStatus(adminId, String.valueOf(shipper1Id), new UpdateShipperStatusRequest("RESTRICTED"))
        );
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_TASKS, lockWhileInTransit.getErrorCode());

        // 6. Shipper 1 giao thành công -> DELIVERED
        var delivered = shipperDeliveryService.deliver(
                shipper1Id, String.valueOf(orderId), new AdminDeliveryRequest(deliverAt, "Giao tận tay")
        );
        assertEquals(OrderStatus.DELIVERED, delivered.status());
        assertEquals(shipper1Id, delivered.shipperId());

        // 7. Luồng trả hàng: Buyer tạo D01 -> Seller AGREE -> Shipper 1 nhận bàn giao (RETURNING) -> Shipper 2 bị chặn receipt -> Shipper 1 hoàn tất receipt
        MockMultipartFile file = new MockMultipartFile("file", "ev.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(buyerId, file, "RETURN_EVIDENCE");
        Long returnId = returnRequestService.create(
                buyerId,
                String.valueOf(orderId),
                new CreateReturnRequest("Lỗi bàn phím", List.of(new CreateReturnRequest.EvidenceImage(uploaded.uploadToken())))
        ).response().id();

        ReturnRequestResponse agreed = returnRequestService.respondBySeller(
                sellerId, String.valueOf(orderId), new SellerReturnResponseRequest("AGREE", "Đồng ý nhận lại", null)
        );
        assertEquals(ReturnStatus.AWAITING_HANDOVER, agreed.status());

        // ADMIN xem return -> canRecordHandover & canRecordReceipt phải bằng false
        ReturnRequestResponse adminReturnView = returnRequestService.getForOrder(adminId, String.valueOf(orderId)).returnRequest();
        assertFalse(adminReturnView.canRecordHandover());
        assertFalse(adminReturnView.canRecordReceipt());

        // Shipper 1 thấy trong hàng đợi trả hàng AVAILABLE
        ShipperReturnPageResponse availReturns = shipperReturnListService.getReturns(
                shipper1Id, "AVAILABLE", null, String.valueOf(orderId), 0, 20
        );
        assertEquals(1, availReturns.totalElements());
        assertTrue(availReturns.items().get(0).canRecordHandover());

        OffsetDateTime handoverAt = agreed.sellerRespondedAt();
        ReturnRequestResponse handedOver = returnRequestService.recordReturnHandover(
                shipper1Id, String.valueOf(returnId), new AdminReturnHandoverRequest(handoverAt, "Đã thu hồi từ người mua")
        );
        assertEquals(ReturnStatus.RETURNING, handedOver.status());
        assertEquals(shipper1Id, handedOver.returnShipperId());
        assertTrue(handedOver.canRecordReceipt());

        // Shipper 2 cố xác nhận trả về shop -> 403 RETURN_ASSIGNED_TO_OTHER_SHIPPER
        BusinessException s2ReceiptEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.recordReturnReceipt(shipper2Id, String.valueOf(returnId), new AdminReturnReceiptRequest(handoverAt, null))
        );
        assertEquals(ErrorCode.RETURN_ASSIGNED_TO_OTHER_SHIPPER, s2ReceiptEx.getErrorCode());

        // ADMIN cố khóa Shipper 1 khi đang giữ đơn trả RETURNING -> 409 SHIPPER_HAS_ACTIVE_TASKS
        BusinessException lockWhileReturning = assertThrows(
                BusinessException.class,
                () -> adminShipperService.updateShipperStatus(adminId, String.valueOf(shipper1Id), new UpdateShipperStatusRequest("RESTRICTED"))
        );
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_TASKS, lockWhileReturning.getErrorCode());

        // Shipper 1 xác nhận trả hàng về shop -> RETURNED
        var receipt = returnRequestService.recordReturnReceipt(
                shipper1Id, String.valueOf(returnId), new AdminReturnReceiptRequest(handoverAt, "Đã trả về shop")
        );
        assertEquals(ReturnStatus.RETURNED, receipt.returnRequest().status());

        // 8. Hết việc đang giữ -> ADMIN khóa Shipper 1 thành công, thu hồi session, chặn login & refresh
        AdminUserPageResponse.AdminUserItem locked = adminShipperService.updateShipperStatus(
                adminId, String.valueOf(shipper1Id), new UpdateShipperStatusRequest("RESTRICTED")
        );
        assertEquals(User.Status.RESTRICTED, locked.status());

        BusinessException loginBlocked = assertThrows(
                BusinessException.class,
                () -> authService.login(new LoginRequest(s1Email, "Shipper@123"))
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, loginBlocked.getErrorCode());

        BusinessException refreshBlocked = assertThrows(
                BusinessException.class,
                () -> authService.refresh(new RefreshTokenRequest(s1Session.refreshToken()))
        );
        assertEquals(ErrorCode.SESSION_REVOKED, refreshBlocked.getErrorCode());

        // Mở khóa lại -> đăng nhập được bình thường
        AdminUserPageResponse.AdminUserItem unlocked = adminShipperService.updateShipperStatus(
                adminId, String.valueOf(shipper1Id), new UpdateShipperStatusRequest("ACTIVE")
        );
        assertEquals(User.Status.ACTIVE, unlocked.status());
        assertEquals("SHIPPER", authService.login(new LoginRequest(s1Email, "Shipper@123")).user().role());
    }

    @Test
    void shipperDeliveryFailedAndReturnShippingCompletePreservesShipperActorType() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long shipperId = insertUser("SHIPPER", "Shipper " + tag, "shipper_" + tag + "@test.local", "095" + random7Digits());
        Long otherShipperId = insertUser("SHIPPER", "Shipper2 " + tag, "shipper2_" + tag + "@test.local", "094" + random7Digits());
        Long sellerId = insertUser("USER", "Seller " + tag, "seller_" + tag + "@test.local", "093" + random7Digits());
        Long buyerId = insertUser("USER", "Buyer " + tag, "buyer_" + tag + "@test.local", "092" + random7Digits());
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Phone " + tag);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Long orderId = insertPendingPickupOrder(listingId, buyerId, sellerId, createdAt);

        shipperPickupService.pickupOrder(
                shipperId, String.valueOf(orderId), new AdminPickupRequest(createdAt.plusMinutes(10).atOffset(ZoneOffset.UTC), null)
        );
        shipperDeliveryService.markDeliveryFailed(
                shipperId, String.valueOf(orderId),
                new AdminDeliveryFailedRequest(createdAt.plusMinutes(20).atOffset(ZoneOffset.UTC), "Khách từ chối nhận hàng")
        );

        // Xuất hiện trong MINE với filter CANCEL_PENDING cho đúng shipper 1
        ShipperOrderPageResponse cancelPending = shipperOrderService.getShipperOrders(
                shipperId, "MINE", "CANCEL_PENDING", String.valueOf(orderId), 0, 20
        );
        assertEquals(1, cancelPending.totalElements());
        assertTrue(cancelPending.items().get(0).canCompleteReturnShipping());

        // Shipper khác cố complete return shipping -> 403 ORDER_ASSIGNED_TO_OTHER_SHIPPER
        BusinessException otherCompleteEx = assertThrows(
                BusinessException.class,
                () -> shipperReturnShippingService.complete(
                        otherShipperId, String.valueOf(orderId),
                        new AdminReturnShippingRequest(createdAt.plusMinutes(30).atOffset(ZoneOffset.UTC), null)
                )
        );
        assertEquals(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER, otherCompleteEx.getErrorCode());

        // Chính Shipper 1 xác nhận hoàn về shop -> CANCELED, actorType = SHIPPER
        var completed = shipperReturnShippingService.complete(
                shipperId, String.valueOf(orderId),
                new AdminReturnShippingRequest(createdAt.plusMinutes(30).atOffset(ZoneOffset.UTC), "Đã hoàn về shop")
        );
        assertEquals(OrderStatus.CANCELED, completed.status());
        assertEquals(shipperId, completed.shipperId());

        OrderDetailResponse detail = orderService.getOrderDetail(shipperId, String.valueOf(orderId));
        assertNotNull(detail.canceledBy());
        assertEquals("SHIPPER", detail.canceledBy().actorType());
        assertEquals(shipperId, detail.shipper().id());
    }

    private static String random7Digits() {
        return String.format("%07d", Math.abs(UUID.randomUUID().hashCode()) % 10_000_000);
    }

    private Long insertUser(String role, String fullName, String email, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, login_failed_at) " +
                            "VALUES (?, ?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', 'ACTIVE', 1, ?, JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            ps.setString(4, phone);
            ps.setInt(5, phone != null ? 1 : 0);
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
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, province, ward, pickup_address_line, status) " +
                            "VALUES (?, ?, ?, 'Mô tả test', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', '45 Nguyễn Huệ', 'IN_TRANSACTION')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertPendingPickupOrder(Long listingId, Long buyerId, Long sellerId, LocalDateTime createdAt) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, shipping_history, " +
                            "created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bình Thạnh', 'Thành phố Hồ Chí Minh', " +
                            "'123 Lê Lợi', '0912345678', 'PENDING_PICKUP', 'NOT_COLLECTED', 1025000, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setLong(3, sellerId);
            ps.setTimestamp(4, Timestamp.valueOf(createdAt));
            ps.setTimestamp(5, Timestamp.valueOf(createdAt));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }
}
