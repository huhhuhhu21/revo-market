package com.revo.backend.media.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.media.dto.MediaUploadResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import software.amazon.awssdk.awscore.AwsRequestOverrideConfiguration;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Iterator;
import java.util.UUID;


@Service
public class MediaService {

    private static final long MAX_BYTES = 3L * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000L;
    private static final long TOKEN_TTL_SECONDS = 7200;
    private static final long DEFAULT_MAX_VIDEO_BYTES = 31_457_280L;
    private static final long DEFAULT_MAX_VIDEO_DURATION_SECONDS = 30L;
    private static final Duration IMAGE_PRESIGN_TTL = Duration.ofMinutes(15);
    private static final Duration VIDEO_PRESIGN_TTL = Duration.ofMinutes(30);
    private static final int VIDEO_COPY_BUFFER_BYTES = 8192;

    private static final String VIDEO_EXT_PATTERN = "(mp4|mov|webm)";
    private static final String LISTING_VIDEO_STAGING_REGEX =
            "staging/listings/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;
    private static final String LISTING_VIDEO_DEST_REGEX =
            "listings/[0-9]+/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;
    private static final String RETURN_VIDEO_STAGING_REGEX =
            "staging/returns/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;
    private static final String RETURN_VIDEO_DEST_REGEX =
            "returns/[0-9]+/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;
    private static final String REPORT_VIDEO_STAGING_REGEX =
            "staging/reports/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;
    private static final String REPORT_VIDEO_DEST_REGEX =
            "reports/[0-9]+/videos/[a-f0-9]{32}\\." + VIDEO_EXT_PATTERN;

    private final UserRepository userRepository;
    private final S3Client s3Client;
    private final String r2Bucket;
    private final byte[] ticketKey;
    private final S3Presigner s3Presigner;
    private final long maxVideoBytes;
    private final long maxVideoDurationSeconds;

    private static final Logger log =
            LoggerFactory.getLogger(MediaService.class);

    public record ListingTicket(
            String sourceKey,
            String destinationKey
    ) {}

    public record AiImage(
            String mimeType,
            byte[] content
    ) {}

    private record VerifiedTicketPayload(
            String sourceKey,
            long expiresAt
    ) {}

    public MediaService(
            UserRepository userRepository,
            S3Client s3Client,
            String r2Bucket,
            String secretBase64,
            S3Presigner s3Presigner
    ) {
        this(
                userRepository,
                s3Client,
                r2Bucket,
                secretBase64,
                s3Presigner,
                DEFAULT_MAX_VIDEO_BYTES,
                DEFAULT_MAX_VIDEO_DURATION_SECONDS
        );
    }

    @Autowired
    public MediaService(
            UserRepository userRepository,
            S3Client s3Client,
            @Value("${app.r2.bucket}") String r2Bucket,
            @Value("${app.media.ticket-secret-base64}") String secretBase64,
            S3Presigner s3Presigner,
            @Value("${app.media.video.max-bytes:31457280}") long maxVideoBytes,
            @Value("${app.media.video.max-duration-seconds:30}") long maxVideoDurationSeconds
    ) {
        this.userRepository = userRepository;
        this.s3Client = s3Client;
        this.r2Bucket = r2Bucket;
        this.s3Presigner = s3Presigner;
        if (maxVideoBytes <= 0) {
            throw new IllegalStateException("app.media.video.max-bytes phải lớn hơn 0.");
        }
        if (maxVideoDurationSeconds <= 0) {
            throw new IllegalStateException("app.media.video.max-duration-seconds phải lớn hơn 0.");
        }
        this.maxVideoBytes = maxVideoBytes;
        this.maxVideoDurationSeconds = maxVideoDurationSeconds;

        try {
            this.ticketKey = Base64.getDecoder()
                    .decode(secretBase64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "MEDIA_TICKET_SECRET_BASE64 không hợp lệ."
            );
        }

        if (ticketKey.length < 32) {
            throw new IllegalStateException(
                    "Media ticket secret phải có ít nhất 32 bytes."
            );
        }
    }

    public MediaUploadResponse upload(
            Long userId, MultipartFile file
    ) {
        return upload(userId, file, "LISTING_IMAGE");
    }

