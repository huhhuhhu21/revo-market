package com.revo.backend.media.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.media.dto.MediaUploadResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.net.URI;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MediaServiceRestrictedUploadTest {

    private UserRepository userRepository;
    private S3Client s3Client;
    private S3Presigner s3Presigner;
    private MediaService mediaService;
    private byte[] validPngBytes;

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
                s3Presigner
        );

        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        validPngBytes = baos.toByteArray();

        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());

        PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
        when(presigned.url()).thenReturn(URI.create("https://r2.test/staging/preview.png").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presigned);
    }

    @Test
    void restrictedUserCanUploadReturnEvidenceAndReportEvidence() {
        User restrictedBuyer = makeUser(10L, User.Role.USER, User.Status.RESTRICTED, true);
        when(userRepository.findById(10L)).thenReturn(Optional.of(restrictedBuyer));

        MockMultipartFile file = new MockMultipartFile("file", "evidence.png", "image/png", validPngBytes);
        MediaUploadResponse returnResp = mediaService.upload(10L, file, "RETURN_EVIDENCE");

        assertNotNull(returnResp.uploadToken());
        assertEquals("https://r2.test/staging/preview.png", returnResp.previewUrl());
        assertEquals("image/png", returnResp.mimeType());

        ArgumentCaptor<PutObjectRequest> putCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(putCaptor.capture(), any(RequestBody.class));
        assertTrue(putCaptor.getValue().key().startsWith("staging/returns/"));

        MediaUploadResponse reportResp = mediaService.upload(10L, file, "REPORT_EVIDENCE");
        assertNotNull(reportResp.uploadToken());
    }

    @Test
    void restrictedUserIsBlockedWith403ForListingImageAndChatMessage() {
        User restrictedUser = makeUser(11L, User.Role.USER, User.Status.RESTRICTED, true);
        when(userRepository.findById(11L)).thenReturn(Optional.of(restrictedUser));

        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", validPngBytes);

        BusinessException listingEx = assertThrows(
                BusinessException.class,
                () -> mediaService.upload(11L, file, "LISTING_IMAGE")
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, listingEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, listingEx.getErrorCode().getHttpStatus());

        BusinessException chatEx = assertThrows(
                BusinessException.class,
                () -> mediaService.upload(11L, file, "CHAT_MESSAGE")
        );
        assertEquals(ErrorCode.ACCOUNT_RESTRICTED, chatEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, chatEx.getErrorCode().getHttpStatus());

        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void unverifiedUserCannotUploadReturnEvidence() {
        User pendingUser = makeUser(12L, User.Role.USER, User.Status.PENDING_VERIFICATION, false);
        when(userRepository.findById(12L)).thenReturn(Optional.of(pendingUser));

        MockMultipartFile file = new MockMultipartFile("file", "evidence.png", "image/png", validPngBytes);
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> mediaService.upload(12L, file, "RETURN_EVIDENCE")
        );
        assertEquals(ErrorCode.ACCOUNT_NOT_VERIFIED, ex.getErrorCode());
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
