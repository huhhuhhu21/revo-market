package com.revo.backend.order.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.controller.AdminCodSettlementController;
import com.revo.backend.order.controller.ReturnRequestController;
import com.revo.backend.order.dto.AdminOrderPageResponse;
import com.revo.backend.order.dto.AdminReturnHandoverRequest;
import com.revo.backend.order.dto.AdminReturnPageResponse;
import com.revo.backend.order.dto.AdminReturnReceiptRequest;
import com.revo.backend.order.dto.AdminReturnReceiptResponse;
import com.revo.backend.order.dto.AdminSettleCodRequest;
import com.revo.backend.order.dto.AdminSettleCodResponse;
import com.revo.backend.order.dto.ApproveReturnRequest;
import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.dto.RejectReturnRequest;
import com.revo.backend.order.dto.ReturnRequestLookupResponse;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.dto.SellerReturnResponseRequest;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.entity.SellerReturnAction;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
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
import java.time.Instant;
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
class Wave5ReturnDisputeAndManualSettleIntegrationTest {

    @Autowired
    private ReturnRequestService returnRequestService;

    @Autowired
    private ReturnRequestController returnRequestController;

    @Autowired
    private ReturnSellerResponseExpirationService sellerResponseExpirationService;

    @Autowired
    private ReturnHandoverExpirationService returnHandoverExpirationService;

    @Autowired
    private AutoCompletionService autoCompletionService;

    @Autowired
    private CodSettlementService codSettlementService;

    @Autowired
    private AdminCodSettlementService adminCodSettlementService;

    @Autowired
    private AdminCodSettlementController adminCodSettlementController;

    @Autowired
    private AdminOrderService adminOrderService;

    @Autowired
    private AdminReturnListService adminReturnListService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ReturnRequestRepository returnRequestRepository;

    @Autowired
    private ListingRepository listingRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager entityManager;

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
    void d01StartsPendingSellerResponseNotifiesOnlySellerAndBlocksAdminAndAutoJobsAndC11() {
        String tag = randomTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long outsiderId = insertUser("USER", "ACTIVE", 1, "Outsider " + tag, "outsider_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Listing " + tag, "IN_TRANSACTION");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        // Đơn giao thành công 2h trước để còn trong cửa sổ trả hàng 48h.
        Long requestId = insertPurchaseRequest(listingId, buyerId, now.minusHours(10));
        Long orderId = insertOrder(
                requestId, listingId, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(10), now.minusHours(5),
                now.minusHours(2), now.minusHours(2), null
        );

        String buyerToken = uploadReturnEvidence(buyerId, "buyer.png");
        ReturnRequestService.CreateResult created = returnRequestService.create(
                buyerId,
                String.valueOf(orderId),
                new CreateReturnRequest(
                        "Sản phẩm bị lỗi nút nguồn",
                        List.of(new CreateReturnRequest.EvidenceImage(buyerToken))
                )
        );

        assertTrue(created.created());
        ReturnRequestResponse res = created.response();
        Long returnId = res.id();
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, res.status());
        assertNotNull(res.sellerResponseDeadline());
        assertTrue(res.sellerResponseDeadline().isAfter(res.createdAt().plusHours(23)));
        assertNull(res.sellerResponseAction());
        assertTrue(res.sellerEvidenceImages().isEmpty());
        assertFalse(res.canSellerRespond());

        // D02: Seller thấy canSellerRespond = true, Buyer thấy false, Admin thấy canApprove/canReject = false.
        ReturnRequestLookupResponse sellerView = returnRequestService.getForOrder(sellerId, String.valueOf(orderId));
        assertTrue(sellerView.returnRequest().canSellerRespond());
        ReturnRequestLookupResponse adminView = returnRequestService.getForOrder(adminId, String.valueOf(orderId));
        assertFalse(adminView.returnRequest().canSellerRespond());
        assertFalse(adminView.returnRequest().canApprove());
        assertFalse(adminView.returnRequest().canReject());

