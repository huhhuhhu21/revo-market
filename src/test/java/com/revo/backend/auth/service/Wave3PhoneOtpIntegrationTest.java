package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.*;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
class Wave3PhoneOtpIntegrationTest {

    private static final Pattern OTP_EXTRACT_PATTERN = Pattern.compile("la: (\\d{6})");

    @Autowired
    private AuthService authService;

    @Autowired
    private ListingService listingService;

    @Autowired
    private PurchaseRequestService purchaseRequestService;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private byte[] validPngBytes;

    @BeforeEach
    void setUpMocks() throws Exception {
        reset(javaMailSender, s3Client, s3Presigner);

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
    @Transactional
    void a12ToA13FlowUnlocksB07C01AndPhoneLoginAndBlocksUnverifiedPhoneLogin() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String rawPassword = "Password123!";
        String passwordHash = passwordEncoder.encode(rawPassword);

        Long userId = insertUser("USER", "ACTIVE", 1, null, 0, "User " + tag, "u_" + tag + "@test.local", passwordHash);
        Long sellerId = insertUser("USER", "ACTIVE", 1, uniquePhone("091"), 1, "Seller " + tag, "s_" + tag + "@test.local", passwordHash);
        Long unverifiedPhoneUserId = insertUser("USER", "ACTIVE", 1, uniquePhone("092"), 0, "Unv " + tag, "unv_" + tag + "@test.local", passwordHash);
        String unverifiedPhone = jdbc.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, unverifiedPhoneUserId);
        Long categoryId = insertCategory("Cat " + tag);
        Long sellerListingId = insertAvailableListing(sellerId, categoryId, "Tai nghe Sony");

        // 1. User có phone trong DB nhưng phone_verified = 0 KHÔNG được đăng nhập bằng SĐT
        BusinessException unverifiedLoginEx = assertThrows(
                BusinessException.class,
                () -> authService.login(new LoginRequest(unverifiedPhone, rawPassword))
        );
        assertEquals(ErrorCode.INVALID_CREDENTIALS, unverifiedLoginEx.getErrorCode());

        // 2. Trước khi xác minh SĐT: B07 và C01 đều bị 403 CONTACT_PHONE_REQUIRED
        MockMultipartFile file = new MockMultipartFile("file", "item.png", "image/png", validPngBytes);
        MediaUploadResponse uploaded = mediaService.upload(userId, file, "LISTING_IMAGE");

