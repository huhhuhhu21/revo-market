package com.revo.backend.media.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.exception.GlobalExceptionHandler;
import com.revo.backend.common.web.RequestIdFilter;
import com.revo.backend.media.dto.MediaUploadResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaServiceVideoUploadTest {

    private UserRepository userRepository;
    private S3Client s3Client;
    private S3Presigner s3Presigner;
    private MediaService mediaService;
    private byte[] validMp4Bytes;
    private byte[] validMovBytes;
    private byte[] validWebmBytes;

    @BeforeEach
    void setUp() throws Exception {
        userRepository = mock(UserRepository.class);
        s3Client = mock(S3Client.class);
        s3Presigner = mock(S3Presigner.class);

        String secretBase64 = Base64.getEncoder().encodeToString(new byte[32]);
        mediaService = new MediaService(
                userRepository,
                s3Client,
                "test-bucket",
                secretBase64,
                s3Presigner,
                31_457_280L,
                30L
        );

        validMp4Bytes = TestVideoFixtures.validMp4(12_000);
        validMovBytes = TestVideoFixtures.validMov(15_000);
        validWebmBytes = TestVideoFixtures.validWebm(20_000);

        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());

        PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
        when(presigned.url()).thenReturn(URI.create("https://r2.test/staging/preview.mp4").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presigned);
    }

    @Test
    void activeUserUploadsListingReturnAndReportVideosWith30MinPreview() {
        User activeUser = makeUser(10L, User.Role.USER, User.Status.ACTIVE, true);
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));

        MediaUploadResponse listingResp = mediaService.uploadVideo(
                10L,
                new MockMultipartFile("file", "demo.mp4", "video/mp4", validMp4Bytes),
                "LISTING_VIDEO"
        );
        assertEquals("video/mp4", listingResp.mimeType());
        assertEquals(validMp4Bytes.length, listingResp.sizeBytes());
        assertNotNull(listingResp.uploadToken());
        assertEquals("https://r2.test/staging/preview.mp4", listingResp.previewUrl());

        MediaUploadResponse returnResp = mediaService.uploadVideo(
                10L,
                new MockMultipartFile("file", "unbox.mov", "video/quicktime", validMovBytes),
                "RETURN_EVIDENCE_VIDEO"
        );
        assertEquals("video/quicktime", returnResp.mimeType());

        MediaUploadResponse reportResp = mediaService.uploadVideo(
                10L,
                new MockMultipartFile("file", "proof.webm", "video/webm", validWebmBytes),
                "REPORT_EVIDENCE_VIDEO"
        );
        assertEquals("video/webm", reportResp.mimeType());

        ArgumentCaptor<PutObjectRequest> putCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client, times(3)).putObject(putCaptor.capture(), any(RequestBody.class));
        assertTrue(putCaptor.getAllValues().get(0).key().startsWith("staging/listings/videos/"));
        assertTrue(putCaptor.getAllValues().get(1).key().startsWith("staging/returns/videos/"));
        assertTrue(putCaptor.getAllValues().get(2).key().startsWith("staging/reports/videos/"));

        ArgumentCaptor<GetObjectPresignRequest> presignCaptor = ArgumentCaptor.forClass(GetObjectPresignRequest.class);
        verify(s3Presigner, times(3)).presignGetObject(presignCaptor.capture());
        assertEquals(Duration.ofMinutes(30), presignCaptor.getAllValues().get(0).signatureDuration());
    }

    @Test
    void restrictedUserAllowedForReturnAndReportVideosButBlockedForListingVideo() {
        User restricted = makeUser(20L, User.Role.USER, User.Status.RESTRICTED, true);
        when(userRepository.findById(20L)).thenReturn(Optional.of(restricted));

        MockMultipartFile file = new MockMultipartFile("file", "proof.mp4", "video/mp4", validMp4Bytes);

        assertNotNull(mediaService.uploadVideo(20L, file, "RETURN_EVIDENCE_VIDEO").uploadToken());
        assertNotNull(mediaService.uploadVideo(20L, file, "REPORT_EVIDENCE_VIDEO").uploadToken());

        BusinessException listingEx = assertThrows(
                BusinessException.class,
                () -> mediaService.uploadVideo(20L, file, "LISTING_VIDEO")
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, listingEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, listingEx.getErrorCode().getHttpStatus());
    }

    @Test
    void rejectsChatVideoPurposeAdminAndUnverifiedUsers() {
        User active = makeUser(30L, User.Role.USER, User.Status.ACTIVE, true);
        User admin = makeUser(31L, User.Role.ADMIN, User.Status.ACTIVE, true);
        User pending = makeUser(32L, User.Role.USER, User.Status.PENDING_VERIFICATION, false);

        when(userRepository.findById(30L)).thenReturn(Optional.of(active));
        when(userRepository.findById(31L)).thenReturn(Optional.of(admin));
        when(userRepository.findById(32L)).thenReturn(Optional.of(pending));

        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", validMp4Bytes);

        // Chat không cho gửi video -> CHAT_VIDEO bị từ chối 400 VALIDATION_ERROR
        BusinessException chatEx = assertThrows(
                BusinessException.class,
                () -> mediaService.uploadVideo(30L, file, "CHAT_VIDEO")
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, chatEx.getErrorCode());

        // ADMIN -> 403 FORBIDDEN
        BusinessException adminEx = assertThrows(
                BusinessException.class,
                () -> mediaService.uploadVideo(31L, file, "LISTING_VIDEO")
        );
        assertEquals(ErrorCode.FORBIDDEN, adminEx.getErrorCode());

        // Chưa xác minh email -> 403 ACCOUNT_NOT_VERIFIED
        BusinessException unverifiedEx = assertThrows(
                BusinessException.class,
                () -> mediaService.uploadVideo(32L, file, "RETURN_EVIDENCE_VIDEO")
        );
        assertEquals(ErrorCode.ACCOUNT_NOT_VERIFIED, unverifiedEx.getErrorCode());

        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void enforcesStreamingMaxBytesAnd30SecondDurationLimit() {
        User active = makeUser(40L, User.Role.USER, User.Status.ACTIVE, true);
        when(userRepository.findById(40L)).thenReturn(Optional.of(active));

        // Cấu hình giới hạn 100 bytes để kiểm thử luồng đếm byte khi streaming (kể cả khi getSize() không báo quá cỡ)
        String secretBase64 = Base64.getEncoder().encodeToString(new byte[32]);
        MediaService tightLimitService = new MediaService(
                userRepository, s3Client, "test-bucket", secretBase64, s3Presigner, 100L, 30L
        );

        MockMultipartFile oversized = new MockMultipartFile("file", "big.mp4", "video/mp4", validMp4Bytes) {
            @Override
            public long getSize() {
                return 50L; // Giả lập Content-Length thấp hơn thực tế để xác minh bộ đếm stream vẫn chặn
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(validMp4Bytes);
            }
        };

        BusinessException tooLargeEx = assertThrows(
                BusinessException.class,
                () -> tightLimitService.uploadVideo(40L, oversized, "LISTING_VIDEO")
        );
        assertEquals(ErrorCode.VIDEO_TOO_LARGE, tooLargeEx.getErrorCode());
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, tooLargeEx.getErrorCode().getHttpStatus());

        // Video 30s -> VIDEO_TOO_LONG
        byte[] thirtySecMp4 = TestVideoFixtures.validMp4(30_000);
        BusinessException tooLongEx = assertThrows(
                BusinessException.class,
                () -> mediaService.uploadVideo(
                        40L,
                        new MockMultipartFile("file", "long.mp4", "video/mp4", thirtySecMp4),
                        "LISTING_VIDEO"
                )
        );
        assertEquals(ErrorCode.VIDEO_TOO_LONG, tooLongEx.getErrorCode());

        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void globalExceptionHandlerMapsMultipartErrorsToVideoCodesOnVideoEndpointOnly() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new MediaErrorProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestIdFilter())
                .build();

        // /api/v1/media/videos -> VIDEO_TOO_LARGE (413) & INVALID_VIDEO (400)
        mockMvc.perform(post("/api/v1/media/videos").param("mode", "max"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("VIDEO_TOO_LARGE"));

        mockMvc.perform(post("/api/v1/media/videos").param("mode", "missing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_VIDEO"));

        mockMvc.perform(post("/api/v1/media/videos").param("mode", "multipart"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_VIDEO"));

        // /api/v1/media/images -> giữ nguyên IMAGE_TOO_LARGE (413) & INVALID_IMAGE (400)
        mockMvc.perform(post("/api/v1/media/images").param("mode", "max"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("IMAGE_TOO_LARGE"));

        mockMvc.perform(post("/api/v1/media/images").param("mode", "missing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_IMAGE"));
    }

    @RestController
    static class MediaErrorProbeController {
        @PostMapping({"/api/v1/media/videos", "/api/v1/media/images"})
        public void probe(String mode) throws Exception {
            switch (mode) {
                case "max" -> throw new MaxUploadSizeExceededException(35L * 1024 * 1024);
                case "missing" -> throw new MissingServletRequestPartException("file");
                default -> throw new MultipartException("Broken multipart");
            }
        }
    }

    private static User makeUser(Long id, User.Role role, User.Status status, boolean emailVerified) {
        try {
            Constructor<User> ctor = User.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            User user = ctor.newInstance();
            ReflectionTestUtils.setField(user, "id", id);
            ReflectionTestUtils.setField(user, "role", role);
            ReflectionTestUtils.setField(user, "status", status);
            ReflectionTestUtils.setField(user, "emailVerified", emailVerified);
            ReflectionTestUtils.setField(user, "fullName", "User " + id);
            return user;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