        // Chỉ thông báo cho người bán, KHÔNG thông báo cho ADMIN tại bước D01.
        entityManager.flush();
        Integer sellerNotifs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'RETURN_REQUEST' AND ref_id = ? AND type = 'RETURN_REQUEST_RECEIVED'",
                Integer.class,
                sellerId, returnId
        );
        Integer adminNotifs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'RETURN_REQUEST' AND ref_id = ?",
                Integer.class,
                adminId, returnId
        );
        assertEquals(1, sellerNotifs);
        assertEquals(0, adminNotifs);

        // ADMIN gọi D08 / D09 khi chưa hết hạn 24h -> 409 RETURN_AWAITING_SELLER_RESPONSE.
        BusinessException approveEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.approveReturn(adminId, String.valueOf(returnId), new ApproveReturnRequest("Duyệt sớm"))
        );
        assertEquals(ErrorCode.RETURN_AWAITING_SELLER_RESPONSE, approveEx.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, approveEx.getErrorCode().getHttpStatus());

        BusinessException rejectEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.rejectReturn(adminId, String.valueOf(returnId), new RejectReturnRequest("Từ chối sớm"))
        );
        assertEquals(ErrorCode.RETURN_AWAITING_SELLER_RESPONSE, rejectEx.getErrorCode());

        // Kiểm tra phân quyền & validate của D01b.
        BusinessException outsiderEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(outsiderId, String.valueOf(orderId), new SellerReturnResponseRequest("AGREE", null, null))
        );
        assertEquals(ErrorCode.ORDER_NOT_FOUND, outsiderEx.getErrorCode());

        BusinessException buyerCallEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(buyerId, String.valueOf(orderId), new SellerReturnResponseRequest("AGREE", null, null))
        );
        assertEquals(ErrorCode.FORBIDDEN, buyerCallEx.getErrorCode());

        BusinessException badActionEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(sellerId, String.valueOf(orderId), new SellerReturnResponseRequest("UNKNOWN", null, null))
        );
        assertEquals(ErrorCode.INVALID_SELLER_RETURN_ACTION, badActionEx.getErrorCode());

        BusinessException agreeWithImgEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        sellerId,
                        String.valueOf(orderId),
                        new SellerReturnResponseRequest("AGREE", "Ok", List.of(new CreateReturnRequest.EvidenceImage(buyerToken)))
                )
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, agreeWithImgEx.getErrorCode());

        BusinessException disputeNoReasonEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(sellerId, String.valueOf(orderId), new SellerReturnResponseRequest("DISPUTE", "   ", null))
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, disputeNoReasonEx.getErrorCode());

        // Khi đang PENDING_SELLER_RESPONSE: C11 confirmCompletion bị chặn ORDER_HAS_ACTIVE_RETURN, listing đếm unfinished return = 1.
        assertEquals(1L, listingRepository.countUnfinishedReturns(listingId));
        OrderDetailResponse buyerOrderDetail = orderService.getOrderDetail(buyerId, String.valueOf(orderId));
        assertFalse(buyerOrderDetail.canConfirmCompletion());
        BusinessException c11Ex = assertThrows(
                BusinessException.class,
                () -> orderService.confirmCompletion(buyerId, String.valueOf(orderId))
        );
        assertEquals(ErrorCode.ORDER_HAS_ACTIVE_RETURN, c11Ex.getErrorCode());

        // Lùi các mốc thời gian hợp lệ (created_at <= picked_up_at <= delivered_at) để delivered_recorded_at quá 48h,
        // kiểm tra AutoCompletionService KHÔNG tự hoàn thành khi đang PENDING_SELLER_RESPONSE.
        jdbc.update(
                "UPDATE orders SET created_at = ?, picked_up_at = ?, delivered_at = ?, delivered_recorded_at = ?, cod_collected_at = ? WHERE id = ?",
                Timestamp.valueOf(now.minusHours(60)),
                Timestamp.valueOf(now.minusHours(55)),
                Timestamp.valueOf(now.minusHours(50)),
                Timestamp.valueOf(now.minusHours(50)),
                Timestamp.valueOf(now.minusHours(50)),
                orderId
        );
        flushAndClear();
        assertFalse(orderRepository.findAutoCompletableOrderIds(now.minusMinutes(2880), orderId - 1).contains(orderId));
        assertFalse(autoCompletionService.completeIfEligible(orderId));

        // Tương tự với đơn COMPLETED > 72h đang có return PENDING_SELLER_RESPONSE: CodSettlementService KHÔNG quyết toán.
        Long listingId2 = insertListing(sellerId, categoryId, "Listing2 " + tag, "SOLD");
        Long requestId2 = insertPurchaseRequest(listingId2, buyerId, now.minusHours(100));
        Long completedOrderId = insertOrder(
                requestId2, listingId2, buyerId, sellerId,
                "COMPLETED", "HELD",
                now.minusHours(100), now.minusHours(90),
                now.minusHours(80), now.minusHours(80), now.minusHours(79)
        );
        insertReturnRequestRow(completedOrderId, buyerId, "PENDING_SELLER_RESPONSE", now.minusHours(1), now.plusHours(23));
        assertFalse(orderRepository.findCodSettlementCandidates(now.minusMinutes(4320), completedOrderId - 1).contains(completedOrderId));
        assertFalse(codSettlementService.settleIfEligible(completedOrderId));
    }

    @Test
    void restrictedSellerAgreeAllowsD10HandoverD11ReceiptAndHandoverExpirationWithoutProcessedAt() {
        String tag = randomTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long restrictedSellerId = insertUser("USER", "RESTRICTED", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        // Nhánh A: Seller RESTRICTED gọi D01b AGREE -> D10 handover -> D11 receipt thành công.
        Long listingIdA = insertListing(restrictedSellerId, categoryId, "ListingA " + tag, "IN_TRANSACTION");
        Long requestIdA = insertPurchaseRequest(listingIdA, buyerId, now.minusHours(10));
        Long orderIdA = insertOrder(
                requestIdA, listingIdA, buyerId, restrictedSellerId,
                "DELIVERED", "HELD",
                now.minusHours(10), now.minusHours(5),
                now.minusHours(2), now.minusHours(2), null
        );
        String buyerTokenA = uploadReturnEvidence(buyerId, "a.png");
        Long returnIdA = returnRequestService.create(
                buyerId,
                String.valueOf(orderIdA),
                new CreateReturnRequest("Thiếu phụ kiện", List.of(new CreateReturnRequest.EvidenceImage(buyerTokenA)))
        ).response().id();

        ResponseEntity<ReturnRequestResponse> agreeResp = returnRequestController.respondBySeller(
                String.valueOf(orderIdA),
                new SellerReturnResponseRequest("agree", "  Đồng ý hoàn hàng  ", null),
                jwtFor(restrictedSellerId, "USER")
        );
        assertEquals(HttpStatus.OK, agreeResp.getStatusCode());
        ReturnRequestResponse agreed = agreeResp.getBody();
        assertNotNull(agreed);
        assertEquals(ReturnStatus.AWAITING_HANDOVER, agreed.status());
        assertEquals(SellerReturnAction.AGREE, agreed.sellerResponseAction());
        assertEquals("Đồng ý hoàn hàng", agreed.sellerResponse());
        assertTrue(agreed.sellerEvidenceImages().isEmpty());
        assertNotNull(agreed.sellerRespondedAt());
        assertNull(agreed.processedBy());
        assertNull(agreed.processedAt());
        assertNotNull(agreed.returnDeadline());
        assertFalse(agreed.canSellerRespond());

        // Idempotent retry đúng payload -> 200 OK, không nhân đôi thông báo.
        ReturnRequestResponse agreedRetry = returnRequestService.respondBySeller(
                restrictedSellerId,
                String.valueOf(orderIdA),
                new SellerReturnResponseRequest("AGREE", "Đồng ý hoàn hàng", null)
        );
        assertEquals(ReturnStatus.AWAITING_HANDOVER, agreedRetry.status());
        assertEquals(agreed.sellerRespondedAt(), agreedRetry.sellerRespondedAt());
        entityManager.flush();
        Integer buyerAgreedNotifs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_SELLER_AGREED'",
                Integer.class,
                buyerId, returnIdA
        );
        assertEquals(1, buyerAgreedNotifs);

        // Retry đổi payload -> 409 RETURN_SELLER_RESPONSE_CLOSED.
        BusinessException changedAfterAgree = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        restrictedSellerId,
                        String.valueOf(orderIdA),
                        new SellerReturnResponseRequest("DISPUTE", "Đổi ý phản biện", null)
                )
        );
        assertEquals(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED, changedAfterAgree.getErrorCode());

        // ADMIN gọi D08 sau khi seller đã AGREE -> 409 RETURN_NOT_PENDING (không nhầm là retry của ADMIN).
        BusinessException adminApproveAfterAgree = assertThrows(
                BusinessException.class,
                () -> returnRequestService.approveReturn(adminId, String.valueOf(returnIdA), new ApproveReturnRequest(null))
        );
        assertEquals(ErrorCode.RETURN_NOT_PENDING, adminApproveAfterAgree.getErrorCode());

        // D10 handover thành công dù processedAt == null (dùng getApprovalTime() = sellerRespondedAt).
        OffsetDateTime handoverAt = agreed.sellerRespondedAt();
        ReturnRequestResponse handedOver = returnRequestService.recordReturnHandover(
                adminId,
                String.valueOf(returnIdA),
                new AdminReturnHandoverRequest(handoverAt, "Đã nhận hàng trả từ người mua")
        );
        assertEquals(ReturnStatus.RETURNING, handedOver.status());
        assertEquals(handoverAt, handedOver.handedOverAt());

        // D11 receipt hoàn tất trả hàng và hoàn COD.
        AdminReturnReceiptResponse receipt = returnRequestService.recordReturnReceipt(
                adminId,
                String.valueOf(returnIdA),
                new AdminReturnReceiptRequest(handoverAt, "Người bán đã nhận lại hàng")
        );
        assertEquals(ReturnStatus.RETURNED, receipt.returnRequest().status());
        assertEquals(OrderStatus.RETURNED, receipt.order().status());
        assertEquals(CodStatus.REFUNDED, receipt.order().codStatus());
        assertEquals(ListingStatus.HIDDEN, receipt.listing().status());

        // Nhánh B: Seller AGREE -> quá hạn bàn giao -> ReturnHandoverExpirationService hoạt động bình thường dù processedAt == null.
        Long listingIdB = insertListing(restrictedSellerId, categoryId, "ListingB " + tag, "IN_TRANSACTION");
        Long requestIdB = insertPurchaseRequest(listingIdB, buyerId, now.minusHours(10));
        Long orderIdB = insertOrder(
                requestIdB, listingIdB, buyerId, restrictedSellerId,
                "DELIVERED", "HELD",
                now.minusHours(10), now.minusHours(5),
                now.minusHours(2), now.minusHours(2), null
        );
        String buyerTokenB = uploadReturnEvidence(buyerId, "b.png");
        Long returnIdB = returnRequestService.create(
                buyerId,
                String.valueOf(orderIdB),
                new CreateReturnRequest("Hàng trầy xước", List.of(new CreateReturnRequest.EvidenceImage(buyerTokenB)))
        ).response().id();

        returnRequestService.respondBySeller(
                restrictedSellerId,
                String.valueOf(orderIdB),
                new SellerReturnResponseRequest("AGREE", null, null)
        );
        jdbc.update(
                "UPDATE return_requests SET seller_responded_at = ?, return_deadline = ? WHERE id = ?",
                Timestamp.valueOf(now.minusHours(50)),
                Timestamp.valueOf(now.minusHours(2)),
                returnIdB
        );
        flushAndClear();
        assertTrue(returnHandoverExpirationService.expireIfNeeded(returnIdB));
        String statusB = jdbc.queryForObject("SELECT status FROM return_requests WHERE id = ?", String.class, returnIdB);
        assertEquals("HANDOVER_EXPIRED", statusB);
    }

    @Test
    void sellerDisputeMovesToPendingNotifiesBuyerAndAdminAndSupportsIdempotencyAndD08D09() {
        String tag = randomTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        // Đơn 1: Seller DISPUTE kèm 2 ảnh RETURN_EVIDENCE -> ADMIN duyệt D08.
        Long listingId1 = insertListing(sellerId, categoryId, "Listing1 " + tag, "IN_TRANSACTION");
        Long requestId1 = insertPurchaseRequest(listingId1, buyerId, now.minusHours(10));
        Long orderId1 = insertOrder(
                requestId1, listingId1, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(10), now.minusHours(5),
                now.minusHours(2), now.minusHours(2), null
        );
        String buyerToken1 = uploadReturnEvidence(buyerId, "b1.png");
        Long returnId1 = returnRequestService.create(
                buyerId,
                String.valueOf(orderId1),
                new CreateReturnRequest("Sản phẩm không giống ảnh", List.of(new CreateReturnRequest.EvidenceImage(buyerToken1)))
        ).response().id();

        String sellerToken1 = uploadReturnEvidence(sellerId, "s1.png");
        String sellerToken2 = uploadReturnEvidence(sellerId, "s2.png");
        SellerReturnResponseRequest disputeReq = new SellerReturnResponseRequest(
                "DISPUTE",
                "Có video đóng gói đầy đủ trước khi bàn giao",
                List.of(
                        new CreateReturnRequest.EvidenceImage(sellerToken1),
                        new CreateReturnRequest.EvidenceImage(sellerToken2)
                )
        );
        ReturnRequestResponse disputed = returnRequestService.respondBySeller(sellerId, String.valueOf(orderId1), disputeReq);
        assertEquals(ReturnStatus.PENDING, disputed.status());
        assertEquals(SellerReturnAction.DISPUTE, disputed.sellerResponseAction());
        assertEquals("Có video đóng gói đầy đủ trước khi bàn giao", disputed.sellerResponse());
        assertEquals(2, disputed.sellerEvidenceImages().size());
        assertNotNull(disputed.sellerRespondedAt());
        assertFalse(disputed.canSellerRespond());

        // Idempotent retry đúng payload (không cần kiểm tra staging lại) -> 200 OK.
        ReturnRequestResponse disputedRetry = returnRequestService.respondBySeller(sellerId, String.valueOf(orderId1), disputeReq);
        assertEquals(ReturnStatus.PENDING, disputedRetry.status());
        assertEquals(disputed.sellerRespondedAt(), disputedRetry.sellerRespondedAt());

        // Đổi payload -> 409 RETURN_SELLER_RESPONSE_CLOSED.
        BusinessException modifiedDispute = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        sellerId,
                        String.valueOf(orderId1),
                        new SellerReturnResponseRequest("DISPUTE", "Lý do khác", List.of())
                )
        );
        assertEquals(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED, modifiedDispute.getErrorCode());

        // Kiểm tra thông báo buyer (RETURN_SELLER_DISPUTED) và ADMIN (RETURN_REQUEST_RECEIVED).
        entityManager.flush();
        Integer buyerDisputeNotif = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_SELLER_DISPUTED'",
                Integer.class,
                buyerId, returnId1
        );
        Integer adminPendingNotif = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_REQUEST_RECEIVED'",
                Integer.class,
                adminId, returnId1
        );
        assertEquals(1, buyerDisputeNotif);
        assertEquals(1, adminPendingNotif);

        // Đơn 2 đang ở PENDING_SELLER_RESPONSE -> kiểm tra D07 xếp PENDING (đơn 1) trước PENDING_SELLER_RESPONSE (đơn 2).
        Long listingId2 = insertListing(sellerId, categoryId, "Listing2 " + tag, "IN_TRANSACTION");
        Long requestId2 = insertPurchaseRequest(listingId2, buyerId, now.minusHours(12));
        Long orderId2 = insertOrder(
                requestId2, listingId2, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(12), now.minusHours(6),
                now.minusHours(3), now.minusHours(3), null
        );
        String buyerToken2 = uploadReturnEvidence(buyerId, "b2.png");
        Long returnId2 = returnRequestService.create(
                buyerId,
                String.valueOf(orderId2),
                new CreateReturnRequest("Lỗi màn hình", List.of(new CreateReturnRequest.EvidenceImage(buyerToken2)))
        ).response().id();

        AdminReturnPageResponse adminPage = adminReturnListService.getReturns(adminId, 0, 100, "ALL", null);
        List<Long> pageIds = adminPage.items().stream().map(ReturnRequestResponse::id).toList();
        int idxPending = pageIds.indexOf(returnId1);
        int idxAwaitingSeller = pageIds.indexOf(returnId2);
        assertTrue(idxPending >= 0 && idxAwaitingSeller >= 0 && idxPending < idxAwaitingSeller);

        // ADMIN duyệt D08 trên đơn 1 thành công.
        ReturnRequestResponse approved = returnRequestService.approveReturn(
                adminId,
                String.valueOf(returnId1),
                new ApproveReturnRequest("Chấp thuận trả hàng sau khi đối chiếu bằng chứng")
        );
        assertEquals(ReturnStatus.AWAITING_HANDOVER, approved.status());
        assertEquals(adminId, approved.processedBy());

        // Đơn 2: Seller DISPUTE không đính kèm ảnh -> ADMIN từ chối D09 thành công.
        ReturnRequestResponse disputedNoImg = returnRequestService.respondBySeller(
                sellerId,
                String.valueOf(orderId2),
                new SellerReturnResponseRequest("DISPUTE", "Sản phẩm nguyên seal khi giao", null)
        );
        assertEquals(ReturnStatus.PENDING, disputedNoImg.status());
        assertTrue(disputedNoImg.sellerEvidenceImages().isEmpty());

        ReturnRequestResponse rejected = returnRequestService.rejectReturn(
                adminId,
                String.valueOf(returnId2),
                new RejectReturnRequest("Bằng chứng chưa thuyết phục")
        );
        assertEquals(ReturnStatus.REJECTED, rejected.status());
    }

    @Test
    void sellerResponseExpirationCronAndLazyAdminEscalationWorkAfter24Hours() {
        String tag = randomTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        // Kịch bản 1: Cron ReturnSellerResponseExpirationService nâng cấp sau hạn 24h.
        Long listingId1 = insertListing(sellerId, categoryId, "Listing1 " + tag, "IN_TRANSACTION");
        Long requestId1 = insertPurchaseRequest(listingId1, buyerId, now.minusHours(30));
        Long orderId1 = insertOrder(
                requestId1, listingId1, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(30), now.minusHours(28),
                now.minusHours(26), now.minusHours(26), null
        );
        String buyerToken1 = uploadReturnEvidence(buyerId, "exp1.png");
        Long returnId1 = returnRequestService.create(
                buyerId,
                String.valueOf(orderId1),
                new CreateReturnRequest("Hàng bị móp vỏ", List.of(new CreateReturnRequest.EvidenceImage(buyerToken1)))
        ).response().id();

        jdbc.update(
                "UPDATE return_requests SET created_at = ?, seller_response_deadline = ? WHERE id = ?",
                Timestamp.valueOf(now.minusHours(25)),
                Timestamp.valueOf(now.minusHours(1)),
                returnId1
        );
        flushAndClear();

        // Người bán phản hồi sau khi đã quá hạn -> 409 RETURN_SELLER_RESPONSE_CLOSED.
        BusinessException lateSellerEx = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        sellerId,
                        String.valueOf(orderId1),
                        new SellerReturnResponseRequest("AGREE", null, null)
                )
        );
        assertEquals(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED, lateSellerEx.getErrorCode());

        assertTrue(returnRequestRepository.findExpiredSellerResponseIds(now).contains(returnId1));
        assertTrue(sellerResponseExpirationService.escalateIfExpired(returnId1));
        assertFalse(sellerResponseExpirationService.escalateIfExpired(returnId1));

        String dbStatus1 = jdbc.queryForObject("SELECT status FROM return_requests WHERE id = ?", String.class, returnId1);
        assertEquals("PENDING", dbStatus1);

        List<OrderDetailResponse.ShippingEvent> timeline1 = orderService.getOrderDetail(adminId, String.valueOf(orderId1)).shippingTimeline();
        assertTrue(timeline1.stream().anyMatch(e ->
                "RETURN_SELLER_RESPONSE_EXPIRED".equals(e.eventType()) && "SYSTEM".equals(e.actorType())
        ));

        entityManager.flush();
        Integer buyerExpNotif = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_SELLER_RESPONSE_EXPIRED'",
                Integer.class,
                buyerId, returnId1
        );
        Integer sellerExpNotif = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_SELLER_RESPONSE_EXPIRED'",
                Integer.class,
                sellerId, returnId1
        );
        Integer adminExpNotif = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_id = ? AND type = 'RETURN_REQUEST_RECEIVED'",
                Integer.class,
                adminId, returnId1
        );
        assertEquals(1, buyerExpNotif);
        assertEquals(1, sellerExpNotif);
        assertEquals(1, adminExpNotif);

        // Kịch bản 2: Lazy-escalate khi ADMIN gọi D08 ngay sau hạn 24h (chưa đợi Cron chạy).
        Long listingId2 = insertListing(sellerId, categoryId, "Listing2 " + tag, "IN_TRANSACTION");
        Long requestId2 = insertPurchaseRequest(listingId2, buyerId, now.minusHours(30));
        Long orderId2 = insertOrder(
                requestId2, listingId2, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(30), now.minusHours(28),
                now.minusHours(26), now.minusHours(26), null
        );
        String buyerToken2 = uploadReturnEvidence(buyerId, "exp2.png");
        Long returnId2 = returnRequestService.create(
                buyerId,
                String.valueOf(orderId2),
                new CreateReturnRequest("Không lên màn hình", List.of(new CreateReturnRequest.EvidenceImage(buyerToken2)))
        ).response().id();

        jdbc.update(
                "UPDATE return_requests SET created_at = ?, seller_response_deadline = ? WHERE id = ?",
                Timestamp.valueOf(now.minusHours(25)),
                Timestamp.valueOf(now.minusMinutes(5)),
                returnId2
        );
        flushAndClear();

        ReturnRequestResponse adminViewBeforeApprove = returnRequestService.getForOrder(adminId, String.valueOf(orderId2)).returnRequest();
        assertTrue(adminViewBeforeApprove.canApprove());
        assertTrue(adminViewBeforeApprove.canReject());

        ReturnRequestResponse lazyApproved = returnRequestService.approveReturn(
                adminId,
                String.valueOf(returnId2),
                new ApproveReturnRequest("Duyệt ngay sau khi người bán quá hạn 24h")
        );
        assertEquals(ReturnStatus.AWAITING_HANDOVER, lazyApproved.status());

        List<OrderDetailResponse.ShippingEvent> timeline2 = orderService.getOrderDetail(adminId, String.valueOf(orderId2)).shippingTimeline();
        assertTrue(timeline2.stream().anyMatch(e -> "RETURN_SELLER_RESPONSE_EXPIRED".equals(e.eventType())));
        assertTrue(timeline2.stream().anyMatch(e -> "RETURN_APPROVED".equals(e.eventType())));

        // Kịch bản 3: Lazy-escalate khi ADMIN gọi D09 ngay sau hạn 24h.
        Long listingId3 = insertListing(sellerId, categoryId, "Listing3 " + tag, "IN_TRANSACTION");
        Long requestId3 = insertPurchaseRequest(listingId3, buyerId, now.minusHours(30));
        Long orderId3 = insertOrder(
                requestId3, listingId3, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(30), now.minusHours(28),
                now.minusHours(26), now.minusHours(26), null
        );
        String buyerToken3 = uploadReturnEvidence(buyerId, "exp3.png");
        Long returnId3 = returnRequestService.create(
                buyerId,
                String.valueOf(orderId3),
                new CreateReturnRequest("Đòi trả không hợp lệ", List.of(new CreateReturnRequest.EvidenceImage(buyerToken3)))
        ).response().id();

        jdbc.update(
                "UPDATE return_requests SET created_at = ?, seller_response_deadline = ? WHERE id = ?",
                Timestamp.valueOf(now.minusHours(25)),
                Timestamp.valueOf(now.minusMinutes(5)),
                returnId3
        );
        flushAndClear();
        ReturnRequestResponse lazyRejected = returnRequestService.rejectReturn(
                adminId,
                String.valueOf(returnId3),
                new RejectReturnRequest("Ảnh không cho thấy lỗi")
        );
        assertEquals(ReturnStatus.REJECTED, lazyRejected.status());
    }

    @Test
    void d06bManualCodSettlementAndCanSettleCodFlags() {
        String tag = randomTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, "admin_" + tag + "@test.local");
        Long sellerId = insertUser("USER", "ACTIVE", 1, "Seller " + tag, "seller_" + tag + "@test.local");
        Long buyerId = insertUser("USER", "ACTIVE", 1, "Buyer " + tag, "buyer_" + tag + "@test.local");
        Long categoryId = insertCategory("Cat " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        // 1. Đơn COMPLETED + HELD mới giao 1 giờ (< 72h): D03 & C09 (ADMIN) canSettleCod = true, Buyer/Seller = false.
        Long listing1 = insertListing(sellerId, categoryId, "Settle1 " + tag, "SOLD");
        Long req1 = insertPurchaseRequest(listing1, buyerId, now.minusHours(4));
        Long order1 = insertOrder(
                req1, listing1, buyerId, sellerId,
                "COMPLETED", "HELD",
                now.minusHours(4), now.minusHours(3),
                now.minusHours(1), now.minusHours(1), now.minusMinutes(30)
        );

        AdminOrderPageResponse d03Before = adminOrderService.getAdminOrders(adminId, 0, 10, null, null, String.valueOf(order1));
        assertEquals(1, d03Before.items().size());
        assertTrue(d03Before.items().get(0).canSettleCod());

        assertTrue(orderService.getOrderDetail(adminId, String.valueOf(order1)).canSettleCod());
        assertFalse(orderService.getOrderDetail(buyerId, String.valueOf(order1)).canSettleCod());
        assertFalse(orderService.getOrderDetail(sellerId, String.valueOf(order1)).canSettleCod());

        // Gọi D06b qua Controller thành công.
        ResponseEntity<AdminSettleCodResponse> settledResp = adminCodSettlementController.settleCod(
                String.valueOf(order1),
                new AdminSettleCodRequest("  Đối soát thủ công hoàn tất  "),
                jwtFor(adminId, "ADMIN")
        );
        assertEquals(HttpStatus.OK, settledResp.getStatusCode());
        AdminSettleCodResponse settled = settledResp.getBody();
        assertNotNull(settled);
        assertEquals(OrderStatus.COMPLETED, settled.status());
        assertEquals(CodStatus.SETTLED, settled.codStatus());
        assertNotNull(settled.codSettledAt());
        assertEquals(1_000_000L, settled.transactionPrice());
        assertEquals(25_000L, settled.shippingFee());
        assertEquals(1_025_000L, settled.codAmount());
        assertEquals(50_000L, settled.platformFeeAmount());
        assertEquals(950_000L, settled.sellerPayoutAmount());
        assertTrue(settled.shippingTimeline().stream().anyMatch(e ->
                "COD_SETTLED".equals(e.eventType()) && "ADMIN".equals(e.actorType())
        ));

        // Thông báo COD_SETTLED gửi đúng 1 lần cho seller.
        entityManager.flush();
        Integer sellerSettledNotifs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'ORDER' AND ref_id = ? AND type = 'COD_SETTLED'",
                Integer.class,
                sellerId, order1
        );
        assertEquals(1, sellerSettledNotifs);

        // Gọi lại D06b (idempotent, body null) -> 200 OK, giữ nguyên codSettledAt, không nhân đôi event/notification.
        AdminSettleCodResponse settledRetry = adminCodSettlementService.settleCod(adminId, String.valueOf(order1), null);
        assertEquals(settled.codSettledAt(), settledRetry.codSettledAt());
        assertEquals(
                1L,
                settledRetry.shippingTimeline().stream().filter(e -> "COD_SETTLED".equals(e.eventType())).count()
        );
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND ref_type = 'ORDER' AND ref_id = ? AND type = 'COD_SETTLED'",
                        Integer.class,
                        sellerId, order1
                )
        );

        // Sau quyết toán: canSettleCod = false trên D03 và C09, đồng thời D01 trả hàng bị chặn.
        assertFalse(adminOrderService.getAdminOrders(adminId, 0, 10, null, null, String.valueOf(order1)).items().get(0).canSettleCod());
        assertFalse(orderService.getOrderDetail(adminId, String.valueOf(order1)).canSettleCod());
        String buyerToken = uploadReturnEvidence(buyerId, "after_settle.png");
        BusinessException returnAfterSettle = assertThrows(
                BusinessException.class,
                () -> returnRequestService.create(
                        buyerId,
                        String.valueOf(order1),
                        new CreateReturnRequest("Muốn trả sau khi quyết toán", List.of(new CreateReturnRequest.EvidenceImage(buyerToken)))
                )
        );
        assertEquals(ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN, returnAfterSettle.getErrorCode());

        // 2. Đơn COMPLETED + HELD từng có return REJECTED hoặc HANDOVER_EXPIRED vẫn quyết toán thủ công được.
        for (String closedReturnStatus : List.of("REJECTED", "HANDOVER_EXPIRED")) {
            Long lId = insertListing(sellerId, categoryId, "ClosedRet_" + closedReturnStatus + "_" + tag, "SOLD");
            Long rId = insertPurchaseRequest(lId, buyerId, now.minusHours(5));
            Long oId = insertOrder(
                    rId, lId, buyerId, sellerId,
                    "COMPLETED", "HELD",
                    now.minusHours(5), now.minusHours(4),
                    now.minusHours(2), now.minusHours(2), now.minusHours(1)
            );
            insertClosedReturnRequestRow(oId, buyerId, adminId, closedReturnStatus, now.minusMinutes(30));
            assertTrue(orderService.getOrderDetail(adminId, String.valueOf(oId)).canSettleCod());
            AdminSettleCodResponse okResp = adminCodSettlementService.settleCod(adminId, String.valueOf(oId), null);
            assertEquals(CodStatus.SETTLED, okResp.codStatus());
        }

        // 3. Từ chối đơn còn DELIVERED -> 409 ORDER_NOT_SETTLABLE, canSettleCod = false.
        Long deliveredListing = insertListing(sellerId, categoryId, "Delivered " + tag, "IN_TRANSACTION");
        Long deliveredReq = insertPurchaseRequest(deliveredListing, buyerId, now.minusHours(4));
        Long deliveredOrder = insertOrder(
                deliveredReq, deliveredListing, buyerId, sellerId,
                "DELIVERED", "HELD",
                now.minusHours(4), now.minusHours(3),
                now.minusHours(1), now.minusHours(1), null
        );
        assertFalse(orderService.getOrderDetail(adminId, String.valueOf(deliveredOrder)).canSettleCod());
        assertFalse(adminOrderService.getAdminOrders(adminId, 0, 10, null, null, String.valueOf(deliveredOrder)).items().get(0).canSettleCod());
        BusinessException deliveredEx = assertThrows(
                BusinessException.class,
                () -> adminCodSettlementService.settleCod(adminId, String.valueOf(deliveredOrder), null)
        );
        assertEquals(ErrorCode.ORDER_NOT_SETTLABLE, deliveredEx.getErrorCode());

        // 4. Từ chối đơn COMPLETED có return đang mở (4 trạng thái) -> 409 ORDER_HAS_ACTIVE_RETURN, canSettleCod = false.
        for (String activeStatus : List.of("PENDING_SELLER_RESPONSE", "PENDING", "AWAITING_HANDOVER", "RETURNING")) {
            Long lId = insertListing(sellerId, categoryId, "ActiveRet_" + activeStatus + "_" + tag, "SOLD");
            Long rId = insertPurchaseRequest(lId, buyerId, now.minusHours(5));
            Long oId = insertOrder(
                    rId, lId, buyerId, sellerId,
                    "COMPLETED", "HELD",
                    now.minusHours(5), now.minusHours(4),
                    now.minusHours(2), now.minusHours(2), now.minusHours(1)
            );
            insertActiveReturnRequestRow(oId, buyerId, adminId, activeStatus, now.minusMinutes(30));

            assertFalse(orderService.getOrderDetail(adminId, String.valueOf(oId)).canSettleCod());
            assertFalse(adminOrderService.getAdminOrders(adminId, 0, 10, null, null, String.valueOf(oId)).items().get(0).canSettleCod());
            BusinessException activeReturnEx = assertThrows(
                    BusinessException.class,
                    () -> adminCodSettlementService.settleCod(adminId, String.valueOf(oId), null)
            );
            assertEquals(ErrorCode.ORDER_HAS_ACTIVE_RETURN, activeReturnEx.getErrorCode());
        }
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private String uploadReturnEvidence(Long userId, String filename) {
        MockMultipartFile file = new MockMultipartFile("file", filename, "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(userId, file, "RETURN_EVIDENCE");
        return uploaded.uploadToken();
    }

    private static Jwt jwtFor(Long userId, String role) {
        return Jwt.withTokenValue("test-token-" + userId)
                .header("alg", "HS256")
                .subject(String.valueOf(userId))
                .claim("role", role)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }

    private static String randomTag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private Long insertUser(String role, String status, int emailVerified, String fullName, String email) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, password_hash, status, email_verified, phone_verified, login_failed_at) " +
                            "VALUES (?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', ?, ?, 0, JSON_ARRAY())",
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

    private Long insertListing(Long sellerId, Long categoryId, String title, String status) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, province, ward, status) " +
                            "VALUES (?, ?, ?, 'Mô tả test', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            ps.setString(4, status);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertPurchaseRequest(Long listingId, Long buyerId, LocalDateTime createdAt) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 1000000, 25000, 'Buyer Test', '0912345678', '123 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bình Thạnh', 'ACCEPTED', ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setTimestamp(3, Timestamp.valueOf(createdAt));
            ps.setTimestamp(4, Timestamp.valueOf(createdAt.plusHours(48)));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertOrder(
            Long requestId,
            Long listingId,
            Long buyerId,
            Long sellerId,
            String status,
            String codStatus,
            LocalDateTime createdAt,
            LocalDateTime pickedUpAt,
            LocalDateTime deliveredAt,
            LocalDateTime deliveredRecordedAt,
            LocalDateTime completedAt
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, " +
                            "delivered_recorded_at, completed_at, cod_collected_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bình Thạnh', 'Thành phố Hồ Chí Minh', " +
                            "'123 Lê Lợi', '0912345678', ?, ?, 1025000, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, requestId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setString(5, status);
            ps.setString(6, codStatus);
            ps.setTimestamp(7, Timestamp.valueOf(pickedUpAt));
            ps.setTimestamp(8, Timestamp.valueOf(deliveredAt));
            ps.setTimestamp(9, Timestamp.valueOf(deliveredRecordedAt));
            if (completedAt != null) {
                ps.setTimestamp(10, Timestamp.valueOf(completedAt));
            } else {
                ps.setNull(10, java.sql.Types.TIMESTAMP);
            }
            ps.setTimestamp(11, Timestamp.valueOf(deliveredRecordedAt));
            ps.setTimestamp(12, Timestamp.valueOf(createdAt));
            ps.setTimestamp(13, Timestamp.valueOf(createdAt));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertReturnRequestRow(
            Long orderId,
            Long buyerId,
            String status,
            LocalDateTime createdAt,
            LocalDateTime sellerResponseDeadline
    ) {
        jdbc.update(
                "INSERT INTO return_requests (order_id, buyer_id, reason, evidence_images, status, created_at, seller_response_deadline) " +
                        "VALUES (?, ?, 'Lý do test', JSON_ARRAY('returns/test/img.png'), ?, ?, ?)",
                orderId,
                buyerId,
                status,
                Timestamp.valueOf(createdAt),
                sellerResponseDeadline == null ? null : Timestamp.valueOf(sellerResponseDeadline)
        );
    }

    private void insertClosedReturnRequestRow(
            Long orderId,
            Long buyerId,
            Long adminId,
            String status,
            LocalDateTime now
    ) {
        if ("REJECTED".equals(status)) {
            LocalDateTime createdAt = now.minusHours(1);
            jdbc.update(
                    "INSERT INTO return_requests (order_id, buyer_id, reason, evidence_images, status, seller_response_deadline, processed_by, admin_reason, created_at, processed_at) " +
                            "VALUES (?, ?, 'Lý do test', JSON_ARRAY('returns/test/img.png'), 'REJECTED', ?, ?, 'Không đạt điều kiện', ?, ?)",
                    orderId,
                    buyerId,
                    Timestamp.valueOf(createdAt.plusHours(24)),
                    adminId,
                    Timestamp.valueOf(createdAt),
                    Timestamp.valueOf(now)
            );
        } else {
            LocalDateTime createdAt = now.minusHours(50);
            jdbc.update(
                    "INSERT INTO return_requests (order_id, buyer_id, reason, evidence_images, status, seller_response_deadline, processed_by, created_at, processed_at, return_deadline) " +
                            "VALUES (?, ?, 'Lý do test', JSON_ARRAY('returns/test/img.png'), 'HANDOVER_EXPIRED', ?, ?, ?, ?, ?)",
                    orderId,
                    buyerId,
                    Timestamp.valueOf(createdAt.plusHours(24)),
                    adminId,
                    Timestamp.valueOf(createdAt),
                    Timestamp.valueOf(now.minusHours(49)),
                    Timestamp.valueOf(now.minusHours(1))
            );
        }
    }

    private void insertActiveReturnRequestRow(
            Long orderId,
            Long buyerId,
            Long adminId,
            String status,
            LocalDateTime now
    ) {
        switch (status) {
            case "PENDING_SELLER_RESPONSE" -> insertReturnRequestRow(orderId, buyerId, status, now, now.plusHours(24));
            case "PENDING" -> insertReturnRequestRow(orderId, buyerId, status, now.minusHours(25), now.minusHours(1));
            case "AWAITING_HANDOVER" -> jdbc.update(
                    "INSERT INTO return_requests (order_id, buyer_id, reason, evidence_images, status, seller_response_deadline, processed_by, created_at, processed_at, return_deadline) " +
                            "VALUES (?, ?, 'Lý do test', JSON_ARRAY('returns/test/img.png'), 'AWAITING_HANDOVER', ?, ?, ?, ?, ?)",
                    orderId, buyerId,
                    Timestamp.valueOf(now.plusHours(23)),
                    adminId,
                    Timestamp.valueOf(now.minusHours(1)),
                    Timestamp.valueOf(now),
                    Timestamp.valueOf(now.plusHours(48))
            );
            case "RETURNING" -> jdbc.update(
                    "INSERT INTO return_requests (order_id, buyer_id, reason, evidence_images, status, seller_response_deadline, processed_by, created_at, processed_at, return_deadline, handed_over_at) " +
                            "VALUES (?, ?, 'Lý do test', JSON_ARRAY('returns/test/img.png'), 'RETURNING', ?, ?, ?, ?, ?, ?)",
                    orderId, buyerId,
                    Timestamp.valueOf(now.plusHours(22)),
                    adminId,
                    Timestamp.valueOf(now.minusHours(2)),
                    Timestamp.valueOf(now.minusHours(1)),
                    Timestamp.valueOf(now.plusHours(47)),
                    Timestamp.valueOf(now)
            );
            default -> throw new IllegalArgumentException("Unsupported status: " + status);
        }
    }
}
