package com.revo.backend.listing.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.dto.*;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.dto.CreateOrderRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.service.OrderService;
import com.revo.backend.order.service.PlatformFeeService;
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
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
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
class Wave4ListingDetailsAndReputationIntegrationTest {

    @Autowired
    private ListingService listingService;

    @Autowired
    private AdminListingModerationService adminListingModerationService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private PlatformFeeService platformFeeService;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private byte[] validPngBytes;

    @BeforeEach
    void setUpR2Mocks() throws Exception {
        reset(s3Client, s3Presigner);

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
    void b07CreatesWith8FieldsAndExposesInB03E10B04B02AndBrandSearch() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long adminId = insertUser("ADMIN", "Admin " + tag, "adm_" + tag + "@test.local", uniquePhone("091"));
        Long sellerId = insertUser("USER", "Seller " + tag, "sel_" + tag + "@test.local", uniquePhone("092"));
        Long categoryId = insertCategory("Cat " + tag);

        String uniqueBrand = "BrandRevo" + tag;
        LocalDate warrantyUntil = LocalDate.now(ZoneOffset.UTC).plusDays(90);
        String uploadToken = uploadListingPng(sellerId);

        ListingDetailResponse created = listingService.create(
                sellerId,
                new CreateListingRequest(
                        "Tai nghe không dây đời mới",
                        "Âm thanh tốt, pin còn khỏe",
                        categoryId,
                        BigDecimal.valueOf(1_500_000L),
                        ItemCondition.USED,
                        ConditionGrade.LIKE_NEW,
                        "  " + uniqueBrand + "  ",
                        WarrantyType.MANUFACTURER,
                        warrantyUntil,
                        "  Cáp sạc và hộp sạc zin  ",
                        true,
                        "  Xước nhẹ nắp hộp  ",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploadToken, 1))
                )
        );

        // B03 trả đủ 7 trường chi tiết và không còn allowNegotiation / hasOriginalBox / hasReceipt trong JSON
        assertEquals(ConditionGrade.LIKE_NEW, created.conditionGrade());
        assertEquals(uniqueBrand, created.brand());
        assertEquals(WarrantyType.MANUFACTURER, created.warrantyType());
        assertEquals(warrantyUntil, created.warrantyUntil());
        assertEquals("Cáp sạc và hộp sạc zin", created.includedAccessories());
        assertTrue(created.hasDefects());
        assertEquals("Xước nhẹ nắp hộp", created.knownDefects());
        JsonNode createdJson = jsonMapper.readTree(jsonMapper.writeValueAsString(created));
        assertFalse(createdJson.has("allowNegotiation"));
        assertFalse(createdJson.has("hasOriginalBox"));
        assertFalse(createdJson.has("hasReceipt"));

        // B07 tạo bài với includedAccessories = null thành công
        String uploadTokenNoAcc = uploadListingPng(sellerId);
        ListingDetailResponse createdNoAcc = listingService.create(
                sellerId,
                buildCreateReq(
                        categoryId, uploadTokenNoAcc, ItemCondition.USED, ConditionGrade.GOOD,
                        "Sony", WarrantyType.NONE, null, null, false, null
                )
        );
        assertNotNull(createdNoAcc.id());
        assertNull(createdNoAcc.includedAccessories());

        // E10 (Admin chi tiết bài đăng) trả đủ 7 trường chi tiết và không còn allowNegotiation
        AdminListingDetailResponse adminDetail =
                adminListingModerationService.getAdminListingDetail(adminId, String.valueOf(created.id()));
        assertEquals(ConditionGrade.LIKE_NEW, adminDetail.conditionGrade());
        assertEquals(uniqueBrand, adminDetail.brand());
        assertEquals(WarrantyType.MANUFACTURER, adminDetail.warrantyType());
        assertEquals(warrantyUntil, adminDetail.warrantyUntil());
        assertEquals("Cáp sạc và hộp sạc zin", adminDetail.includedAccessories());
        assertTrue(adminDetail.hasDefects());
        assertEquals("Xước nhẹ nắp hộp", adminDetail.knownDefects());
        JsonNode adminJson = jsonMapper.readTree(jsonMapper.writeValueAsString(adminDetail));
        assertFalse(adminJson.has("allowNegotiation"));
        assertFalse(adminJson.has("hasOriginalBox"));
        assertFalse(adminJson.has("hasReceipt"));

        // B04 (Quản lý bài đăng cá nhân)
        MyListingsResponse myListings = listingService.getMyListings(sellerId, "0", "10", "ALL");
        MyListingsResponse.OwnerListingCard ownerCard = myListings.items().stream()
                .filter(c -> c.id().equals(created.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ConditionGrade.LIKE_NEW, ownerCard.conditionGrade());
        assertEquals(uniqueBrand, ownerCard.brand());

        // B02 tìm thấy bài đăng theo q khớp brand (dù không nằm trong title/description)
        ListingSearchResponse searchResp = listingService.search(new ListingSearchRequest(
                "0", "20", uniqueBrand, null, null, null, null, null, null
        ));
        ListingSearchResponse.ListingCard found = searchResp.items().stream()
                .filter(c -> c.id().equals(created.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ConditionGrade.LIKE_NEW, found.conditionGrade());
        assertEquals(uniqueBrand, found.brand());
    }

    @Test
    void b07AndB08EnforceFieldValidationAutoClearAndContactLeakRules() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "Seller " + tag, "val_" + tag + "@test.local", uniquePhone("093"));
        Long categoryId = insertCategory("Cat " + tag);
        String uploadToken = uploadListingPng(sellerId);

        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate futureDate = LocalDate.now(ZoneOffset.UTC).plusDays(45);

        // 1. NEW + LIKE_NEW -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.NEW, ConditionGrade.LIKE_NEW,
                "Apple", WarrantyType.NONE, null, null, false, null
        )));

        // 2. USED + UNOPENED -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.UNOPENED,
                "Apple", WarrantyType.NONE, null, null, false, null
        )));

        // 3. warrantyType = NONE kèm warrantyUntil != null -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, futureDate, null, false, null
        )));

        // 4. warrantyUntil trong quá khứ -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.SHOP, yesterday, null, false, null
        )));

        // 5. hasDefects = true nhưng thiếu knownDefects -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, true, "   "
        )));

        // 6. hasDefects = false nhưng có knownDefects -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, false, "Xước viền nhẹ"
        )));

        // 7. ContactLeakFilter trên brand / includedAccessories / knownDefects -> 422 CONTACT_INFO_NOT_ALLOWED
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple zalo 0912345678", WarrantyType.NONE, null, null, false, null
        )));
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, "Sạc zin gọi 0912345678", false, null
        )));
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, true, "Xem máy tại số nhà 45 Lê Lợi"
        )));
        verify(s3Client, never()).copyObject(any(CopyObjectRequest.class));

        // Tạo bài hợp lệ để kiểm tra các nhánh B08
        ListingDetailResponse created = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Sony", WarrantyType.MANUFACTURER, futureDate, "Dây sạc zin", true, "Xước nhẹ mặt lưng"
        ));
        String listingIdStr = String.valueOf(created.id());

        // B08 validate lỗi chéo
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"conditionGrade\":\"UNOPENED\"}")
        ));
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"warrantyUntil\":\"" + yesterday + "\"}")
        ));
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"hasDefects\":false,\"knownDefects\":\"Vẫn lỗi\"}")
        ));
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"warrantyType\":\"NONE\",\"warrantyUntil\":\"" + futureDate + "\"}")
        ));

        // B08 từ chối các trường đã gỡ bỏ allowNegotiation / hasOriginalBox / hasReceipt -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"allowNegotiation\":true}")
        ));
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"hasOriginalBox\":true}")
        ));
        assertValidationError(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"hasReceipt\":true}")
        ));

        // B08 chặn ContactLeakFilter trên brand / includedAccessories (SĐT, Zalo, link) / knownDefects
        assertContactLeak(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"brand\":\"Sony nhắn zalo\"}")
        ));
        assertContactLeak(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"includedAccessories\":\"Phụ kiện fb.com/abc\"}")
        ));
        assertContactLeak(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"includedAccessories\":\"Cáp zin nhắn zalo 0912345678\"}")
        ));
        assertContactLeak(() -> listingService.update(
                sellerId, listingIdStr, jsonMapper.readTree("{\"knownDefects\":\"Qua 120 đường Nguyễn Trãi xem lỗi\"}")
        ));

        // B08 đổi hasDefects -> false (không gửi knownDefects) tự xóa knownDefects = null;
        // đổi warrantyType -> NONE (không gửi warrantyUntil) tự xóa warrantyUntil = null;
        // gửi brand = null để xóa rõ ràng.
        ListingDetailResponse patched = listingService.update(
                sellerId,
                listingIdStr,
                jsonMapper.readTree("{\"hasDefects\":false,\"warrantyType\":\"NONE\",\"brand\":null}")
        );
        assertFalse(patched.hasDefects());
        assertNull(patched.knownDefects());
        assertEquals(WarrantyType.NONE, patched.warrantyType());
        assertNull(patched.warrantyUntil());
        assertNull(patched.brand());
        // Trường không có trong patch giữ nguyên
        assertEquals("Dây sạc zin", patched.includedAccessories());

        // B08 gửi includedAccessories: null xóa sạch về null
        ListingDetailResponse clearedAccByNull = listingService.update(
                sellerId,
                listingIdStr,
                jsonMapper.readTree("{\"includedAccessories\":null}")
        );
        assertNull(clearedAccByNull.includedAccessories());

        // B08 cập nhật lại phụ kiện rồi gửi chuỗi rỗng/khoảng trắng -> cũng xóa sạch về null
        ListingDetailResponse updatedAcc = listingService.update(
                sellerId,
                listingIdStr,
                jsonMapper.readTree("{\"includedAccessories\":\"  Củ sạc nhanh 65W  \"}")
        );
        assertEquals("Củ sạc nhanh 65W", updatedAcc.includedAccessories());

        ListingDetailResponse clearedAccByBlank = listingService.update(
                sellerId,
                listingIdStr,
                jsonMapper.readTree("{\"includedAccessories\":\"   \"}")
        );
        assertNull(clearedAccByBlank.includedAccessories());
    }

    @Test
    void directOrderUsesExactListedPriceForBothCodAndOnlineAndPreventsDoublePurchase() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "Seller " + tag, "dir_s_" + tag + "@test.local", uniquePhone("094"));
        Long buyer1Id = insertUser("USER", "Buyer1 " + tag, "dir_b1_" + tag + "@test.local", uniquePhone("095"));
        Long buyer2Id = insertUser("USER", "Buyer2 " + tag, "dir_b2_" + tag + "@test.local", uniquePhone("096"));
        Long categoryId = insertCategory("Cat " + tag);

        ListingDetailResponse codListing = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadListingPng(sellerId), 1_000_000L, ItemCondition.USED, ConditionGrade.LIKE_NEW,
                "Samsung", WarrantyType.NONE, null, null, false, null
        ));

        // Đặt mua trực tiếp COD -> tạo thẳng đơn PENDING_PICKUP đúng giá niêm yết 1.000.000đ
        OrderDetailResponse codOrder = orderService.createOrder(
                buyer1Id,
                new CreateOrderRequest(
                        codListing.id(),
                        PaymentMethod.COD,
                        "Nguyễn Văn Mua",
                        "0912345678",
                        "123 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        "Giao giờ hành chính"
                )
        );
        assertNotNull(codOrder.id());
        assertEquals(OrderStatus.PENDING_PICKUP, codOrder.status());
        assertEquals(1_000_000L, codOrder.transactionPrice());
        assertEquals("Giao giờ hành chính", codOrder.note());
        PlatformFeeService.PlatformFeeBreakdown fee = platformFeeService.calculate(1_000_000L);
        assertEquals(fee.feeAmount(), codOrder.platformFeeAmount());
        assertEquals(fee.sellerPayoutAmount(), codOrder.sellerPayoutAmount());

        // Người mua thứ 2 bấm mua cùng bài đang IN_TRANSACTION -> 409 LISTING_NOT_AVAILABLE
        BusinessException secondBuyerEx = assertThrows(BusinessException.class, () -> orderService.createOrder(
                buyer2Id,
                new CreateOrderRequest(
                        codListing.id(),
                        PaymentMethod.ONLINE,
                        "Buyer 2",
                        "0912345679",
                        "20 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        null
                )
        ));
        assertEquals(ErrorCode.LISTING_NOT_AVAILABLE, secondBuyerEx.getErrorCode());
    }

    @Test
    void b03SellerReputationMatchesSettledOrdersAndHidesPhoneVerifiedAndPickupAddress() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "Seller " + tag, "rep_s_" + tag + "@test.local", uniquePhone("096"));
        Long buyer1Id = insertUser("USER", "Buyer1 " + tag, "rep_b1_" + tag + "@test.local", uniquePhone("097"));
        Long otherUserId = insertUser("USER", "Other " + tag, "rep_o_" + tag + "@test.local", uniquePhone("099"));
        Long categoryId = insertCategory("Cat " + tag);

        // Tạo lịch sử đơn cho seller: 2 COMPLETED+SETTLED, 1 COMPLETED+HELD (chưa quyết toán - không cộng uy tín),
        // 1 RETURNED, 1 SELLER_CANCEL_BEFORE_PICKUP -> 2/4 = 50.0%
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "HELD", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "RETURNED", "REFUNDED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "CANCELED", "NO_COLLECTION", "SELLER_CANCEL_BEFORE_PICKUP");

        String uploadToken = uploadListingPng(sellerId);
        ListingDetailResponse listing = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, 2_500_000L, ItemCondition.USED, ConditionGrade.GOOD,
                "Dell", WarrantyType.NONE, null, null, false, null
        ));

        ListingDetailResponse publicDetail = listingService.getDetail(String.valueOf(listing.id()), buyer1Id);
        assertNull(publicDetail.pickupAddressLine());
        assertNotNull(listing.pickupAddressLine());
        assertNotNull(publicDetail.seller().joinedAt());
        assertNotNull(publicDetail.seller().reputation());
        assertEquals(2L, publicDetail.seller().reputation().completedSalesCount());
        assertEquals(1L, publicDetail.seller().reputation().returnedSalesCount());
        assertEquals(1L, publicDetail.seller().reputation().sellerFaultCanceledCount());
        assertEquals(new BigDecimal("50.0"), publicDetail.seller().reputation().fulfillmentRate());

        JsonNode b03Json = jsonMapper.readTree(jsonMapper.writeValueAsString(publicDetail));
        assertFalse(b03Json.get("seller").has("phoneVerified"));
    }

    private CreateListingRequest buildCreateReq(
            Long categoryId,
            String uploadToken,
            ItemCondition itemCondition,
            ConditionGrade conditionGrade,
            String brand,
            WarrantyType warrantyType,
            LocalDate warrantyUntil,
            String includedAccessories,
            boolean hasDefects,
            String knownDefects
    ) {
        return buildCreateReq(
                categoryId,
                uploadToken,
                1_000_000L,
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects
        );
    }

    private CreateListingRequest buildCreateReq(
            Long categoryId,
            String uploadToken,
            long listedPrice,
            ItemCondition itemCondition,
            ConditionGrade conditionGrade,
            String brand,
            WarrantyType warrantyType,
            LocalDate warrantyUntil,
            String includedAccessories,
            boolean hasDefects,
            String knownDefects
    ) {
        return new CreateListingRequest(
                "Sản phẩm kiểm thử",
                "Mô tả chi tiết sản phẩm sạch",
                categoryId,
                BigDecimal.valueOf(listedPrice),
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects,
                "Thành phố Hồ Chí Minh",
                "Phường Bến Thành",
                List.of(new CreateListingRequest.ImageInput(uploadToken, 1))
        );
    }

    private void assertValidationError(Runnable action) {
        BusinessException ex = assertThrows(BusinessException.class, action::run);
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getErrorCode().getHttpStatus());
    }

    private void assertContactLeak(Runnable action) {
        BusinessException ex = assertThrows(BusinessException.class, action::run);
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
    }

    private String uploadListingPng(Long sellerId) {
        MockMultipartFile file = new MockMultipartFile("file", "listing.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(sellerId, file, "LISTING_IMAGE");
        return uploaded.uploadToken();
    }

    private static String uniquePhone(String prefix3) {
        int random7 = Math.abs(UUID.randomUUID().hashCode()) % 10_000_000;
        return prefix3 + String.format("%07d", random7);
    }

    private Long insertUser(String role, String fullName, String email, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, " +
                            "address_line, province, ward, login_failed_at) " +
                            "VALUES (?, ?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', 'ACTIVE', 1, 1, " +
                            "'100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            ps.setString(4, phone);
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

    private void insertHistoricalOrder(
            Long categoryId,
            Long sellerId,
            Long buyerId,
            String status,
            String codStatus,
            String cancelCode
    ) {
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

        boolean isCompleted = "COMPLETED".equals(status);
        boolean isReturned = "RETURNED".equals(status);
        boolean isCanceled = "CANCELED".equals(status);

        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cancel_code, canceled_at, cod_collected_at, cod_settled_at, cod_refunded_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', ?, ?, 1025000, ?, ?, ?, ?, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')"
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setLong(3, sellerId);
            ps.setString(4, status);
            ps.setString(5, codStatus);
            setTs(ps, 6, isCompleted || isReturned ? base.plusHours(1) : null);
            setTs(ps, 7, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 8, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 9, isCompleted ? base.plusHours(3) : null);
            if (cancelCode != null) ps.setString(10, cancelCode); else ps.setNull(10, java.sql.Types.VARCHAR);
            setTs(ps, 11, isCanceled ? base.plusHours(1) : null);
            setTs(ps, 12, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 13, "SETTLED".equals(codStatus) ? base.plusDays(4) : null);
            setTs(ps, 14, isReturned ? base.plusHours(4) : null);
            ps.setTimestamp(15, Timestamp.valueOf(base));
            ps.setTimestamp(16, Timestamp.valueOf(base));
            return ps;
        });
    }

    private static void setTs(PreparedStatement ps, int index, LocalDateTime value) throws java.sql.SQLException {
        if (value != null) {
            ps.setTimestamp(index, Timestamp.valueOf(value));
        } else {
            ps.setNull(index, java.sql.Types.TIMESTAMP);
        }
    }
}
