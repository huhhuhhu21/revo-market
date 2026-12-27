package com.revo.backend.media.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VideoFormatInspectorTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsValidMp4MovAndWebmUnder30Seconds() throws Exception {
        // MP4 (moov ở đầu, 15 giây)
        Path mp4 = writeTemp("clip.mp4", TestVideoFixtures.validMp4(15_000));
        VideoFormatInspector.Result mp4Res = VideoFormatInspector.inspect(mp4, 30);
        assertEquals("video/mp4", mp4Res.mimeType());
        assertEquals("mp4", mp4Res.extension());
        assertEquals(15_000L, mp4Res.durationMillis());

        // MP4 (moov ở cuối sau mdat, sát ngưỡng 29.999s vẫn hợp lệ)
        Path mp4End = writeTemp("end.mp4", TestVideoFixtures.validMp4MoovAtEnd(29_999));
        VideoFormatInspector.Result mp4EndRes = VideoFormatInspector.inspect(mp4End, 30);
        assertEquals("video/mp4", mp4EndRes.mimeType());
        assertEquals(29_999L, mp4EndRes.durationMillis());

        // MP4 mvhd version 1 (64-bit duration, 12.5s)
        Path mp4V1 = writeTemp("v1.mp4", TestVideoFixtures.validMp4V1(90_000L, 1_125_000L));
        VideoFormatInspector.Result mp4V1Res = VideoFormatInspector.inspect(mp4V1, 30);
        assertEquals("video/mp4", mp4V1Res.mimeType());
        assertEquals(12_500L, mp4V1Res.durationMillis());

        // MOV major brand "qt  " (10s)
        Path mov = writeTemp("clip.mov", TestVideoFixtures.validMov(10_000));
        VideoFormatInspector.Result movRes = VideoFormatInspector.inspect(mov, 30);
        assertEquals("video/quicktime", movRes.mimeType());
        assertEquals("mov", movRes.extension());
        assertEquals(10_000L, movRes.durationMillis());

        // MOV qua compatible brand "qt  " (8s)
        Path movCompat = writeTemp("compat.mov", TestVideoFixtures.validMovViaCompatibleBrand(8_000));
        VideoFormatInspector.Result movCompatRes = VideoFormatInspector.inspect(movCompat, 30);
        assertEquals("video/quicktime", movCompatRes.mimeType());
        assertEquals("mov", movCompatRes.extension());

        // WebM float32 (20s) và float64 với TimecodeScale 500_000ns (12s)
        Path webm = writeTemp("clip.webm", TestVideoFixtures.validWebm(20_000.0));
        VideoFormatInspector.Result webmRes = VideoFormatInspector.inspect(webm, 30);
        assertEquals("video/webm", webmRes.mimeType());
        assertEquals("webm", webmRes.extension());
        assertEquals(20_000L, webmRes.durationMillis());

        Path webm64 = writeTemp("clip64.webm", TestVideoFixtures.validWebmFloat64(500_000L, 24_000.0));
        VideoFormatInspector.Result webm64Res = VideoFormatInspector.inspect(webm64, 30);
        assertEquals("video/webm", webm64Res.mimeType());
        assertEquals(12_000L, webm64Res.durationMillis());
    }

    @Test
    void rejectsVideosAtOrAbove30SecondsWithVideoTooLong() throws Exception {
        // Đúng 30.0s -> từ chối vì yêu cầu < 30s
        Path mp4Exact30 = writeTemp("30s.mp4", TestVideoFixtures.validMp4(30_000));
        assertVideoTooLong(mp4Exact30);

        Path mp4Long = writeTemp("45s.mp4", TestVideoFixtures.validMp4(45_000));
        assertVideoTooLong(mp4Long);

        Path movLong = writeTemp("31s.mov", TestVideoFixtures.validMov(31_000));
        assertVideoTooLong(movLong);

        Path webmExact30 = writeTemp("30s.webm", TestVideoFixtures.validWebm(30_000.0));
        assertVideoTooLong(webmExact30);

        Path webmLong = writeTemp("40s.webm", TestVideoFixtures.validWebm(40_000.0));
        assertVideoTooLong(webmLong);
    }

    @Test
    void rejectsEmptyFakeDisguisedOrMetadataMissingFilesWithInvalidVideo() throws Exception {
        // File rỗng & quá ngắn
        assertInvalidVideo(writeTemp("empty.mp4", new byte[0]));
        assertInvalidVideo(writeTemp("short.mp4", new byte[]{0, 0, 0, 8, 'f', 't', 'y', 'p'}));

        // Ảnh PNG đội lốt .mp4
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream pngBaos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", pngBaos);
        assertInvalidVideo(writeTemp("fake.mp4", pngBaos.toByteArray()));

        // HEIC có box ftyp nhưng brand không thuộc MP4/MOV
        assertInvalidVideo(writeTemp("photo.heic.mp4", TestVideoFixtures.buildIsoBmff("heic", "mif1", 1000L, 5000L, false, false)));

        // MP4 chỉ có ftyp, thiếu moov/mvhd -> không xác định được thời lượng -> chặn
        assertInvalidVideo(writeTemp("no-moov.mp4", TestVideoFixtures.isoBmffHeaderOnly("isom", "mp42")));

        // MP4 có mvhd duration = 0 -> chặn
        assertInvalidVideo(writeTemp("zero.mp4", TestVideoFixtures.validMp4(0)));

        // EBML DocType là matroska (MKV), không phải webm -> chặn
        assertInvalidVideo(writeTemp("mkv.webm", TestVideoFixtures.buildWebm("matroska", 1_000_000L, 10_000.0, false)));

        // WebM thiếu Segment/Info -> chặn
        assertInvalidVideo(writeTemp("no-info.webm", TestVideoFixtures.webmHeaderOnly("webm")));

        // Dữ liệu ngẫu nhiên
        assertInvalidVideo(writeTemp("garbage.mp4", "not a video file at all 1234567890".getBytes()));
    }

    private void assertInvalidVideo(Path path) {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> VideoFormatInspector.inspect(path, 30)
        );
        assertEquals(ErrorCode.INVALID_VIDEO, ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getErrorCode().getHttpStatus());
    }

    private void assertVideoTooLong(Path path) {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> VideoFormatInspector.inspect(path, 30)
        );
        assertEquals(ErrorCode.VIDEO_TOO_LONG, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
    }

    private Path writeTemp(String name, byte[] bytes) throws Exception {
        Path path = tempDir.resolve(name);
        Files.write(path, bytes);
        return path;
    }
}
