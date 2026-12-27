package com.revo.backend.listing.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.dto.*;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.service.PlatformFeeService;
import com.revo.backend.purchase.dto.CreatePurchaseRequestRequest;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestItem;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestPage;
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
    private PurchaseRequestService purchaseRequestService;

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
                        false,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploadToken, 1))
                )
        );

        // B03 trả đủ 8 trường mới và không còn hasOriginalBox / hasReceipt trong JSON
        assertEquals(ConditionGrade.LIKE_NEW, created.conditionGrade());
        assertEquals(uniqueBrand, created.brand());
        assertEquals(WarrantyType.MANUFACTURER, created.warrantyType());
        assertEquals(warrantyUntil, created.warrantyUntil());
        assertEquals("Cáp sạc và hộp sạc zin", created.includedAccessories());
        assertTrue(created.hasDefects());
        assertEquals("Xước nhẹ nắp hộp", created.knownDefects());
        assertFalse(created.allowNegotiation());
        JsonNode createdJson = jsonMapper.readTree(jsonMapper.writeValueAsString(created));
        assertFalse(createdJson.has("hasOriginalBox"));
        assertFalse(createdJson.has("hasReceipt"));

        // B07 tạo bài với includedAccessories = null thành công
        String uploadTokenNoAcc = uploadListingPng(sellerId);
        ListingDetailResponse createdNoAcc = listingService.create(
                sellerId,
                buildCreateReq(
                        categoryId, uploadTokenNoAcc, ItemCondition.USED, ConditionGrade.GOOD,
                        "Sony", WarrantyType.NONE, null, null, false, null, true
                )
        );
        assertNotNull(createdNoAcc.id());
        assertNull(createdNoAcc.includedAccessories());

        // E10 (Admin chi tiết bài đăng) trả đủ 8 trường mới và không còn hasOriginalBox / hasReceipt trong JSON
        AdminListingDetailResponse adminDetail =
                adminListingModerationService.getAdminListingDetail(adminId, String.valueOf(created.id()));
        assertEquals(ConditionGrade.LIKE_NEW, adminDetail.conditionGrade());
        assertEquals(uniqueBrand, adminDetail.brand());
        assertEquals(WarrantyType.MANUFACTURER, adminDetail.warrantyType());
        assertEquals(warrantyUntil, adminDetail.warrantyUntil());
        assertEquals("Cáp sạc và hộp sạc zin", adminDetail.includedAccessories());
        assertTrue(adminDetail.hasDefects());
        assertEquals("Xước nhẹ nắp hộp", adminDetail.knownDefects());
        assertFalse(adminDetail.allowNegotiation());
        JsonNode adminJson = jsonMapper.readTree(jsonMapper.writeValueAsString(adminDetail));
        assertFalse(adminJson.has("hasOriginalBox"));
        assertFalse(adminJson.has("hasReceipt"));

        // B04 (Quản lý bài đăng cá nhân) trả 3 trường gọn
        MyListingsResponse myListings = listingService.getMyListings(sellerId, "0", "10", "ALL");
        MyListingsResponse.OwnerListingCard ownerCard = myListings.items().stream()
                .filter(c -> c.id().equals(created.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ConditionGrade.LIKE_NEW, ownerCard.conditionGrade());
        assertEquals(uniqueBrand, ownerCard.brand());
        assertFalse(ownerCard.allowNegotiation());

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
        assertFalse(found.allowNegotiation());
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
                "Apple", WarrantyType.NONE, null, null, false, null, true
        )));

        // 2. USED + UNOPENED -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.UNOPENED,
                "Apple", WarrantyType.NONE, null, null, false, null, true
        )));

        // 3. warrantyType = NONE kèm warrantyUntil != null -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, futureDate, null, false, null, true
        )));

        // 4. warrantyUntil trong quá khứ -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.SHOP, yesterday, null, false, null, true
        )));

        // 5. hasDefects = true nhưng thiếu knownDefects -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, true, "   ", true
        )));

        // 6. hasDefects = false nhưng có knownDefects -> 400 VALIDATION_ERROR
        assertValidationError(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, false, "Xước viền nhẹ", true
        )));

        // 7. ContactLeakFilter trên brand / includedAccessories / knownDefects -> 422 CONTACT_INFO_NOT_ALLOWED
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple zalo 0912345678", WarrantyType.NONE, null, null, false, null, true
        )));
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, "Sạc zin gọi 0912345678", false, null, true
        )));
        assertContactLeak(() -> listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Apple", WarrantyType.NONE, null, null, true, "Xem máy tại số nhà 45 Lê Lợi", true
        )));
        verify(s3Client, never()).copyObject(any(CopyObjectRequest.class));

        // Tạo bài hợp lệ để kiểm tra các nhánh B08
        ListingDetailResponse created = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.GOOD,
                "Sony", WarrantyType.MANUFACTURER, futureDate, "Dây sạc zin", true, "Xước nhẹ mặt lưng", true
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

        // B08 từ chối 2 trường đã gỡ bỏ hasOriginalBox / hasReceipt -> 400 VALIDATION_ERROR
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
    void allowNegotiationFalseRejectsDifferentOfferAndAllowsExactListedPriceInC01() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "Seller " + tag, "neg_s_" + tag + "@test.local", uniquePhone("094"));
        Long buyerId = insertUser("USER", "Buyer " + tag, "neg_b_" + tag + "@test.local", uniquePhone("095"));
        Long categoryId = insertCategory("Cat " + tag);
        String uploadToken = uploadListingPng(sellerId);

        ListingDetailResponse fixedPriceListing = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, ItemCondition.USED, ConditionGrade.LIKE_NEW,
                "Samsung", WarrantyType.NONE, null, null, false, null, false
        ));

        // Trả giá thấp hơn giá niêm yết -> 422 NEGOTIATION_NOT_ALLOWED
        BusinessException lowerEx = assertThrows(BusinessException.class, () -> purchaseRequestService.create(
                buyerId,
                new CreatePurchaseRequestRequest(
                        fixedPriceListing.id(),
                        900_000L,
                        PaymentMethod.COD,
                        null,
                        "Nguyễn Văn Mua",
                        "0912345678",
                        "123 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        ));
        assertEquals(ErrorCode.NEGOTIATION_NOT_ALLOWED, lowerEx.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, lowerEx.getErrorCode().getHttpStatus());

        // Mua đúng giá niêm yết 1.000.000 -> thành công
        PurchaseRequestResponse accepted = purchaseRequestService.create(
                buyerId,
                new CreatePurchaseRequestRequest(
                        fixedPriceListing.id(),
                        1_000_000L,
                        PaymentMethod.COD,
                        null,
                        "Nguyễn Văn Mua",
                        "0912345678",
                        "123 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        );
        assertNotNull(accepted.id());
        assertEquals(1_000_000L, accepted.offeredPrice());
    }

    @Test
    void b03SellerReputationAndC03C04BuyerReputationAndFeeEstimatesMatchAndHidePhoneVerified() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertUser("USER", "Seller " + tag, "rep_s_" + tag + "@test.local", uniquePhone("096"));
        Long buyer1Id = insertUser("USER", "Buyer1 " + tag, "rep_b1_" + tag + "@test.local", uniquePhone("097"));
        Long buyer2Id = insertUser("USER", "Buyer2 " + tag, "rep_b2_" + tag + "@test.local", uniquePhone("098"));
        Long otherUserId = insertUser("USER", "Other " + tag, "rep_o_" + tag + "@test.local", uniquePhone("099"));
        Long categoryId = insertCategory("Cat " + tag);

        // Tạo lịch sử đơn cho seller: 2 COMPLETED+SETTLED, 1 COMPLETED+HELD (chưa quyết toán - không cộng uy tín),
        // 1 RETURNED, 1 SELLER_CANCEL_BEFORE_PICKUP -> 2/4 = 50.0%
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "COMPLETED", "HELD", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "RETURNED", "REFUNDED", null);
        insertHistoricalOrder(categoryId, sellerId, otherUserId, "CANCELED", "NO_COLLECTION", "SELLER_CANCEL_BEFORE_PICKUP");

        // Tạo lịch sử đơn cho buyer1: 3 COMPLETED+SETTLED, 1 COMPLETED+HELD (chưa quyết toán - không cộng uy tín),
        // 1 DELIVERY_FAILED -> 3/4 = 75.0%; buyer2 có 0 đơn
        insertHistoricalOrder(categoryId, otherUserId, buyer1Id, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, otherUserId, buyer1Id, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, otherUserId, buyer1Id, "COMPLETED", "SETTLED", null);
        insertHistoricalOrder(categoryId, otherUserId, buyer1Id, "COMPLETED", "HELD", null);
        insertHistoricalOrder(categoryId, otherUserId, buyer1Id, "CANCELED", "NO_COLLECTION", "DELIVERY_FAILED");

        // Tạo bài đăng mới cho seller (niêm yết 2.500.000 để cả đề xuất 1.000.000 COD và 2.000.000 ONLINE đều <= giá niêm yết và ở trạng thái PENDING)
        String uploadToken = uploadListingPng(sellerId);
        ListingDetailResponse listing = listingService.create(sellerId, buildCreateReq(
                categoryId, uploadToken, 2_500_000L, ItemCondition.USED, ConditionGrade.GOOD,
                "Dell", WarrantyType.NONE, null, null, false, null, true
        ));

        ListingDetailResponse publicDetail = listingService.getDetail(String.valueOf(listing.id()), buyer1Id);
        assertNull(publicDetail.pickupAddressLine());
        assertNull(publicDetail.myPendingPurchaseRequestId());
        assertNotNull(listing.pickupAddressLine());
        assertNotNull(publicDetail.seller().joinedAt());
        assertNotNull(publicDetail.seller().reputation());
        assertEquals(2L, publicDetail.seller().reputation().completedSalesCount());
        assertEquals(1L, publicDetail.seller().reputation().returnedSalesCount());
        assertEquals(1L, publicDetail.seller().reputation().sellerFaultCanceledCount());
        assertEquals(new BigDecimal("50.0"), publicDetail.seller().reputation().fulfillmentRate());

        JsonNode b03Json = jsonMapper.readTree(jsonMapper.writeValueAsString(publicDetail));
        assertFalse(b03Json.get("seller").has("phoneVerified"));

        // Tạo 2 yêu cầu mua (buyer1 trả 1.000.000, buyer2 trả 2.000.000)
        PurchaseRequestResponse pr1Created = purchaseRequestService.create(
                buyer1Id,
                new CreatePurchaseRequestRequest(
                        listing.id(), 1_000_000L, PaymentMethod.COD, null,
                        "Buyer 1", "0912345678", "10 Lê Lợi", "Thành phố Hồ Chí Minh", "Phường Bến Thành"
                )
        );
        // Sau khi buyer1 gửi yêu cầu mua, B03 trả về myPendingPurchaseRequestId đúng bằng pr1Created.id()
        ListingDetailResponse detailAfterPr1 = listingService.getDetail(String.valueOf(listing.id()), buyer1Id);
        assertEquals(pr1Created.id(), detailAfterPr1.myPendingPurchaseRequestId());
        assertNull(detailAfterPr1.pickupAddressLine());
        PurchaseRequestResponse pr2Created = purchaseRequestService.create(
                buyer2Id,
                new CreatePurchaseRequestRequest(
                        listing.id(), 2_000_000L, PaymentMethod.ONLINE, null,
                        "Buyer 2", "0912345679", "20 Lê Lợi", "Thành phố Hồ Chí Minh", "Phường Bến Thành"
                )
        );
        assertNull(pr1Created.buyerReputation());
        assertNull(pr1Created.estimatedPlatformFeeAmount());
        assertNull(pr1Created.estimatedSellerPayoutAmount());

        // C03: danh sách yêu cầu mua nhận được phía seller
        ReceivedPurchaseRequestPage receivedPage = purchaseRequestService.getReceivedRequests(sellerId, "PENDING", 0, 10);
        assertEquals(2, receivedPage.items().size());

        ReceivedPurchaseRequestItem item1 = receivedPage.items().stream()
                .filter(i -> i.id().equals(pr1Created.id())).findFirst().orElseThrow();
        PlatformFeeService.PlatformFeeBreakdown fee1 = platformFeeService.calculate(1_000_000L);
        assertEquals(3L, item1.buyerReputation().completedPurchasesCount());
        assertEquals(1L, item1.buyerReputation().deliveryFailedCount());
        assertEquals(1L, item1.buyerReputation().buyerFaultCanceledCount());
        assertEquals(new BigDecimal("75.0"), item1.buyerReputation().receiveRate());
        assertEquals(fee1.feeAmount(), item1.estimatedPlatformFeeAmount());
        assertEquals(fee1.sellerPayoutAmount(), item1.estimatedSellerPayoutAmount());

        ReceivedPurchaseRequestItem item2 = receivedPage.items().stream()
                .filter(i -> i.id().equals(pr2Created.id())).findFirst().orElseThrow();
        PlatformFeeService.PlatformFeeBreakdown fee2 = platformFeeService.calculate(2_000_000L);
        assertEquals(0L, item2.buyerReputation().completedPurchasesCount());
        assertNull(item2.buyerReputation().receiveRate());
        assertEquals(fee2.feeAmount(), item2.estimatedPlatformFeeAmount());
        assertEquals(fee2.sellerPayoutAmount(), item2.estimatedSellerPayoutAmount());

        JsonNode c03Json = jsonMapper.readTree(jsonMapper.writeValueAsString(item1));
        assertFalse(c03Json.has("phoneVerified"));
        assertFalse(c03Json.get("buyer").has("phoneVerified"));

        // C04: góc nhìn seller trả đủ uy tín & dự tính phí sàn
        PurchaseRequestResponse sellerC04 = purchaseRequestService.getDetail(sellerId, String.valueOf(pr1Created.id()));
        assertNotNull(sellerC04.buyerReputation());
        assertEquals(3L, sellerC04.buyerReputation().completedPurchasesCount());
        assertEquals(new BigDecimal("75.0"), sellerC04.buyerReputation().receiveRate());
        assertEquals(fee1.feeAmount(), sellerC04.estimatedPlatformFeeAmount());
        assertEquals(fee1.sellerPayoutAmount(), sellerC04.estimatedSellerPayoutAmount());

        // C04: góc nhìn buyer KHÔNG lộ buyerReputation / estimatedPlatformFeeAmount / estimatedSellerPayoutAmount
        PurchaseRequestResponse buyerC04 = purchaseRequestService.getDetail(buyer1Id, String.valueOf(pr1Created.id()));
        assertNull(buyerC04.buyerReputation());
        assertNull(buyerC04.estimatedPlatformFeeAmount());
        assertNull(buyerC04.estimatedSellerPayoutAmount());

        JsonNode buyerC04Json = jsonMapper.readTree(jsonMapper.writeValueAsString(buyerC04));
        assertFalse(buyerC04Json.has("buyerReputation"));
        assertFalse(buyerC04Json.has("estimatedPlatformFeeAmount"));
        assertFalse(buyerC04Json.has("estimatedSellerPayoutAmount"));
        assertFalse(buyerC04Json.has("phoneVerified"));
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
            String knownDefects,
            boolean allowNegotiation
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
                knownDefects,
                allowNegotiation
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
            String knownDefects,
            boolean allowNegotiation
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
                allowNegotiation,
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

        boolean isCompleted = "COMPLETED".equals(status);
        boolean isReturned = "RETURNED".equals(status);
        boolean isCanceled = "CANCELED".equals(status);

        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cancel_code, canceled_at, cod_collected_at, cod_settled_at, cod_refunded_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 1000000, 25000, 5.00, 50000, 950000, 'Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', ?, ?, 1025000, ?, ?, ?, ?, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')"
            );
            ps.setLong(1, prId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setString(5, status);
            ps.setString(6, codStatus);
            setTs(ps, 7, isCompleted || isReturned ? base.plusHours(1) : null);
            setTs(ps, 8, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 9, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 10, isCompleted ? base.plusHours(3) : null);
            if (cancelCode != null) ps.setString(11, cancelCode); else ps.setNull(11, java.sql.Types.VARCHAR);
            setTs(ps, 12, isCanceled ? base.plusHours(1) : null);
            setTs(ps, 13, isCompleted || isReturned ? base.plusHours(2) : null);
            setTs(ps, 14, "SETTLED".equals(codStatus) ? base.plusDays(4) : null);
            setTs(ps, 15, isReturned ? base.plusHours(4) : null);
            ps.setTimestamp(16, Timestamp.valueOf(base));
            ps.setTimestamp(17, Timestamp.valueOf(base));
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
