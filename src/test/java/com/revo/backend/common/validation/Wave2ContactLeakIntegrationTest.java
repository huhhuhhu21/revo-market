package com.revo.backend.common.validation;

import com.revo.backend.chat.dto.SendMessageRequest;
import com.revo.backend.chat.service.ChatService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.dto.CreateListingRequest;
import com.revo.backend.listing.dto.ListingDetailResponse;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.listing.service.ListingService;
import com.revo.backend.media.dto.MediaUploadResponse;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.purchase.dto.CreatePurchaseRequestRequest;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.service.PurchaseRequestService;
import com.revo.backend.report.dto.CreateReportRequest;
import com.revo.backend.report.dto.ReportResponse;
import com.revo.backend.report.entity.ReportStatus;
import com.revo.backend.report.service.ReportService;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class Wave2ContactLeakIntegrationTest {

    @Autowired
    private ChatService chatService;

    @Autowired
    private ListingService listingService;

    @Autowired
    private PurchaseRequestService purchaseRequestService;

    @Autowired
    private ReportService reportService;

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
    void f03FailsFastWithoutConsumingImageOrClientMessageIdAndSucceedsAfterEdit() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long senderId = insertActiveUser("Sender " + tag, "sender_" + tag + "@test.local", "0901" + randomDigits6());
        Long recipientId = insertActiveUser("Recipient " + tag, "recipient_" + tag + "@test.local", "0902" + randomDigits6());

        MockMultipartFile file = new MockMultipartFile("file", "chat.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(senderId, file, "CHAT_MESSAGE");
        String clientMessageId = UUID.randomUUID().toString();

        // 1. Gửi tin nhắn chứa SĐT/zalo/địa chỉ -> bị chặn 422 fail-fast
        BusinessException ex = assertThrows(BusinessException.class, () -> chatService.sendMessage(
                senderId,
                new SendMessageRequest(
                        recipientId,
                        null,
                        clientMessageId,
                        "Nhắn zalo 0912345678 hoặc qua hẻm 123/4 Phạm Hùng nhé",
                        List.of(uploaded.uploadToken()),
                        null
                )
        ));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());

        // Không lưu tin nhắn vào DB và không tiêu thụ ảnh staging
        Integer countAfterReject = jdbc.queryForObject(
                "SELECT COUNT(*) FROM messages WHERE sender_id = ? AND client_message_id = ?",
                Integer.class,
                senderId,
                clientMessageId
        );
        assertEquals(0, countAfterReject);
        verify(s3Client, never()).copyObject(any(CopyObjectRequest.class));

        // 2. Sửa lại văn bản hợp lệ và gửi lại bằng ĐÚNG clientMessageId + imageUploadTokens cũ -> 201 thành công
        String cleanText = "Máy mới 9/10, mua ngày 15/12/2025, có chuyển khoản qua VNPay được không?";
        ChatService.SendResult sent = chatService.sendMessage(
                senderId,
                new SendMessageRequest(
                        recipientId,
                        null,
                        clientMessageId,
                        cleanText,
                        List.of(uploaded.uploadToken()),
                        null
                )
        );
        assertTrue(sent.created());
        assertEquals(cleanText, sent.body().message().textContent());
        assertEquals(1, sent.body().message().imageUrls().size());
        verify(s3Client, times(1)).copyObject(any(CopyObjectRequest.class));
    }

    @Test
    void b07AndB08BlockContactLeakInTitleOrDescriptionWithoutConsumingImages() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertActiveUser("Seller " + tag, "seller_" + tag + "@test.local", "0903" + randomDigits6());
        Long categoryId = insertCategory("Cat " + tag);

        MockMultipartFile file = new MockMultipartFile("file", "item.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(sellerId, file, "LISTING_IMAGE");

        // B07 chặn tiêu đề chứa SĐT
        BusinessException badTitleEx = assertThrows(BusinessException.class, () -> listingService.create(
                sellerId,
                new CreateListingRequest(
                        "iPhone 15 gọi 0912345678",
                        "Máy đẹp zin nguyên bản",
                        categoryId,
                        BigDecimal.valueOf(12_000_000L),
                        ItemCondition.USED,
                        ConditionGrade.LIKE_NEW,
                        "Apple",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        false,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploaded.uploadToken(), 1))
                )
        ));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, badTitleEx.getErrorCode());

        // B07 chặn mô tả chứa địa chỉ chi tiết / link ngoài
        BusinessException badDescEx = assertThrows(BusinessException.class, () -> listingService.create(
                sellerId,
                new CreateListingRequest(
                        "iPhone 15 256GB",
                        "Xem hàng ở số nhà 45 Lê Lợi hoặc fb.com/myshop",
                        categoryId,
                        BigDecimal.valueOf(12_000_000L),
                        ItemCondition.USED,
                        ConditionGrade.LIKE_NEW,
                        "Apple",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        false,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploaded.uploadToken(), 1))
                )
        ));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, badDescEx.getErrorCode());
        verify(s3Client, never()).copyObject(any(CopyObjectRequest.class));

        // B07 thành công sau khi sửa nội dung sạch, vẫn dùng lại được uploadToken cũ
        ListingDetailResponse created = listingService.create(
                sellerId,
                new CreateListingRequest(
                        "iPhone 15 256GB",
                        "Máy mới 9/10, mua ngày 15/12/2025, giá 1 triệu 2 phụ kiện",
                        categoryId,
                        BigDecimal.valueOf(12_000_000L),
                        ItemCondition.USED,
                        ConditionGrade.LIKE_NEW,
                        "Apple",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        false,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploaded.uploadToken(), 1))
                )
        );
        assertNotNull(created.id());
        verify(s3Client, times(1)).copyObject(any(CopyObjectRequest.class));

        // B08 chặn cập nhật title/description chứa thông tin liên hệ hoặc địa chỉ chi tiết
        JsonNode badPatchTitle = jsonMapper.readTree("{\"title\":\"iPhone 15 nhắn zalo nhé\"}");
        BusinessException patchTitleEx = assertThrows(BusinessException.class, () ->
                listingService.update(sellerId, String.valueOf(created.id()), badPatchTitle)
        );
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, patchTitleEx.getErrorCode());

        JsonNode badPatchDesc = jsonMapper.readTree("{\"description\":\"Qua 120 đường Nguyễn Trãi test máy\"}");
        BusinessException patchDescEx = assertThrows(BusinessException.class, () ->
                listingService.update(sellerId, String.valueOf(created.id()), badPatchDesc)
        );
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, patchDescEx.getErrorCode());

        // B08 thành công với mô tả hợp lệ
        JsonNode validPatch = jsonMapper.readTree(
                "{\"description\":\"Bản 8/256, giao đường xa nhớ bọc kỹ, phường Chánh Hưng, TP.HCM\"}"
        );
        ListingDetailResponse updated = listingService.update(sellerId, String.valueOf(created.id()), validPatch);
        assertEquals("Bản 8/256, giao đường xa nhớ bọc kỹ, phường Chánh Hưng, TP.HCM", updated.description());
    }

    @Test
    void c01BlocksContactLeakInNoteWhileAllowingOfficialDeliveryAddressAndPhone() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long sellerId = insertActiveUser("Seller " + tag, "seller_" + tag + "@test.local", "0904" + randomDigits6());
        Long buyerId = insertActiveUser("Buyer " + tag, "buyer_" + tag + "@test.local", "0905" + randomDigits6());
        Long categoryId = insertCategory("Cat " + tag);
        Long listingId = insertAvailableListing(sellerId, categoryId, "Tai nghe Sony");

        // C01 chặn note chứa zalo / SĐT
        BusinessException badNoteEx = assertThrows(BusinessException.class, () -> purchaseRequestService.create(
                buyerId,
                new CreatePurchaseRequestRequest(
                        listingId,
                        950_000L,
                        PaymentMethod.COD,
                        "Nhắn zalo 0912345678 trước khi giao",
                        "Nguyễn Văn Mua",
                        "0912345678",
                        "Số nhà 45/2/3 đường Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        ));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, badNoteEx.getErrorCode());

        // C01 cho phép deliveryAddressLine & recipientPhone chính thức khi note sạch
        PurchaseRequestResponse created = purchaseRequestService.create(
                buyerId,
                new CreatePurchaseRequestRequest(
                        listingId,
                        950_000L,
                        PaymentMethod.ONLINE,
                        "Mình thanh toán VNPay trên app rồi, giao đường xa nhớ bọc kỹ",
                        "Nguyễn Văn Mua",
                        "0912345678",
                        "Số nhà 45/2/3 đường Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        );
        assertNotNull(created.id());
        assertEquals("0912345678", created.deliveryContact().recipientPhone());
        assertEquals("Số nhà 45/2/3 đường Lê Lợi", created.deliveryContact().deliveryAddressLine());
    }

    @Test
    void e01ReportAllowsPhoneLinksAndAddressAsEvidence() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long reporterId = insertActiveUser("Reporter " + tag, "reporter_" + tag + "@test.local", "0906" + randomDigits6());
        Long badUserId = insertActiveUser("BadUser " + tag, "bad_" + tag + "@test.local", "0907" + randomDigits6());

        String evidenceText = "Người này dụ giao dịch ngoài qua zalo.me/0912345678, "
                + "đòi ck riêng stk 19034567890123 ở số nhà 45 Lê Lợi";
        ReportResponse report = reportService.createReport(
                reporterId,
                new CreateReportRequest(
                        "USER_REPORT",
                        badUserId,
                        null,
                        evidenceText,
                        List.of()
                )
        );
        assertNotNull(report.id());
        assertEquals(ReportStatus.PENDING, report.status());
        assertEquals(evidenceText, report.content());
    }

    private static String randomDigits6() {
        return String.format("%06d", Math.abs(UUID.randomUUID().hashCode()) % 1_000_000);
    }

    private Long insertActiveUser(String fullName, String email, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, " +
                            "address_line, province, ward, login_failed_at) " +
                            "VALUES ('USER', ?, ?, ?, '$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', 'ACTIVE', 1, 1, " +
                            "'100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, fullName);
            ps.setString(2, email);
            ps.setString(3, phone);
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

    private Long insertAvailableListing(Long sellerId, Long categoryId, String title) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, province, ward, status) " +
                            "VALUES (?, ?, ?, 'Mô tả sạch không chứa liên hệ', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'AVAILABLE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }
}