        BusinessException b07Before = assertThrows(BusinessException.class, () -> listingService.create(
                userId,
                new CreateListingRequest(
                        "Loa Bluetooth",
                        "Hàng đẹp nguyên hộp",
                        categoryId,
                        BigDecimal.valueOf(800_000L),
                        ItemCondition.USED,
                        ConditionGrade.GOOD,
                        "JBL",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploaded.uploadToken(), 1))
                )
        ));
        assertEquals(ErrorCode.CONTACT_PHONE_REQUIRED, b07Before.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, b07Before.getErrorCode().getHttpStatus());

        BusinessException c01Before = assertThrows(BusinessException.class, () -> purchaseRequestService.create(
                userId,
                new CreatePurchaseRequestRequest(
                        sellerListingId,
                        950_000L,
                        PaymentMethod.COD,
                        null,
                        "Người Nhận",
                        "0912345678",
                        "100 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        ));
        assertEquals(ErrorCode.CONTACT_PHONE_REQUIRED, c01Before.getErrorCode());

        // 3. Gọi A12 gửi OTP qua MailpitSmsOtpSender
        String targetPhone = uniquePhone("093");
        SendPhoneOtpResponse sendResp = authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(targetPhone));
        assertEquals("SMS", sendResp.verification().channel());
        assertEquals(300, sendResp.verification().expiresInSeconds());
        assertEquals(60, sendResp.verification().resendAfterSeconds());
        assertEquals(targetPhone.substring(0, 2) + "******" + targetPhone.substring(targetPhone.length() - 2),
                sendResp.verification().maskedTarget());

        String otp = captureLastOtpAndAssertMailpitAddress(targetPhone);

        // Trước khi gọi A13: users.phone vẫn chưa đổi và phone_verified = 0; B07/C01 vẫn bị 403
        String phoneInDbBefore = jdbc.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, userId);
        Integer phoneVerifiedBefore = jdbc.queryForObject("SELECT phone_verified FROM users WHERE id = ?", Integer.class, userId);
        assertNull(phoneInDbBefore);
        assertEquals(0, phoneVerifiedBefore);

        assertThrows(BusinessException.class, () -> purchaseRequestService.create(
                userId,
                new CreatePurchaseRequestRequest(
                        sellerListingId,
                        950_000L,
                        PaymentMethod.COD,
                        null,
                        "Người Nhận",
                        "0912345678",
                        "100 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        ));

        // 4. Gọi A13 xác minh đúng OTP -> cập nhật phone và phoneVerified = true
        PrivateUserResponse verifiedProfile = authService.verifyPhoneOtp(
                userId,
                new VerifyPhoneOtpRequest(targetPhone, otp)
        );
        assertEquals(targetPhone, verifiedProfile.phone());
        assertTrue(verifiedProfile.phoneVerified());

        // 5. Sau khi verify: B07, C01 và đăng nhập bằng SĐT đều thành công
        ListingDetailResponse createdListing = listingService.create(
                userId,
                new CreateListingRequest(
                        "Loa Bluetooth",
                        "Hàng đẹp nguyên hộp",
                        categoryId,
                        BigDecimal.valueOf(800_000L),
                        ItemCondition.USED,
                        ConditionGrade.GOOD,
                        "JBL",
                        WarrantyType.NONE,
                        null,
                        null,
                        false,
                        null,
                        true,
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành",
                        List.of(new CreateListingRequest.ImageInput(uploaded.uploadToken(), 1))
                )
        );
        assertNotNull(createdListing.id());

        PurchaseRequestResponse createdRequest = purchaseRequestService.create(
                userId,
                new CreatePurchaseRequestRequest(
                        sellerListingId,
                        950_000L,
                        PaymentMethod.COD,
                        null,
                        "Người Nhận",
                        "0912345678",
                        "100 Lê Lợi",
                        "Thành phố Hồ Chí Minh",
                        "Phường Bến Thành"
                )
        );
        assertNotNull(createdRequest.id());

        AuthSessionResponse session = authService.login(new LoginRequest(targetPhone, rawPassword));
        assertNotNull(session.accessToken());
        assertTrue(session.user().phoneVerified());
    }

    @Test
    @Transactional
    void preventsPhoneSquattingWhenUserARequestsOtpFirstButUserBVerifiesFirst() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String hash = passwordEncoder.encode("Password123!");
        Long userAId = insertUser("USER", "ACTIVE", 1, null, 0, "UserA " + tag, "ua_" + tag + "@test.local", hash);
        Long userBId = insertUser("USER", "ACTIVE", 1, null, 0, "UserB " + tag, "ub_" + tag + "@test.local", hash);
        String contestedPhone = uniquePhone("094");

        // User A gọi A12 trước (chưa verify) -> không chiếm chỗ SĐT
        authService.sendPhoneOtp(userAId, new SendPhoneOtpRequest(contestedPhone));
        String otpA = captureLastOtpAndAssertMailpitAddress(contestedPhone);

        // User B vẫn gọi A12 và A13 thành công cho đúng SĐT đó
        authService.sendPhoneOtp(userBId, new SendPhoneOtpRequest(contestedPhone));
        String otpB = captureLastOtpAndAssertMailpitAddress(contestedPhone);

        PrivateUserResponse verifiedB = authService.verifyPhoneOtp(userBId, new VerifyPhoneOtpRequest(contestedPhone, otpB));
        assertEquals(contestedPhone, verifiedB.phone());
        assertTrue(verifiedB.phoneVerified());

        // User A thử nhập OTP sau khi B đã verify -> 409 CONTACT_ALREADY_USED
        BusinessException conflictEx = assertThrows(
                BusinessException.class,
                () -> authService.verifyPhoneOtp(userAId, new VerifyPhoneOtpRequest(contestedPhone, otpA))
        );
        assertEquals(ErrorCode.CONTACT_ALREADY_USED, conflictEx.getErrorCode());
        assertEquals("Số điện thoại đã được sử dụng.", conflictEx.getMessage());
        assertEquals(HttpStatus.CONFLICT, conflictEx.getErrorCode().getHttpStatus());
    }

    @Test
    @Transactional
    void a11RejectsPhoneFieldAndRestrictedUserCannotEditProfileOrVerifyPhone() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String hash = passwordEncoder.encode("Password123!");
        Long restrictedUserId = insertUser("USER", "RESTRICTED", 1, null, 0, "Res " + tag, "res_" + tag + "@test.local", hash);

        // A11 từ chối trường phone với 400 VALIDATION_ERROR
        BusinessException a11Ex = assertThrows(
                BusinessException.class,
                () -> authService.updateMyProfile(restrictedUserId, jsonMapper.readTree("{\"phone\":\"0912345678\"}"))
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, a11Ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, a11Ex.getErrorCode().getHttpStatus());

        // Tài khoản RESTRICTED bị chặn chỉnh sửa hồ sơ cá nhân với 403 ACCOUNT_RESTRICTED
        BusinessException restrictedEditEx = assertThrows(
                BusinessException.class,
                () -> authService.updateMyProfile(restrictedUserId, jsonMapper.readTree("{\"fullName\":\"Tên Mới\"}"))
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, restrictedEditEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, restrictedEditEx.getErrorCode().getHttpStatus());

        // Tài khoản RESTRICTED cũng bị chặn gửi/xác minh OTP SĐT
        String phone = uniquePhone("095");
        BusinessException restrictedSendEx = assertThrows(
                BusinessException.class,
                () -> authService.sendPhoneOtp(restrictedUserId, new SendPhoneOtpRequest(phone))
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, restrictedSendEx.getErrorCode());

        BusinessException restrictedVerifyEx = assertThrows(
                BusinessException.class,
                () -> authService.verifyPhoneOtp(restrictedUserId, new VerifyPhoneOtpRequest(phone, "123456"))
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, restrictedVerifyEx.getErrorCode());

        // Hồ sơ công khai của tài khoản RESTRICTED hiển thị rõ trạng thái bị hạn chế
        PublicUserProfileResponse publicProfile = authService.getPublicProfile(restrictedUserId);
        assertEquals("RESTRICTED", publicProfile.status());
        assertTrue(publicProfile.isRestricted());
    }

    /**
     * Test không gắn @Transactional ở mức method để xác minh thực tế
     * @Transactional(noRollbackFor = OtpAttemptException.class) thật sự commit failed_attempts sang MySQL.
     */
    @Test
    void enforcesAllOtpErrorCasesAndPersistsFailedAttemptsAcrossTransactions() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String hash = passwordEncoder.encode("Password123!");
        Long userId = insertUser("USER", "ACTIVE", 1, null, 0, "OtpErr " + tag, "otperr_" + tag + "@test.local", hash);

        try {
            String phone = uniquePhone("096");
            String otherPhone = uniquePhone("097");

            // 1. Gửi OTP lần 1, sau đó gửi lại trước 60s -> 429 OTP_RESEND_TOO_SOON
            authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(phone));
            String otp1 = captureLastOtpAndAssertMailpitAddress(phone);

            BusinessException resendEx = assertThrows(
                    BusinessException.class,
                    () -> authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(phone))
            );
            assertEquals(ErrorCode.OTP_RESEND_TOO_SOON, resendEx.getErrorCode());
            assertEquals(HttpStatus.TOO_MANY_REQUESTS, resendEx.getErrorCode().getHttpStatus());

            // 2. Nhập sai số so với target_otp -> 422 OTP_INVALID
            BusinessException mismatchEx = assertThrows(
                    BusinessException.class,
                    () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(otherPhone, otp1))
            );
            assertEquals(ErrorCode.OTP_INVALID, mismatchEx.getErrorCode());
            assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, mismatchEx.getErrorCode().getHttpStatus());

            // 3. Nhập sai OTP 5 lần -> 4 lần đầu 422 OTP_INVALID, lần 5 429 OTP_ATTEMPTS_EXCEEDED và persist failed_attempts
            String wrongOtp = otp1.equals("000000") ? "111111" : "000000";
            for (int attempt = 1; attempt <= 4; attempt++) {
                BusinessException wrongEx = assertThrows(
                        BusinessException.class,
                        () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, wrongOtp))
                );
                assertEquals(ErrorCode.OTP_INVALID, wrongEx.getErrorCode());
                Integer dbAttempts = jdbc.queryForObject(
                        "SELECT failed_attempts FROM otp_codes WHERE user_id = ? AND purpose = 'PHONE_VERIFY' ORDER BY id DESC LIMIT 1",
                        Integer.class,
                        userId
                );
                assertEquals(attempt, dbAttempts);
            }

            BusinessException fifthEx = assertThrows(
                    BusinessException.class,
                    () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, wrongOtp))
            );
            assertEquals(ErrorCode.OTP_ATTEMPTS_EXCEEDED, fifthEx.getErrorCode());
            assertEquals(HttpStatus.TOO_MANY_REQUESTS, fifthEx.getErrorCode().getHttpStatus());

            Integer dbAttemptsAfterFive = jdbc.queryForObject(
                    "SELECT failed_attempts FROM otp_codes WHERE user_id = ? AND purpose = 'PHONE_VERIFY' ORDER BY id DESC LIMIT 1",
                    Integer.class,
                    userId
            );
            assertEquals(5, dbAttemptsAfterFive);

            // Lần 6 nhập đúng OTP vẫn bị 429 OTP_ATTEMPTS_EXCEEDED
            BusinessException sixthEx = assertThrows(
                    BusinessException.class,
                    () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, otp1))
            );
            assertEquals(ErrorCode.OTP_ATTEMPTS_EXCEEDED, sixthEx.getErrorCode());

            // 4. OTP hết hạn -> 422 OTP_EXPIRED
            backdateLatestOtpLastSent(userId, 65);
            authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(phone));
            String otp2 = captureLastOtpAndAssertMailpitAddress(phone);
            jdbc.update(
                    "UPDATE otp_codes SET expires_at = ? WHERE user_id = ? AND purpose = 'PHONE_VERIFY' ORDER BY id DESC LIMIT 1",
                    Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(5)),
                    userId
            );

            BusinessException expiredEx = assertThrows(
                    BusinessException.class,
                    () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, otp2))
            );
            assertEquals(ErrorCode.OTP_EXPIRED, expiredEx.getErrorCode());
            assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, expiredEx.getErrorCode().getHttpStatus());

            // 5. Gửi lại sau 60s -> verify thành công -> dùng lại OTP cũ trả 422 OTP_ALREADY_USED
            //    và gửi lại A12 cho đúng số đã verify trả 409 PHONE_ALREADY_VERIFIED
            backdateLatestOtpLastSent(userId, 65);
            authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(phone));
            String otp3 = captureLastOtpAndAssertMailpitAddress(phone);

            PrivateUserResponse verified = authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, otp3));
            assertTrue(verified.phoneVerified());
            assertEquals(phone, verified.phone());

            BusinessException usedEx = assertThrows(
                    BusinessException.class,
                    () -> authService.verifyPhoneOtp(userId, new VerifyPhoneOtpRequest(phone, otp3))
            );
            assertEquals(ErrorCode.OTP_ALREADY_USED, usedEx.getErrorCode());

            BusinessException alreadyVerifiedEx = assertThrows(
                    BusinessException.class,
                    () -> authService.sendPhoneOtp(userId, new SendPhoneOtpRequest(phone))
            );
            assertEquals(ErrorCode.PHONE_ALREADY_VERIFIED, alreadyVerifiedEx.getErrorCode());
            assertEquals(HttpStatus.CONFLICT, alreadyVerifiedEx.getErrorCode().getHttpStatus());
        } finally {
            jdbc.update("DELETE FROM otp_codes WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM users WHERE id = ?", userId);
        }
    }

    private void backdateLatestOtpLastSent(Long userId, int secondsAgo) {
        jdbc.update(
                "UPDATE otp_codes SET last_sent_at = ? WHERE user_id = ? AND purpose = 'PHONE_VERIFY' ORDER BY id DESC LIMIT 1",
                Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(secondsAgo)),
                userId
        );
    }

    private String captureLastOtpAndAssertMailpitAddress(String expectedPhone) {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, atLeastOnce()).send(captor.capture());
        List<SimpleMailMessage> all = captor.getAllValues();
        SimpleMailMessage latest = all.get(all.size() - 1);

        assertArrayEquals(new String[]{"sms." + expectedPhone.replace("+", "") + "@revo.local"}, latest.getTo());
        assertEquals("Revo SMS - Xac minh so dien thoai " + expectedPhone, latest.getSubject());
        assertNotNull(latest.getText());

        Matcher matcher = OTP_EXTRACT_PATTERN.matcher(latest.getText());
        assertTrue(matcher.find(), "Expected 6-digit OTP in Mailpit SMS body: " + latest.getText());
        return matcher.group(1);
    }

    private static String uniquePhone(String prefix3) {
        int random7 = Math.abs(UUID.randomUUID().hashCode()) % 10_000_000;
        return prefix3 + String.format("%07d", random7);
    }

    private Long insertUser(
            String role,
            String status,
            int emailVerified,
            String phone,
            int phoneVerified,
            String fullName,
            String email,
            String passwordHash
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, " +
                            "address_line, province, ward, login_failed_at) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, '100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            if (phone != null) {
                ps.setString(4, phone);
            } else {
                ps.setNull(4, java.sql.Types.VARCHAR);
            }
            ps.setString(5, passwordHash);
            ps.setString(6, status);
            ps.setInt(7, emailVerified);
            ps.setInt(8, phoneVerified);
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
                            "VALUES (?, ?, ?, 'Mô tả sạch', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'AVAILABLE')",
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
