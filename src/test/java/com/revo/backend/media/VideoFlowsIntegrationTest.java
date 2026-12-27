package com.revo.backend.media;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.dto.AdminListingDetailResponse;
import com.revo.backend.listing.dto.CreateListingRequest;
import com.revo.backend.listing.dto.ListingDetailResponse;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.listing.service.AdminListingModerationService;
import com.revo.backend.listing.service.ListingService;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.media.service.TestVideoFixtures;
import com.revo.backend.order.dto.AdminReturnPageResponse;
import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.ReturnRequestLookupResponse;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.dto.SellerReturnResponseRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.entity.SellerReturnAction;
import com.revo.backend.order.service.AdminReturnListService;
import com.revo.backend.order.service.ReturnRequestService;
import com.revo.backend.report.dto.CreateReportRequest;
import com.revo.backend.report.dto.ReportPageResponse;
import com.revo.backend.report.dto.ReportResponse;
import com.revo.backend.report.entity.ReportStatus;
import com.revo.backend.report.service.ReportService;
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
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class VideoFlowsIntegrationTest {

    @Autowired
    private MediaService mediaService;

    @Autowired
    private ListingService listingService;

    @Autowired
    private AdminListingModerationService adminListingModerationService;

    @Autowired
    private ReturnRequestService returnRequestService;

    @Autowired
    private AdminReturnListService adminReturnListService;

    @Autowired
    private ReportService reportService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private byte[] validPngBytes;
    private byte[] validMp4Bytes;
    private byte[] validMovBytes;
    private byte[] validWebmBytes;

    @BeforeEach
    void setUpR2Mocks() throws Exception {
        reset(s3Client, s3Presigner);

        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        validPngBytes = baos.toByteArray();

        validMp4Bytes = TestVideoFixtures.validMp4(12_000);
        validMovBytes = TestVideoFixtures.validMov(15_000);
        validWebmBytes = TestVideoFixtures.validWebm(18_000);

        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());
        when(s3Client.copyObject(any(CopyObjectRequest.class)))
                .thenReturn(CopyObjectResponse.builder().build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());
        when(s3Client.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> {
            HeadObjectRequest req = inv.getArgument(0);
            String key = req.key();
            if (key.startsWith("staging/")) {
                if (key.endsWith(".mp4")) {
                    return HeadObjectResponse.builder()
                            .contentLength((long) validMp4Bytes.length)
                            .contentType("video/mp4")
                            .build();
                }
                if (key.endsWith(".mov")) {
                    return HeadObjectResponse.builder()
                            .contentLength((long) validMovBytes.length)
                            .contentType("video/quicktime")
                            .build();
                }
                if (key.endsWith(".webm")) {
                    return HeadObjectResponse.builder()
                            .contentLength((long) validWebmBytes.length)
                            .contentType("video/webm")
                            .build();
                }
                return HeadObjectResponse.builder()
                        .contentLength((long) validPngBytes.length)
                        .contentType("image/png")
                        .build();
            }
            throw S3Exception.builder().statusCode(404).message("Not Found").build();
        });

        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenAnswer(inv -> {
            GetObjectPresignRequest req = inv.getArgument(0);
            String key = req.getObjectRequest().key();
            PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
            when(presigned.url()).thenReturn(URI.create("https://r2.test/" + key).toURL());
            return presigned;
        });
    }

    @Test
    void listingCreateUpdateReplaceAndRemoveVideoWorksEndToEnd() throws Exception {
        String tag = randomAlphaTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", "Admin " + tag, "adm_" + tag + "@test.local", uniquePhone("091"));
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "sel_" + tag + "@test.local", uniquePhone("092"));
        Long categoryId = insertCategory("Cat " + tag);

        String imgToken = uploadImage(sellerId, "LISTING_IMAGE");
        String mp4Token = uploadVideo(sellerId, "LISTING_VIDEO", "demo.mp4", "video/mp4", validMp4Bytes);

        // 1. B07 tạo bài kèm video -> B03 & E10 trả presigned videoUrl
        ListingDetailResponse created = listingService.create(
                sellerId,
                new CreateListingRequest(
                        "Máy ảnh kỹ thuật số",
                        "Quay chụp sắc nét kèm video test thực tế",
                        categoryId,
                        BigDecimal.valueOf(3_500_000L),
                        ItemCondition.USED,
                        ConditionGrade.LIKE_NEW,
                        "Sony",
                        WarrantyType.NONE,
                        null,
                        "Pin zin và dây đeo",
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(imgToken, 1)),
                        mp4Token
                )
        );
        assertNotNull(created.videoUrl());
        assertTrue(created.videoUrl().startsWith("https://r2.test/listings/" + sellerId + "/videos/"));
        assertTrue(created.videoUrl().endsWith(".mp4"));

        String dbVideoKey = jdbc.queryForObject(
                "SELECT video_url FROM product_listings WHERE id = ?",
                String.class,
                created.id()
        );
        assertNotNull(dbVideoKey);
        assertTrue(dbVideoKey.matches("listings/" + sellerId + "/videos/[a-f0-9]{32}\\.mp4"));

        // E10 cũng trả presigned videoUrl
        AdminListingDetailResponse adminDetail =
                adminListingModerationService.getAdminListingDetail(adminId, String.valueOf(created.id()));
        assertEquals(created.videoUrl(), adminDetail.videoUrl());

        // Tái sử dụng cùng videoToken cho bài khác -> 422 UPLOAD_TOKEN_INVALID
        String imgToken2 = uploadImage(sellerId, "LISTING_IMAGE");
        BusinessException reuseEx = assertThrows(BusinessException.class, () -> listingService.create(
                sellerId,
                new CreateListingRequest(
                        "Bài khác",
                        "Mô tả sạch",
                        categoryId,
                        BigDecimal.valueOf(1_000_000L),
                        ItemCondition.USED,
                        ConditionGrade.GOOD,
                        "Canon",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(imgToken2, 1)),
                        mp4Token
                )
        ));
        assertEquals(ErrorCode.UPLOAD_TOKEN_INVALID, reuseEx.getErrorCode());

        // 2. B08 không gửi videoUploadToken -> giữ nguyên video cũ
        ListingDetailResponse kept = listingService.update(
                sellerId,
                String.valueOf(created.id()),
                jsonMapper.readTree("{\"title\":\"Máy ảnh Sony đời mới\"}")
        );
        assertEquals(created.videoUrl(), kept.videoUrl());

        // 3. B08 thay video mới (MOV)
        String movToken = uploadVideo(sellerId, "LISTING_VIDEO", "new.mov", "video/quicktime", validMovBytes);
        ListingDetailResponse replaced = listingService.update(
                sellerId,
                String.valueOf(created.id()),
                jsonMapper.readTree("{\"videoUploadToken\":\"" + movToken + "\"}")
        );
        assertNotNull(replaced.videoUrl());
        assertTrue(replaced.videoUrl().endsWith(".mov"));
        assertNotEquals(created.videoUrl(), replaced.videoUrl());

        // 4. B08 gửi null -> gỡ sạch video
        ListingDetailResponse clearedNull = listingService.update(
                sellerId,
                String.valueOf(created.id()),
                jsonMapper.readTree("{\"videoUploadToken\":null}")
        );
        assertNull(clearedNull.videoUrl());
        String dbKeyAfterClear = jdbc.queryForObject(
                "SELECT video_url FROM product_listings WHERE id = ?",
                String.class,
                created.id()
        );
        assertNull(dbKeyAfterClear);

        // 5. Gắn lại rồi gỡ bằng chuỗi rỗng ""
        String webmToken = uploadVideo(sellerId, "LISTING_VIDEO", "readd.webm", "video/webm", validWebmBytes);
        ListingDetailResponse reAdded = listingService.update(
                sellerId,
                String.valueOf(created.id()),
                jsonMapper.readTree("{\"videoUploadToken\":\"" + webmToken + "\"}")
        );
        assertNotNull(reAdded.videoUrl());
        assertTrue(reAdded.videoUrl().endsWith(".webm"));

        ListingDetailResponse clearedEmpty = listingService.update(
                sellerId,
                String.valueOf(created.id()),
                jsonMapper.readTree("{\"videoUploadToken\":\"\"}")
        );
        assertNull(clearedEmpty.videoUrl());
    }

    @Test
    void returnCreateWithVideoOnlyAndSellerDisputeVideoAndAgreeRejectsVideo() {
        String tag = randomAlphaTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", "Admin " + tag, "adm_" + tag + "@test.local", uniquePhone("093"));
        Long sellerId = insertUser("USER", "ACTIVE", "Seller " + tag, "sel_" + tag + "@test.local", uniquePhone("094"));
        Long restrictedBuyerId = insertUser("USER", "RESTRICTED", "Buyer " + tag, "buy_" + tag + "@test.local", uniquePhone("095"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(sellerId, categoryId, "Item " + tag, "IN_TRANSACTION");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Long reqId = insertPurchaseRequest(listingId, restrictedBuyerId, now.minusHours(10));
        Long orderId = insertDeliveredOrder(reqId, listingId, restrictedBuyerId, sellerId, now);

        // 1. D01 không có cả ảnh lẫn video -> 422 INVALID_RETURN_EVIDENCE
        BusinessException emptyEvidence = assertThrows(
                BusinessException.class,
                () -> returnRequestService.create(
                        restrictedBuyerId,
                        String.valueOf(orderId),
                        new CreateReturnRequest("Sản phẩm lỗi", List.of(), null)
                )
        );
        assertEquals(ErrorCode.INVALID_RETURN_EVIDENCE, emptyEvidence.getErrorCode());

        // 2. D01 chỉ có video (0 ảnh, buyer RESTRICTED) -> thành công + DB constraint chấp nhận
        String buyerVideoToken = uploadVideo(restrictedBuyerId, "RETURN_EVIDENCE_VIDEO", "unbox.mp4", "video/mp4", validMp4Bytes);
        ReturnRequestService.CreateResult created = returnRequestService.create(
                restrictedBuyerId,
                String.valueOf(orderId),
                new CreateReturnRequest("Mở hộp thấy vỡ màn hình", List.of(), buyerVideoToken)
        );
        assertTrue(created.created());
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, created.response().status());
        assertTrue(created.response().evidenceImages().isEmpty());
        assertNotNull(created.response().evidenceVideoUrl());
        assertTrue(created.response().evidenceVideoUrl().startsWith("https://r2.test/returns/" + orderId + "/videos/"));

        // Retry đúng cùng video token -> idempotent (created = false)
        ReturnRequestService.CreateResult retrySame = returnRequestService.create(
                restrictedBuyerId,
                String.valueOf(orderId),
                new CreateReturnRequest("Mở hộp thấy vỡ màn hình", null, buyerVideoToken)
        );
        assertFalse(retrySame.created());
        assertEquals(created.response().id(), retrySame.response().id());

        // Retry đổi video token -> 409 RETURN_REQUEST_ALREADY_EXISTS
        String otherBuyerVideo = uploadVideo(restrictedBuyerId, "RETURN_EVIDENCE_VIDEO", "other.mp4", "video/mp4", validMp4Bytes);
        BusinessException retryDiff = assertThrows(
                BusinessException.class,
                () -> returnRequestService.create(
                        restrictedBuyerId,
                        String.valueOf(orderId),
                        new CreateReturnRequest("Mở hộp thấy vỡ màn hình", List.of(), otherBuyerVideo)
                )
        );
        assertEquals(ErrorCode.RETURN_REQUEST_ALREADY_EXISTS, retryDiff.getErrorCode());

        // 3. D01b seller AGREE kèm video -> 400 VALIDATION_ERROR
        String sellerVideoToken = uploadVideo(sellerId, "RETURN_EVIDENCE_VIDEO", "pack.mov", "video/quicktime", validMovBytes);
        BusinessException agreeWithVideo = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        sellerId,
                        String.valueOf(orderId),
                        new SellerReturnResponseRequest("AGREE", "Ok", null, sellerVideoToken)
                )
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, agreeWithVideo.getErrorCode());

        // 4. D01b seller DISPUTE kèm video (0 ảnh) -> chuyển PENDING, D02 & D07 đều trả cả 2 video URL
        SellerReturnResponseRequest disputeReq = new SellerReturnResponseRequest(
                "DISPUTE",
                "Video đóng gói nguyên vẹn trước khi bàn giao",
                List.of(),
                sellerVideoToken
        );
        ReturnRequestResponse disputed = returnRequestService.respondBySeller(sellerId, String.valueOf(orderId), disputeReq);
        assertEquals(ReturnStatus.PENDING, disputed.status());
        assertEquals(SellerReturnAction.DISPUTE, disputed.sellerResponseAction());
        assertNotNull(disputed.evidenceVideoUrl());
        assertNotNull(disputed.sellerEvidenceVideoUrl());
        assertTrue(disputed.sellerEvidenceVideoUrl().endsWith(".mov"));

        // Retry DISPUTE cùng payload + cùng video token -> 200 OK
        ReturnRequestResponse disputedRetry = returnRequestService.respondBySeller(sellerId, String.valueOf(orderId), disputeReq);
        assertEquals(disputed.sellerRespondedAt(), disputedRetry.sellerRespondedAt());

        // Retry DISPUTE bỏ video -> 409 RETURN_SELLER_RESPONSE_CLOSED
        BusinessException changedDispute = assertThrows(
                BusinessException.class,
                () -> returnRequestService.respondBySeller(
                        sellerId,
                        String.valueOf(orderId),
                        new SellerReturnResponseRequest("DISPUTE", "Video đóng gói nguyên vẹn trước khi bàn giao", List.of(), null)
                )
        );
        assertEquals(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED, changedDispute.getErrorCode());

        // Kiểm tra D02 và D07 trả đầy đủ evidenceVideoUrl và sellerEvidenceVideoUrl
        ReturnRequestLookupResponse d02 = returnRequestService.getForOrder(adminId, String.valueOf(orderId));
        assertEquals(created.response().evidenceVideoUrl(), d02.returnRequest().evidenceVideoUrl());
        assertEquals(disputed.sellerEvidenceVideoUrl(), d02.returnRequest().sellerEvidenceVideoUrl());

        AdminReturnPageResponse d07 = adminReturnListService.getReturns(adminId, 0, 50, "PENDING", null);
        ReturnRequestResponse foundInD07 = d07.items().stream()
                .filter(item -> item.id().equals(created.response().id()))
                .findFirst()
                .orElseThrow();
        assertEquals(disputed.sellerEvidenceVideoUrl(), foundInD07.sellerEvidenceVideoUrl());
    }

    @Test
    void reportUserWithVideoOnlyAndOrderComplaintWithVideoByRestrictedUser() {
        String tag = randomAlphaTag();
        Long adminId = insertUser("ADMIN", "ACTIVE", "Admin " + tag, "adm_" + tag + "@test.local", uniquePhone("096"));
        Long activeReporterId = insertUser("USER", "ACTIVE", "Rep " + tag, "rep_" + tag + "@test.local", uniquePhone("097"));
        Long badUserId = insertUser("USER", "ACTIVE", "Bad " + tag, "bad_" + tag + "@test.local", uniquePhone("098"));
        Long restrictedUserId = insertUser("USER", "RESTRICTED", "Res " + tag, "res_" + tag + "@test.local", uniquePhone("099"));
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertListing(badUserId, categoryId, "Item " + tag, "IN_TRANSACTION");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Long reqId = insertPurchaseRequest(listingId, restrictedUserId, now.minusHours(10));
        Long orderId = insertDeliveredOrder(reqId, listingId, restrictedUserId, badUserId, now);

        // 1. USER_REPORT không có content, ảnh hay video -> 422 REPORT_EVIDENCE_REQUIRED
        BusinessException noEvidence = assertThrows(
                BusinessException.class,
                () -> reportService.createReport(
                        activeReporterId,
                        new CreateReportRequest("USER_REPORT", badUserId, null, "   ", List.of(), null)
                )
        );
        assertEquals(ErrorCode.REPORT_EVIDENCE_REQUIRED, noEvidence.getErrorCode());

        // 2. USER_REPORT chỉ có video (content = null, 0 ảnh) -> thành công & DB chk_reports_content chấp nhận
        String userReportVideo = uploadVideo(activeReporterId, "REPORT_EVIDENCE_VIDEO", "scam.webm", "video/webm", validWebmBytes);
        ReportResponse userReport = reportService.createReport(
                activeReporterId,
                new CreateReportRequest("USER_REPORT", badUserId, null, null, List.of(), userReportVideo)
        );
        assertEquals(ReportStatus.PENDING, userReport.status());
        assertNull(userReport.content());
        assertTrue(userReport.evidenceImages().isEmpty());
        assertNotNull(userReport.evidenceVideoUrl());
        assertTrue(userReport.evidenceVideoUrl().startsWith("https://r2.test/reports/" + activeReporterId + "/videos/"));
        assertTrue(userReport.evidenceVideoUrl().endsWith(".webm"));

        // E03 & E04 trả đầy đủ evidenceVideoUrl
        ReportResponse detail = reportService.getReportDetail(adminId, String.valueOf(userReport.id()));
        assertEquals(userReport.evidenceVideoUrl(), detail.evidenceVideoUrl());

        ReportPageResponse adminQueue = reportService.getAdminReports(
                adminId, "USER_REPORT", "PENDING", String.valueOf(activeReporterId), null, null, 0, 20
        );
        assertTrue(adminQueue.items().stream().anyMatch(r ->
                r.id().equals(userReport.id()) && userReport.evidenceVideoUrl().equals(r.evidenceVideoUrl())
        ));

        // 3. ORDER_COMPLAINT bởi USER RESTRICTED kèm video chứng cứ -> thành công
        String complaintVideo = uploadVideo(restrictedUserId, "REPORT_EVIDENCE_VIDEO", "order.mp4", "video/mp4", validMp4Bytes);
        ReportResponse complaint = reportService.createReport(
                restrictedUserId,
                new CreateReportRequest("ORDER_COMPLAINT", badUserId, orderId, "Giao sai mẫu sản phẩm", List.of(), complaintVideo)
        );
        assertNotNull(complaint.evidenceVideoUrl());
        assertTrue(complaint.evidenceVideoUrl().startsWith("https://r2.test/reports/" + restrictedUserId + "/videos/"));
        assertTrue(complaint.evidenceVideoUrl().endsWith(".mp4"));
    }

    private String uploadImage(Long userId, String purpose) {
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", validPngBytes);
        MediaUploadResponse resp = mediaService.upload(userId, file, purpose);
        return resp.uploadToken();
    }

    private String uploadVideo(Long userId, String purpose, String filename, String contentType, byte[] bytes) {
        MockMultipartFile file = new MockMultipartFile("file", filename, contentType, bytes);
        MediaUploadResponse resp = mediaService.uploadVideo(userId, file, purpose);
        return resp.uploadToken();
    }

    private static String randomAlphaTag() {
        return "v" + UUID.randomUUID().toString().replace("-", "").replaceAll("[0-9]", "a").substring(0, 8);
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
                            "VALUES (?, ?, 1000000, 25000, 'Buyer Test', '0912345678', '123 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'ACCEPTED', ?, ?, 'COD')",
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

    private Long insertDeliveredOrder(
            Long requestId,
            Long listingId,
            Long buyerId,
            Long sellerId,
            LocalDateTime now
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, " +
                            "delivered_recorded_at, cod_collected_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Buyer Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'123 Lê Lợi', '0912345678', 'DELIVERED', 'HELD', 1025000, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, requestId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setTimestamp(5, Timestamp.valueOf(now.minusHours(5)));
            ps.setTimestamp(6, Timestamp.valueOf(now.minusHours(2)));
            ps.setTimestamp(7, Timestamp.valueOf(now.minusHours(2)));
            ps.setTimestamp(8, Timestamp.valueOf(now.minusHours(2)));
            ps.setTimestamp(9, Timestamp.valueOf(now.minusHours(10)));
            ps.setTimestamp(10, Timestamp.valueOf(now.minusHours(10)));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }
}