    public MediaUploadResponse upload(
            Long userId, MultipartFile file, String purpose
    ) {

        boolean isListingImage = "LISTING_IMAGE".equals(purpose);
        boolean isReturnEvidence = "RETURN_EVIDENCE".equals(purpose);
        boolean isReportEvidence = "REPORT_EVIDENCE".equals(purpose);
        boolean isChatMessage = "CHAT_MESSAGE".equals(purpose);
        if (!isListingImage && !isReturnEvidence
                && !isReportEvidence && !isChatMessage) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Mục đích tải ảnh (purpose) không hợp lệ."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }
        // USER bị RESTRICTED vẫn được upload REPORT_EVIDENCE (khiếu nại đơn) và RETURN_EVIDENCE
        // (yêu cầu trả hàng cho đơn hợp lệ), nhưng không được upload LISTING_IMAGE hay CHAT_MESSAGE.
        if (user.getStatus() != User.Status.ACTIVE && !isReportEvidence && !isReturnEvidence) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // 2. Kiểm tra file.
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }

        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
        }

        byte[] content;

        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }

        if (content.length == 0) {
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }

        if (content.length > MAX_BYTES) {
            throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
        }

        // Dùng chung bộ kiểm tra chữ ký file và giải mã JPEG/PNG/WebP.
        ImageFormatInspector.Result inspected =
                ImageFormatInspector.inspect(content);

        String extension = "." + inspected.extension();
        String mimeType = inspected.mimeType();

        // 3. Sinh tên file ngẫu nhiên.

        String stagingPrefix;
        if (isReturnEvidence) {
            stagingPrefix = "staging/returns/";
        } else if (isReportEvidence) {
            stagingPrefix = "staging/reports/";
        } else if (isChatMessage) {
            stagingPrefix = "staging/chat/";
        } else {
            stagingPrefix = "staging/listings/";
        }

        String objectKey = stagingPrefix
                + UUID.randomUUID().toString().replace("-", "")
                + extension;



        // 4. Ghi file vào storage tạm.
        try {
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(r2Bucket)
                    .key(objectKey)
                    .contentType(mimeType)
                    .cacheControl("private, no-store")
                    .build();

            s3Client.putObject(
                    putRequest,
                    RequestBody.fromBytes(content)
            );

        } catch (SdkException ex) {
            log.error("R2 putObject failed for staging key {}", objectKey, ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );
        }

        // 5. Tạo uploadToken có chữ ký.
        Instant expiresAt = Instant.now()
                .plusSeconds(TOKEN_TTL_SECONDS);

        String uploadToken = signUploadTicket(
                userId,
                objectKey,
                expiresAt,
                purpose
        );

        // 6. Ký URL xem trước ngắn hạn (15 phút) cho ảnh staging vừa upload (B06 previewUrl).
        String previewUrl = presignStagingPreviewUrl(objectKey, IMAGE_PRESIGN_TTL);

        return new MediaUploadResponse(
                uploadToken,
                previewUrl,
                mimeType,
                content.length,
                OffsetDateTime.ofInstant(
                        expiresAt,
                        ZoneOffset.UTC
                )
        );
    }

    /**
     * Tải video lên thư mục staging trên R2 (tối đa {@code maxVideoBytes}, thời lượng {@code < maxVideoDurationSeconds}).
     * Chỉ hỗ trợ 3 mục đích: LISTING_VIDEO, RETURN_EVIDENCE_VIDEO, REPORT_EVIDENCE_VIDEO (Chat không cho gửi video).
     */
    public MediaUploadResponse uploadVideo(
            Long userId,
            MultipartFile file,
            String purpose
    ) {
        boolean isListingVideo = "LISTING_VIDEO".equals(purpose);
        boolean isReturnEvidenceVideo = "RETURN_EVIDENCE_VIDEO".equals(purpose);
        boolean isReportEvidenceVideo = "REPORT_EVIDENCE_VIDEO".equals(purpose);
        if (!isListingVideo && !isReturnEvidenceVideo && !isReportEvidenceVideo) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Mục đích tải video (purpose) không hợp lệ."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }
        // USER bị RESTRICTED vẫn được upload RETURN_EVIDENCE_VIDEO và REPORT_EVIDENCE_VIDEO,
        // nhưng bị chặn upload LISTING_VIDEO.
        if (user.getStatus() != User.Status.ACTIVE
                && !isReturnEvidenceVideo
                && !isReportEvidenceVideo) {
            throw new BusinessException(ErrorCode.ACCOUNT_RESTRICTED);
        }

        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_VIDEO);
        }
        if (file.getSize() > maxVideoBytes) {
            throw new BusinessException(ErrorCode.VIDEO_TOO_LARGE);
        }

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("revo-video-", ".tmp");
            long totalBytes = streamToTempFileWithLimit(file, tempFile, maxVideoBytes);
            if (totalBytes <= 0) {
                throw new BusinessException(ErrorCode.INVALID_VIDEO);
            }

            // Kiểm tra chữ ký định dạng (MP4/MOV/WebM) và thời lượng < 30 giây bằng Java thuần.
            VideoFormatInspector.Result inspected =
                    VideoFormatInspector.inspect(tempFile, maxVideoDurationSeconds);

            String stagingPrefix;
            if (isReturnEvidenceVideo) {
                stagingPrefix = "staging/returns/videos/";
            } else if (isReportEvidenceVideo) {
                stagingPrefix = "staging/reports/videos/";
            } else {
                stagingPrefix = "staging/listings/videos/";
            }

            String objectKey = stagingPrefix
                    + UUID.randomUUID().toString().replace("-", "")
                    + "." + inspected.extension();

            try {
                PutObjectRequest putRequest = PutObjectRequest.builder()
                        .bucket(r2Bucket)
                        .key(objectKey)
                        .contentType(inspected.mimeType())
                        .cacheControl("private, no-store")
                        .overrideConfiguration(videoRequestOverride())
                        .build();

                s3Client.putObject(
                        putRequest,
                        RequestBody.fromFile(tempFile)
                );
            } catch (SdkException ex) {
                log.error("R2 putObject failed for staging video key {}", objectKey, ex);
                throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
            }

            Instant expiresAt = Instant.now().plusSeconds(TOKEN_TTL_SECONDS);
            String uploadToken = signUploadTicket(userId, objectKey, expiresAt, purpose);
            String previewUrl = presignStagingPreviewUrl(objectKey, VIDEO_PRESIGN_TTL);

            return new MediaUploadResponse(
                    uploadToken,
                    previewUrl,
                    inspected.mimeType(),
                    totalBytes,
                    OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)
            );
        } catch (IOException ex) {
            log.warn("Failed to read uploaded video stream for user {}", userId, ex);
            throw new BusinessException(ErrorCode.INVALID_VIDEO);
        } finally {
            deleteTempFileQuietly(tempFile);
        }
    }

    private static long streamToTempFileWithLimit(
            MultipartFile file,
            Path tempFile,
            long maxBytes
    ) throws IOException {
        long total = 0;
        byte[] buffer = new byte[VIDEO_COPY_BUFFER_BYTES];
        try (InputStream in = file.getInputStream();
             OutputStream out = Files.newOutputStream(tempFile)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new BusinessException(ErrorCode.VIDEO_TOO_LARGE);
                }
                out.write(buffer, 0, read);
            }
        }
        return total;
    }

    private static void deleteTempFileQuietly(Path tempFile) {
        if (tempFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ex) {
            log.warn("Could not delete temporary video file {}", tempFile, ex);
        }
    }

    private static AwsRequestOverrideConfiguration videoRequestOverride() {
        return AwsRequestOverrideConfiguration.builder()
                .apiCallAttemptTimeout(Duration.ofSeconds(30))
                .apiCallTimeout(Duration.ofSeconds(60))
                .build();
    }

    private String presignStagingPreviewUrl(String stagingKey, Duration ttl) {
        try {
            return presignObjectUrl(stagingKey, ttl);
        } catch (SdkException ex) {
            log.error("R2 presign preview failed for staging key {}", stagingKey, ex);
            return null;
        }
    }

    private String presignObjectUrl(String objectKey, Duration ttl) {
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .getObjectRequest(
                        GetObjectRequest.builder()
                                .bucket(r2Bucket)
                                .key(objectKey)
                                .build()
                )
                .build();
        return s3Presigner.presignGetObject(presignRequest).url().toString();
    }

    private VerifiedTicketPayload verifyTicketPayload(
            String token,
            Long userId,
            String expectedPurpose,
            String sourceKeyRegex,
            ErrorCode invalidError
    ) {
        if (token == null || token.isBlank() || userId == null) {
            throw new BusinessException(invalidError);
        }

        String[] segments = token.split("\\.", -1);
        if (segments.length != 2) {
            throw new BusinessException(invalidError);
        }

        try {
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] payloadBytes = decoder.decode(segments[0]);
            byte[] providedSignature = decoder.decode(segments[1]);

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(ticketKey, "HmacSHA256"));
            byte[] expectedSignature = mac.doFinal(payloadBytes);

            if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
                throw new BusinessException(invalidError);
            }

            String[] parts = new String(payloadBytes, StandardCharsets.UTF_8)
                    .split("\\|", -1);
            if (parts.length != 5
                    || !"v1".equals(parts[0])
                    || !userId.toString().equals(parts[1])
                    || !expectedPurpose.equals(parts[2])) {
                throw new BusinessException(invalidError);
            }

            String sourceKey = parts[3];
            if (!sourceKey.matches(sourceKeyRegex)) {
                throw new BusinessException(invalidError);
            }

            long expiresAt = Long.parseLong(parts[4]);
            return new VerifiedTicketPayload(sourceKey, expiresAt);
        } catch (BusinessException ex) {
            throw ex;
        } catch (IllegalArgumentException | GeneralSecurityException ex) {
            throw new BusinessException(invalidError);
        }
    }

    private void verifyStagingVideoOnR2(String sourceKey, ErrorCode invalidError) {
        try {
            HeadObjectResponse head = s3Client.headObject(
                    HeadObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(sourceKey)
                            .build()
            );
            Long bytes = head.contentLength();
            String mime = head.contentType();
            if (bytes == null
                    || bytes <= 0
                    || bytes > maxVideoBytes
                    || !isAllowedVideoMimeType(mime)) {
                throw new BusinessException(invalidError);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(invalidError);
            }
            log.error("R2 headObject failed while validating staging video {}", sourceKey, ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (SdkException ex) {
            log.error("R2 SDK error while validating staging video {}", sourceKey, ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        }
    }

    private static boolean isAllowedVideoMimeType(String mime) {
        return "video/mp4".equals(mime)
                || "video/quicktime".equals(mime)
                || "video/webm".equals(mime);
    }

    private String signUploadTicket(
            Long userId,
            String objectKey,
            Instant expiresAt,
            String purpose
    ) {

        String payload = String.join(
                "|",
                "v1",
                userId.toString(),
                purpose,
                objectKey,
                Long.toString(expiresAt.getEpochSecond())
        );

        byte[] payloadBytes =
                payload.getBytes(StandardCharsets.UTF_8);

        try {
            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    ticketKey,
                    "HmacSHA256"
            ));

            byte[] signature = mac.doFinal(payloadBytes);

            Base64.Encoder encoder =
                    Base64.getUrlEncoder().withoutPadding();

            return encoder.encodeToString(payloadBytes)
                    + "."
                    + encoder.encodeToString(signature);

        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(
                    "Không thể ký upload ticket.",
                    ex
            );
        }
    }
    public ListingTicket validateListingTicket(
            String token,
            Long userId
    ) {
        try {
            if (token == null) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            String[] segments = token.split("\\.", -1);

            if (segments.length != 2) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            Base64.Decoder decoder = Base64.getUrlDecoder();

            byte[] payloadBytes = decoder.decode(segments[0]);
            byte[] providedSignature = decoder.decode(segments[1]);

            // Tự tính lại chữ ký của payload.
            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    ticketKey,
                    "HmacSHA256"
            ));

            byte[] expectedSignature = mac.doFinal(payloadBytes);

            if (!MessageDigest.isEqual(
                    expectedSignature,
                    providedSignature
            )) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            String payload = new String(
                    payloadBytes,
                    StandardCharsets.UTF_8
            );

            String[] parts = payload.split("\\|", -1);

            if (parts.length != 5
                    || !"v1".equals(parts[0])
                    || !userId.toString().equals(parts[1])
                    || !"LISTING_IMAGE".equals(parts[2])) {

                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            long expiresAt = Long.parseLong(parts[4]);

            if (Instant.now().getEpochSecond() >= expiresAt) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_EXPIRED
                );
            }

            String sourceKey = parts[3];

            // Không cho token tham chiếu tùy ý đến object R2.
            if (!sourceKey.matches(
                    "staging/listings/[a-f0-9]{32}\\.(jpg|png|webp)"
            )) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            // Kiểm tra file tạm thực sự tồn tại trên R2.
            HeadObjectResponse head = s3Client.headObject(
                    HeadObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(sourceKey)
                            .build()
            );

            if (head.contentLength() == null
                    || head.contentLength() <= 0
                    || head.contentLength() > 3L * 1024 * 1024
                    || !(
                    "image/jpeg".equals(head.contentType())
                            || "image/png".equals(head.contentType())
                            || "image/webp".equals(head.contentType())
            )) {

                throw new BusinessException(
                        ErrorCode.INVALID_IMAGE_SET
                );
            }

            String filename = sourceKey.substring(
                    "staging/listings/".length()
            );

            String destinationKey =
                    "listings/" + userId + "/" + filename;

            return new ListingTicket(
                    sourceKey,
                    destinationKey
            );

        } catch (BusinessException ex) {
            throw ex;

        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(
                        ErrorCode.UPLOAD_TOKEN_INVALID
                );
            }

            log.error("R2 headObject failed while validating listing ticket", ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );

        } catch (SdkException ex) {
            log.error("R2 SDK error while validating listing ticket", ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );

        } catch (IllegalArgumentException
                 | GeneralSecurityException ex) {

            throw new BusinessException(
                    ErrorCode.UPLOAD_TOKEN_INVALID
            );
        }
    }


    public record ReturnEvidenceTicket(
            String sourceKey,
            String destinationKey
    ) {}


    public ReturnEvidenceTicket validateReturnEvidenceTicket(
            String token,
            Long userId,
            Long orderId,
            boolean checkStorage
    ) {
        try {
            if (token == null || token.isBlank()
                    || orderId == null || orderId <= 0) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }

            String[] segments = token.split("\\.", -1);

            if (segments.length != 2) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }

            Base64.Decoder decoder = Base64.getUrlDecoder();

            byte[] payloadBytes = decoder.decode(segments[0]);
            byte[] signature = decoder.decode(segments[1]);

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    ticketKey,
                    "HmacSHA256"
            ));

            if (!MessageDigest.isEqual(
                    mac.doFinal(payloadBytes),
                    signature
            )) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }

            String[] parts = new String(
                    payloadBytes,
                    StandardCharsets.UTF_8
            ).split("\\|", -1);

            if (parts.length != 5
                    || !"v1".equals(parts[0])
                    || !userId.toString().equals(parts[1])
                    || !"RETURN_EVIDENCE".equals(parts[2])) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }

            String sourceKey = parts[3];

            if (!sourceKey.matches(
                    "staging/returns/[a-f0-9]{32}\\.(jpg|png|webp)"
            )) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }

            long expiresAt = Long.parseLong(parts[4]);

            if (checkStorage) {
                if (Instant.now().getEpochSecond() >= expiresAt) {
                    throw new BusinessException(
                            ErrorCode.UPLOAD_TOKEN_EXPIRED
                    );
                }

                HeadObjectResponse head = s3Client.headObject(
                        HeadObjectRequest.builder()
                                .bucket(r2Bucket)
                                .key(sourceKey)
                                .build()
                );

                Long bytes = head.contentLength();
                String mime = head.contentType();

                if (bytes == null || bytes <= 0
                        || bytes > MAX_BYTES
                        || !(
                        "image/jpeg".equals(mime)
                                || "image/png".equals(mime)
                                || "image/webp".equals(mime)
                )) {
                    throw new BusinessException(
                            ErrorCode.INVALID_RETURN_EVIDENCE
                    );
                }
            }

            String filename = sourceKey.substring(
                    "staging/returns/".length()
            );

            return new ReturnEvidenceTicket(
                    sourceKey,
                    "returns/" + orderId + "/" + filename
            );

        } catch (BusinessException ex) {
            throw ex;

        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(
                        ErrorCode.INVALID_RETURN_EVIDENCE
                );
            }
            log.error("R2 headObject failed while validating return evidence ticket", ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );

        } catch (SdkException ex) {
            log.error("R2 SDK error while validating return evidence ticket", ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );

        } catch (GeneralSecurityException
                 | IllegalArgumentException ex) {
            throw new BusinessException(
                    ErrorCode.INVALID_RETURN_EVIDENCE
            );
        }
    }


    public void promoteReturnEvidence(
            ReturnEvidenceTicket ticket
    ) {
        promoteListingImage(
                new ListingTicket(
                        ticket.sourceKey(),
                        ticket.destinationKey()
                )
        );
    }

    public String presignReturnEvidenceUrl(
            String storedKey
    ) {
        if (storedKey == null
                || !storedKey.matches(
                "returns/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)"
        )) {
            throw new BusinessException(
                    ErrorCode.INVALID_RETURN_EVIDENCE
            );
        }

        GetObjectPresignRequest request =
                GetObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMinutes(15))
                        .getObjectRequest(
                                GetObjectRequest.builder()
                                        .bucket(r2Bucket)
                                        .key(storedKey)
                                        .build()
                        )
                        .build();

        return s3Presigner.presignGetObject(request)
                .url()
                .toString();
    }


    public void promoteListingImage(ListingTicket ticket) {
        ErrorCode invalidTokenError = ticket.destinationKey().startsWith("returns/")
                ? ErrorCode.INVALID_RETURN_EVIDENCE
                : ErrorCode.UPLOAD_TOKEN_INVALID;
        promoteObject(ticket.sourceKey(), ticket.destinationKey(), invalidTokenError, false);
    }

    private void promoteObject(
            String sourceKey,
            String destinationKey,
            ErrorCode invalidTokenError,
            boolean isVideo
    ) {

        if (!TransactionSynchronizationManager
                .isSynchronizationActive()) {

            throw new IllegalStateException(
                    "Thao tác lưu media cần transaction MySQL."
            );
        }

        // 1. Kiểm tra object đích chưa tồn tại trên R2 trước khi copy để chặn tái sử dụng
        //    uploadToken đồng thời và tránh rollback xóa nhầm file đã commit của giao dịch khác.
        try {
            s3Client.headObject(
                    HeadObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(destinationKey)
                            .build()
            );
            throw new BusinessException(invalidTokenError);
        } catch (S3Exception ex) {
            if (ex.statusCode() != 404) {
                log.error("R2 headObject failed for destination key {}", destinationKey, ex);
                throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
            }
        } catch (SdkException ex) {
            log.error("R2 SDK error during headObject for destination key {}", destinationKey, ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        }

        // 2. Copy sang đường dẫn chính thức trước; nếu thất bại thì không đăng ký xóa destinationKey.
        try {
            CopyObjectRequest.Builder copyBuilder = CopyObjectRequest.builder()
                    .sourceBucket(r2Bucket)
                    .sourceKey(sourceKey)
                    .destinationBucket(r2Bucket)
                    .destinationKey(destinationKey);
            if (isVideo) {
                copyBuilder.overrideConfiguration(videoRequestOverride());
            }
            s3Client.copyObject(copyBuilder.build());
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(invalidTokenError);
            }
            log.error("R2 copyObject failed from {} to {}", sourceKey, destinationKey, ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (SdkException ex) {
            log.error("R2 SDK error during copyObject from {} to {}", sourceKey, destinationKey, ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        }

        // 3. Chỉ đăng ký TransactionSynchronization sau khi copyObject thành công.
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {

                    @Override
                    public void afterCompletion(int status) {

                        String keyToDelete =
                                status == STATUS_COMMITTED
                                        ? sourceKey
                                        : destinationKey;

                        try {
                            s3Client.deleteObject(
                                    DeleteObjectRequest.builder()
                                            .bucket(r2Bucket)
                                            .key(keyToDelete)
                                            .build()
                            );

                        } catch (SdkException ex) {
                            log.error(
                                    "R2 cleanup failed for object {}",
                                    keyToDelete,
                                    ex
                            );
                        }
                    }
                }
        );
    }

    // =========================================================================
    // Video validation, promote, presign (30 phút) & cleanup cho 3 luồng nghiệp vụ
    // =========================================================================

    public ListingTicket validateListingVideoTicket(String token, Long userId) {
        VerifiedTicketPayload verified = verifyTicketPayload(
                token,
                userId,
                "LISTING_VIDEO",
                LISTING_VIDEO_STAGING_REGEX,
                ErrorCode.UPLOAD_TOKEN_INVALID
        );
        if (Instant.now().getEpochSecond() >= verified.expiresAt()) {
            throw new BusinessException(ErrorCode.UPLOAD_TOKEN_EXPIRED);
        }
        verifyStagingVideoOnR2(verified.sourceKey(), ErrorCode.UPLOAD_TOKEN_INVALID);

        String filename = verified.sourceKey().substring("staging/listings/videos/".length());
        return new ListingTicket(
                verified.sourceKey(),
                "listings/" + userId + "/videos/" + filename
        );
    }

    public void promoteListingVideo(ListingTicket ticket) {
        promoteObject(
                ticket.sourceKey(),
                ticket.destinationKey(),
                ErrorCode.UPLOAD_TOKEN_INVALID,
                true
        );
    }

    public String presignVideoUrl(String storedKey) {
        if (storedKey == null || !storedKey.matches(LISTING_VIDEO_DEST_REGEX)) {
            return null;
        }
        return presignObjectUrl(storedKey, VIDEO_PRESIGN_TTL);
    }

    /**
     * Xóa best-effort object video bài đăng trên R2 (dùng trong afterCommit khi gỡ/thay video ở B08).
     */
    public void deleteListingVideoBestEffort(String objectKey) {
        if (objectKey == null || !objectKey.matches(LISTING_VIDEO_DEST_REGEX)) {
            return;
        }
        try {
            s3Client.deleteObject(
                    DeleteObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(objectKey)
                            .build()
            );
        } catch (SdkException ex) {
            log.error("R2 best-effort deleteObject failed for listing video {}", objectKey, ex);
        }
    }

    public ReturnEvidenceTicket validateReturnEvidenceVideoTicket(
            String token,
            Long userId,
            Long orderId,
            boolean checkStorage
    ) {
        if (orderId == null || orderId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_RETURN_EVIDENCE);
        }
        VerifiedTicketPayload verified = verifyTicketPayload(
                token,
                userId,
                "RETURN_EVIDENCE_VIDEO",
                RETURN_VIDEO_STAGING_REGEX,
                ErrorCode.INVALID_RETURN_EVIDENCE
        );
        if (checkStorage) {
            if (Instant.now().getEpochSecond() >= verified.expiresAt()) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_EXPIRED);
            }
            verifyStagingVideoOnR2(verified.sourceKey(), ErrorCode.INVALID_RETURN_EVIDENCE);
        }

        String filename = verified.sourceKey().substring("staging/returns/videos/".length());
        return new ReturnEvidenceTicket(
                verified.sourceKey(),
                "returns/" + orderId + "/videos/" + filename
        );
    }

    public void promoteReturnEvidenceVideo(ReturnEvidenceTicket ticket) {
        promoteObject(
                ticket.sourceKey(),
                ticket.destinationKey(),
                ErrorCode.INVALID_RETURN_EVIDENCE,
                true
        );
    }

    public String presignReturnEvidenceVideoUrl(String storedKey) {
        if (storedKey == null || !storedKey.matches(RETURN_VIDEO_DEST_REGEX)) {
            return null;
        }
        return presignObjectUrl(storedKey, VIDEO_PRESIGN_TTL);
    }

    public ReportEvidenceTicket validateReportEvidenceVideoTicket(String token, Long userId) {
        VerifiedTicketPayload verified = verifyTicketPayload(
                token,
                userId,
                "REPORT_EVIDENCE_VIDEO",
                REPORT_VIDEO_STAGING_REGEX,
                ErrorCode.UPLOAD_TOKEN_INVALID
        );
        if (Instant.now().getEpochSecond() >= verified.expiresAt()) {
            throw new BusinessException(ErrorCode.UPLOAD_TOKEN_EXPIRED);
        }
        verifyStagingVideoOnR2(verified.sourceKey(), ErrorCode.UPLOAD_TOKEN_INVALID);

        String filename = verified.sourceKey().substring("staging/reports/videos/".length());
        return new ReportEvidenceTicket(
                verified.sourceKey(),
                "reports/" + userId + "/videos/" + filename
        );
    }

    public void promoteReportEvidenceVideo(ReportEvidenceTicket ticket) {
        promoteObject(
                ticket.sourceKey(),
                ticket.destinationKey(),
                ErrorCode.UPLOAD_TOKEN_INVALID,
                true
        );
    }

    public String presignReportEvidenceVideoUrl(String storedKey) {
        if (storedKey == null || !storedKey.matches(REPORT_VIDEO_DEST_REGEX)) {
            return null;
        }
        return presignObjectUrl(storedKey, VIDEO_PRESIGN_TTL);
    }

    public String presignImageUrl(String storedKey) {

        if (storedKey == null || storedKey.isBlank()) {
            return null;
        }

        // Giữ tương thích với dữ liệu URL ảnh cũ nếu có.
        if (storedKey.startsWith("https://")
                || storedKey.startsWith("http://")) {
            return storedKey;
        }

        // Chỉ phục vụ object ảnh sản phẩm chính thức đúng định dạng key R2.
        if (!storedKey.matches("listings/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)")) {
            return null;
        }

        GetObjectPresignRequest request =
                GetObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMinutes(15))
                        .getObjectRequest(
                                GetObjectRequest.builder()
                                        .bucket(r2Bucket)
                                        .key(storedKey)
                                        .build()
                        )
                        .build();

        return s3Presigner.presignGetObject(request)
                .url()
                .toString();
    }

    /**
     * Xóa best-effort object ảnh listings/ trên R2 (dùng trong afterCommit khi sửa/gỡ ảnh bài đăng).
     */
    public void deleteListingImageBestEffort(String objectKey) {
        if (objectKey == null
                || !objectKey.matches("listings/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)")) {
            return;
        }
        try {
            s3Client.deleteObject(
                    DeleteObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(objectKey)
                            .build()
            );
        } catch (SdkException ex) {
            log.error("R2 best-effort deleteObject failed for listing image {}", objectKey, ex);
        }
    }

    public AiImage readImageForAi(String objectKey) {

        boolean stagingKey = objectKey != null
                && objectKey.matches(
                "staging/listings/[a-f0-9]{32}\\.(jpg|png|webp)"
        );

        boolean listingKey = objectKey != null
                && objectKey.matches(
                "listings/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)"
        );

        if (!stagingKey && !listingKey) {
            throw new BusinessException(
                    ErrorCode.INVALID_AI_INPUT
            );
        }

        try {
            // Gọi trực tiếp getObjectAsBytes (bỏ headObject thừa) để giảm 1 vòng gọi R2 cho mỗi ảnh.
            ResponseBytes<GetObjectResponse> objectBytes = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(objectKey)
                            .build()
            );

            String mimeType = objectBytes.response().contentType();
            byte[] content = objectBytes.asByteArray();

            if (content.length == 0
                    || content.length > 3L * 1024 * 1024
                    || !(
                    "image/jpeg".equals(mimeType)
                            || "image/png".equals(mimeType)
                            || "image/webp".equals(mimeType)
            )) {

                throw new BusinessException(
                        ErrorCode.INVALID_AI_INPUT
                );
            }

            return new AiImage(mimeType, content);

        } catch (S3Exception ex) {

            if (ex.statusCode() == 404) {
                throw new BusinessException(
                        ErrorCode.INVALID_AI_INPUT
                );
            }

            log.error("R2 getObjectAsBytes failed for AI image {}", objectKey, ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );

        } catch (SdkException ex) {
            log.error("R2 SDK error while reading AI image {}", objectKey, ex);
            throw new BusinessException(
                    ErrorCode.MEDIA_STORAGE_UNAVAILABLE
            );
        }
    }

    public record ReportEvidenceTicket(
            String sourceKey,
            String destinationKey
    ) {}

    /**
     * Xác thực uploadToken cho ảnh bằng chứng báo cáo/khiếu nại (purpose = REPORT_EVIDENCE).
     */
    public ReportEvidenceTicket validateReportEvidenceTicket(
            String token,
            Long userId
    ) {
        try {
            if (token == null || token.isBlank()) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            String[] segments = token.split("\\.", -1);
            if (segments.length != 2) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] payloadBytes = decoder.decode(segments[0]);
            byte[] signature = decoder.decode(segments[1]);

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(ticketKey, "HmacSHA256"));
            if (!MessageDigest.isEqual(mac.doFinal(payloadBytes), signature)) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            String[] parts = new String(payloadBytes, StandardCharsets.UTF_8)
                    .split("\\|", -1);
            if (parts.length != 5
                    || !"v1".equals(parts[0])
                    || !userId.toString().equals(parts[1])
                    || !"REPORT_EVIDENCE".equals(parts[2])) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            long expiresAt = Long.parseLong(parts[4]);
            if (Instant.now().getEpochSecond() >= expiresAt) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_EXPIRED);
            }

            String sourceKey = parts[3];
            if (!sourceKey.matches("staging/reports/[a-f0-9]{32}\\.(jpg|png|webp)")) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            // Kiểm tra object tạm còn tồn tại trên R2 và đúng định dạng/dung lượng
            HeadObjectResponse head = s3Client.headObject(
                    HeadObjectRequest.builder()
                            .bucket(r2Bucket)
                            .key(sourceKey)
                            .build()
            );
            Long bytes = head.contentLength();
            String mime = head.contentType();
            if (bytes == null || bytes <= 0 || bytes > MAX_BYTES
                    || !("image/jpeg".equals(mime)
                    || "image/png".equals(mime)
                    || "image/webp".equals(mime))) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            String filename = sourceKey.substring("staging/reports/".length());
            return new ReportEvidenceTicket(
                    sourceKey,
                    "reports/" + userId + "/" + filename
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            log.error("R2 S3Exception while validating upload ticket", ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (SdkException ex) {
            log.error("R2 SdkException while validating upload ticket", ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
        }
    }

    /**
     * Đưa ảnh bằng chứng báo cáo từ staging sang thư mục chính thức trong transaction.
     */
    public void promoteReportEvidence(ReportEvidenceTicket ticket) {
        promoteListingImage(
                new ListingTicket(ticket.sourceKey(), ticket.destinationKey())
        );
    }

    /**
     * Tạo presigned URL ngắn hạn (15 phút) để người gửi hoặc ADMIN xem ảnh chứng cứ báo cáo.
     */
    public String presignReportEvidenceUrl(String storedKey) {
        if (storedKey == null
                || !storedKey.matches("reports/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)")) {
            return null;
        }
        GetObjectPresignRequest request = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(15))
                .getObjectRequest(
                        GetObjectRequest.builder()
                                .bucket(r2Bucket)
                                .key(storedKey)
                                .build()
                )
                .build();
        return s3Presigner.presignGetObject(request).url().toString();
    }

    public record ChatImageTicket(
            String sourceKey,
            String destinationKey
    ) {}

    /**
     * Xác thực uploadToken cho ảnh tin nhắn Chat (purpose = CHAT_MESSAGE).
     * Khi kiểm tra idempotency retry (checkStorage = false), không kiểm tra hết hạn
     * và không gọi R2 vì ảnh đã được promote từ lần gửi thành công trước đó.
     */
    public ChatImageTicket validateChatImageTicket(
            String token,
            Long userId,
            boolean checkStorage
    ) {
        try {
            if (token == null || token.isBlank()) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            String[] segments = token.split("\\.", -1);
            if (segments.length != 2) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] payloadBytes = decoder.decode(segments[0]);
            byte[] signature = decoder.decode(segments[1]);

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(ticketKey, "HmacSHA256"));
            if (!MessageDigest.isEqual(mac.doFinal(payloadBytes), signature)) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            String[] parts = new String(payloadBytes, StandardCharsets.UTF_8)
                    .split("\\|", -1);
            if (parts.length != 5
                    || !"v1".equals(parts[0])
                    || !userId.toString().equals(parts[1])
                    || !"CHAT_MESSAGE".equals(parts[2])) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            String sourceKey = parts[3];
            if (!sourceKey.matches("staging/chat/[a-f0-9]{32}\\.(jpg|png|webp)")) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }

            long expiresAt = Long.parseLong(parts[4]);
            if (checkStorage) {
                if (Instant.now().getEpochSecond() >= expiresAt) {
                    throw new BusinessException(ErrorCode.UPLOAD_TOKEN_EXPIRED);
                }
                HeadObjectResponse head = s3Client.headObject(
                        HeadObjectRequest.builder()
                                .bucket(r2Bucket)
                                .key(sourceKey)
                                .build()
                );
                Long bytes = head.contentLength();
                String mime = head.contentType();
                if (bytes == null || bytes <= 0 || bytes > MAX_BYTES
                        || !("image/jpeg".equals(mime)
                        || "image/png".equals(mime)
                        || "image/webp".equals(mime))) {
                    throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
                }
            }

            String filename = sourceKey.substring("staging/chat/".length());
            return new ChatImageTicket(
                    sourceKey,
                    "chat/" + userId + "/" + filename
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            log.error("R2 S3Exception while validating upload ticket", ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (SdkException ex) {
            log.error("R2 SdkException while validating upload ticket", ex);
            throw new BusinessException(ErrorCode.MEDIA_STORAGE_UNAVAILABLE);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
        }
    }

    /**
     * Đưa ảnh Chat từ staging sang thư mục chính thức trong transaction.
     */
    public void promoteChatImage(ChatImageTicket ticket) {
        promoteListingImage(
                new ListingTicket(ticket.sourceKey(), ticket.destinationKey())
        );
    }

    /**
     * Tạo presigned URL ngắn hạn (15 phút) cho ảnh riêng tư trong hội thoại.
     */
    public String presignChatImageUrl(String storedKey) {
        if (storedKey == null
                || !storedKey.matches("chat/[0-9]+/[a-f0-9]{32}\\.(jpg|png|webp)")) {
            return null;
        }
        GetObjectPresignRequest request = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(15))
                .getObjectRequest(
                        GetObjectRequest.builder()
                                .bucket(r2Bucket)
                                .key(storedKey)
                                .build()
                )
                .build();
        return s3Presigner.presignGetObject(request).url().toString();
    }

    private static final class ImageFormatInspector {

        private ImageFormatInspector() {
        }

        public record Result(
                String mimeType,
                String extension
        ) {}

        public static Result inspect(byte[] content) {

            if (content == null || content.length < 12) {
                throw invalidImage();
            }

            Result detected = detectFormat(content);

            try (ImageInputStream input =
                         new MemoryCacheImageInputStream(
                                 new ByteArrayInputStream(content)
                         )) {

                Iterator<ImageReader> readers =
                        ImageIO.getImageReaders(input);

                if (!readers.hasNext()) {
                    throw invalidImage();
                }

                ImageReader reader = readers.next();

                try {
                    reader.setInput(input, true, true);

                    String readerFormat = reader.getFormatName();

                    boolean matches = switch (detected.extension()) {
                        case "jpg" ->
                                "JPEG".equalsIgnoreCase(readerFormat);

                        case "png" ->
                                "PNG".equalsIgnoreCase(readerFormat);

                        case "webp" ->
                                "WebP".equalsIgnoreCase(readerFormat);

                        default -> false;
                    };

                    if (!matches) {
                        throw invalidImage();
                    }

                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);

                    if (width <= 0
                            || height <= 0
                            || (long) width * height > MAX_PIXELS) {
                        throw invalidImage();
                    }

                    BufferedImage image = reader.read(0);

                    if (image == null) {
                        throw invalidImage();
                    }

                    return detected;

                } finally {
                    reader.dispose();
                }

            } catch (BusinessException ex) {
                throw ex;
            } catch (IOException | RuntimeException ex) {
                throw invalidImage();
            }
        }

        private static Result detectFormat(byte[] bytes) {

            // JPEG: FF D8 FF
            if ((bytes[0] & 0xff) == 0xff
                    && (bytes[1] & 0xff) == 0xd8
                    && (bytes[2] & 0xff) == 0xff) {

                return new Result("image/jpeg", "jpg");
            }

            // PNG signature
            byte[] png = {
                    (byte) 0x89, 0x50, 0x4e, 0x47,
                    0x0d, 0x0a, 0x1a, 0x0a
            };

            boolean isPng = true;

            for (int i = 0; i < png.length; i++) {
                if (bytes[i] != png[i]) {
                    isPng = false;
                    break;
                }
            }

            if (isPng) {
                return new Result("image/png", "png");
            }

            // WebP: RIFF....WEBP
            boolean isWebp =
                    bytes[0] == 'R'
                            && bytes[1] == 'I'
                            && bytes[2] == 'F'
                            && bytes[3] == 'F'
                            && bytes[8] == 'W'
                            && bytes[9] == 'E'
                            && bytes[10] == 'B'
                            && bytes[11] == 'P';

            if (isWebp) {

                // Không nhận ảnh WebP động ở phiên bản này.
                // VP8X flags: bit 1 biểu thị animation.
                if (bytes.length > 20
                        && bytes[12] == 'V'
                        && bytes[13] == 'P'
                        && bytes[14] == '8'
                        && bytes[15] == 'X'
                        && (bytes[20] & 0x02) != 0) {
                    throw invalidImage();
                }

                return new Result("image/webp", "webp");
            }

            throw invalidImage();
        }

        private static BusinessException invalidImage() {
            return new BusinessException(ErrorCode.INVALID_IMAGE);
        }
    }
}
