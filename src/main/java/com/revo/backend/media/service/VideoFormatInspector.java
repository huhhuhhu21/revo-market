package com.revo.backend.media.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/**
 * Kiểm tra định dạng video bằng magic bytes và phân tích thời lượng thuần Java (không dùng FFmpeg/JAVE).
 * Hỗ trợ MP4 (ISO BMFF), MOV (QuickTime) và WebM (EBML/Matroska) với thời lượng bắt buộc {@code > 0} và {@code < maxDurationSeconds}.
 */
public final class VideoFormatInspector {

    private static final int HEADER_INSPECT_BYTES = 4096;
    private static final int MAX_TOP_LEVEL_BOXES = 1024;
    private static final int MAX_CHILD_BOXES = 256;
    private static final int MAX_WEBM_SEGMENT_ELEMENTS = 2048;
    private static final long EBML_UNKNOWN_SIZE = -1L;

    private static final long EBML_HEADER_ID = 0x1A45DFA3L;
    private static final long EBML_SEGMENT_ID = 0x18538067L;
    private static final long EBML_INFO_ID = 0x1549A966L;
    private static final long EBML_TIMECODE_SCALE_ID = 0x2AD7B1L;
    private static final long EBML_DURATION_ID = 0x4489L;
    private static final long DEFAULT_WEBM_TIMECODE_SCALE_NS = 1_000_000L;

    private static final Set<String> MP4_MAJOR_BRANDS = Set.of(
            "isom", "iso2", "iso3", "iso4", "iso5", "iso6",
            "avc1", "mp41", "mp42", "M4V ", "dash", "msnv",
            "3gp4", "3gp5", "3gp6"
    );

    private VideoFormatInspector() {
    }

    public record Result(
            String mimeType,
            String extension,
            long durationMillis
    ) {}

    public static Result inspect(Path file, long maxDurationSeconds) {
        if (file == null || maxDurationSeconds <= 0) {
            throw invalidVideo();
        }

        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long fileSize = channel.size();
            if (fileSize < 12) {
                throw invalidVideo();
            }

            int headerLen = (int) Math.min(HEADER_INSPECT_BYTES, fileSize);
            byte[] header = readBytes(channel, 0, headerLen);

            if (isEbmlSignature(header)) {
                if (!containsAscii(header, headerLen, "webm")) {
                    throw invalidVideo();
                }
                double durationMillis = parseWebmDurationMillis(channel, fileSize);
                long validatedMillis = validateDurationMillis(durationMillis, maxDurationSeconds);
                return new Result("video/webm", "webm", validatedMillis);
            }

            if (isFtypSignature(header)) {
                DetectedContainer container = detectIsoBmffContainer(header, headerLen, fileSize);
                double durationMillis = parseIsoBmffDurationMillis(channel, fileSize);
                long validatedMillis = validateDurationMillis(durationMillis, maxDurationSeconds);
                return new Result(container.mimeType(), container.extension(), validatedMillis);
            }

            throw invalidVideo();
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalidVideo();
        }
    }

    private record DetectedContainer(String mimeType, String extension) {}

    private static boolean isEbmlSignature(byte[] header) {
        return header.length >= 4
                && (header[0] & 0xFF) == 0x1A
                && (header[1] & 0xFF) == 0x45
                && (header[2] & 0xFF) == 0xDF
                && (header[3] & 0xFF) == 0xA3;
    }

    private static boolean isFtypSignature(byte[] header) {
        return header.length >= 12
                && header[4] == 'f'
                && header[5] == 't'
                && header[6] == 'y'
                && header[7] == 'p';
    }

    private static DetectedContainer detectIsoBmffContainer(
            byte[] header,
            int headerLen,
            long fileSize
    ) {
        long ftypSize = readUInt32(header, 0);
        int brandOffset = 8;
        int compatStart = 16;

        if (ftypSize == 1) {
            if (headerLen < 24) {
                throw invalidVideo();
            }
            ftypSize = readUInt64NonNegative(header, 8);
            brandOffset = 16;
            compatStart = 24;
        } else if (ftypSize == 0) {
            ftypSize = fileSize;
        }

        if (ftypSize < compatStart || ftypSize > fileSize || headerLen < brandOffset + 4) {
            throw invalidVideo();
        }

        String majorBrand = new String(header, brandOffset, 4, StandardCharsets.US_ASCII);
        if (MP4_MAJOR_BRANDS.contains(majorBrand)) {
            return new DetectedContainer("video/mp4", "mp4");
        }

        if ("qt  ".equals(majorBrand) || hasCompatibleBrand(header, headerLen, ftypSize, compatStart, "qt  ")) {
            return new DetectedContainer("video/quicktime", "mov");
        }

        throw invalidVideo();
    }

    private static boolean hasCompatibleBrand(
            byte[] header,
            int headerLen,
            long ftypSize,
            int compatStart,
            String targetBrand
    ) {
        int limit = (int) Math.min(ftypSize, headerLen);
        for (int offset = compatStart; offset + 4 <= limit; offset += 4) {
            String brand = new String(header, offset, 4, StandardCharsets.US_ASCII);
            if (targetBrand.equals(brand)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Quét các top-level box của MP4/MOV để tìm {@code moov -> mvhd} và tính thời lượng (ms).
     * Hỗ trợ cả {@code moov} đặt đầu file (fast-start) lẫn cuối file (sau {@code mdat}).
     */
    private static double parseIsoBmffDurationMillis(FileChannel channel, long fileSize) throws IOException {
        long pos = 0;
        int visited = 0;

        while (pos + 8 <= fileSize && visited < MAX_TOP_LEVEL_BOXES) {
            BoxHeader box = readIsoBoxHeader(channel, pos, fileSize);
            if ("moov".equals(box.type())) {
                return parseMoovDurationMillis(channel, box.dataStart(), box.boxEnd());
            }
            pos = box.boxEnd();
            visited++;
        }

        throw invalidVideo();
    }

    private static double parseMoovDurationMillis(
            FileChannel channel,
            long moovDataStart,
            long moovEnd
    ) throws IOException {
        long pos = moovDataStart;
        int visited = 0;

        while (pos + 8 <= moovEnd && visited < MAX_CHILD_BOXES) {
            BoxHeader child = readIsoBoxHeader(channel, pos, moovEnd);
            if ("mvhd".equals(child.type())) {
                long payloadSize = child.boxEnd() - child.dataStart();
                if (payloadSize < 20) {
                    throw invalidVideo();
                }
                int toRead = (int) Math.min(payloadSize, 32L);
                byte[] payload = readBytes(channel, child.dataStart(), toRead);
                int version = payload[0] & 0xFF;

                long timescale;
                long duration;
                if (version == 0) {
                    timescale = readUInt32(payload, 12);
                    duration = readUInt32(payload, 16);
                } else if (version == 1) {
                    if (payload.length < 32) {
                        throw invalidVideo();
                    }
                    timescale = readUInt32(payload, 20);
                    duration = readUInt64NonNegative(payload, 24);
                } else {
                    throw invalidVideo();
                }

                if (timescale <= 0 || duration <= 0) {
                    throw invalidVideo();
                }

                return (duration * 1000.0) / timescale;
            }
            pos = child.boxEnd();
            visited++;
        }

        throw invalidVideo();
    }

    private record BoxHeader(String type, long dataStart, long boxEnd) {}

    private static BoxHeader readIsoBoxHeader(
            FileChannel channel,
            long pos,
            long limit
    ) throws IOException {
        byte[] header = readBytes(channel, pos, 8);
        long size = readUInt32(header, 0);
        String type = new String(header, 4, 4, StandardCharsets.US_ASCII);
        long headerSize = 8;

        if (size == 1) {
            if (pos + 16 > limit) {
                throw invalidVideo();
            }
            byte[] ext = readBytes(channel, pos + 8, 8);
            size = readUInt64NonNegative(ext, 0);
            headerSize = 16;
        } else if (size == 0) {
            size = limit - pos;
        }

        if (size < headerSize || size > limit - pos) {
            throw invalidVideo();
        }

        return new BoxHeader(type, pos + headerSize, pos + size);
    }

    /**
     * Quét cấu trúc EBML của WebM ({@code EBML -> Segment -> Info}) để đọc {@code TimecodeScale} và {@code Duration}.
     */
    private static double parseWebmDurationMillis(FileChannel channel, long fileSize) throws IOException {
        long pos = 0;

        // 1. Đọc và bỏ qua phần tử EBML header ở đầu file.
        EbmlElement ebmlHeader = readEbmlElementHeader(channel, pos, fileSize);
        if (ebmlHeader.id() != EBML_HEADER_ID || ebmlHeader.dataSize() == EBML_UNKNOWN_SIZE) {
            throw invalidVideo();
        }
        long headerEnd = safeEnd(ebmlHeader.dataStart(), ebmlHeader.dataSize(), fileSize);
        pos = headerEnd;

        // 2. Tìm phần tử Segment ở cấp ngoài cùng.
        int topVisited = 0;
        while (pos < fileSize && topVisited < 64) {
            EbmlElement element = readEbmlElementHeader(channel, pos, fileSize);
            if (element.id() == EBML_SEGMENT_ID) {
                long segmentEnd = element.dataSize() == EBML_UNKNOWN_SIZE
                        ? fileSize
                        : safeEnd(element.dataStart(), element.dataSize(), fileSize);
                return parseWebmSegmentDurationMillis(channel, element.dataStart(), segmentEnd);
            }
            if (element.dataSize() == EBML_UNKNOWN_SIZE) {
                throw invalidVideo();
            }
            pos = safeEnd(element.dataStart(), element.dataSize(), fileSize);
            topVisited++;
        }

        throw invalidVideo();
    }

    private static double parseWebmSegmentDurationMillis(
            FileChannel channel,
            long segmentDataStart,
            long segmentEnd
    ) throws IOException {
        long pos = segmentDataStart;
        int visited = 0;

        while (pos < segmentEnd && visited < MAX_WEBM_SEGMENT_ELEMENTS) {
            EbmlElement element = readEbmlElementHeader(channel, pos, segmentEnd);
            if (element.id() == EBML_INFO_ID) {
                long infoEnd = element.dataSize() == EBML_UNKNOWN_SIZE
                        ? segmentEnd
                        : safeEnd(element.dataStart(), element.dataSize(), segmentEnd);
                return parseWebmInfoDurationMillis(channel, element.dataStart(), infoEnd);
            }
            if (element.dataSize() == EBML_UNKNOWN_SIZE) {
                throw invalidVideo();
            }
            pos = safeEnd(element.dataStart(), element.dataSize(), segmentEnd);
            visited++;
        }

        throw invalidVideo();
    }

    private static double parseWebmInfoDurationMillis(
            FileChannel channel,
            long infoDataStart,
            long infoEnd
    ) throws IOException {
        long pos = infoDataStart;
        long timecodeScaleNs = DEFAULT_WEBM_TIMECODE_SCALE_NS;
        Double durationTicks = null;
        int visited = 0;

        while (pos < infoEnd && visited < MAX_CHILD_BOXES) {
            EbmlElement child = readEbmlElementHeader(channel, pos, infoEnd);
            if (child.dataSize() == EBML_UNKNOWN_SIZE) {
                throw invalidVideo();
            }
            long childEnd = safeEnd(child.dataStart(), child.dataSize(), infoEnd);

            if (child.id() == EBML_TIMECODE_SCALE_ID) {
                if (child.dataSize() < 1 || child.dataSize() > 8) {
                    throw invalidVideo();
                }
                byte[] bytes = readBytes(channel, child.dataStart(), (int) child.dataSize());
                timecodeScaleNs = readUnsignedBigEndian(bytes);
            } else if (child.id() == EBML_DURATION_ID) {
                if (child.dataSize() == 4) {
                    byte[] bytes = readBytes(channel, child.dataStart(), 4);
                    int bits = ByteBuffer.wrap(bytes).getInt();
                    durationTicks = (double) Float.intBitsToFloat(bits);
                } else if (child.dataSize() == 8) {
                    byte[] bytes = readBytes(channel, child.dataStart(), 8);
                    long bits = ByteBuffer.wrap(bytes).getLong();
                    durationTicks = Double.longBitsToDouble(bits);
                } else {
                    throw invalidVideo();
                }
            }

            pos = childEnd;
            visited++;
        }

        if (durationTicks == null
                || !Double.isFinite(durationTicks)
                || durationTicks <= 0.0
                || timecodeScaleNs <= 0) {
            throw invalidVideo();
        }

        return (durationTicks * timecodeScaleNs) / 1_000_000.0;
    }

    private record EbmlElement(long id, long dataStart, long dataSize) {}

    private static EbmlElement readEbmlElementHeader(
            FileChannel channel,
            long pos,
            long limit
    ) throws IOException {
        if (pos >= limit) {
            throw invalidVideo();
        }

        // Đọc Element ID (1..4 bytes, giữ nguyên marker bit).
        int firstIdByte = readSingleUnsignedByte(channel, pos);
        if (firstIdByte == 0) {
            throw invalidVideo();
        }
        int idLen = Integer.numberOfLeadingZeros(firstIdByte) - 24 + 1;
        if (idLen < 1 || idLen > 4 || pos + idLen > limit) {
            throw invalidVideo();
        }
        byte[] idBytes = readBytes(channel, pos, idLen);
        long id = 0;
        for (byte b : idBytes) {
            id = (id << 8) | (b & 0xFFL);
        }

        long sizePos = pos + idLen;
        if (sizePos >= limit) {
            throw invalidVideo();
        }

        // Đọc Element Size (1..8 bytes, xóa marker bit).
        int firstSizeByte = readSingleUnsignedByte(channel, sizePos);
        if (firstSizeByte == 0) {
            throw invalidVideo();
        }
        int sizeLen = Integer.numberOfLeadingZeros(firstSizeByte) - 24 + 1;
        if (sizeLen < 1 || sizeLen > 8 || sizePos + sizeLen > limit) {
            throw invalidVideo();
        }
        byte[] sizeBytes = readBytes(channel, sizePos, sizeLen);
        long markerMask = (1L << (8 - sizeLen)) - 1L;
        long size = (sizeBytes[0] & 0xFFL) & markerMask;
        for (int i = 1; i < sizeLen; i++) {
            size = (size << 8) | (sizeBytes[i] & 0xFFL);
        }

        long allOnes = (1L << (7 * sizeLen)) - 1L;
        long resolvedSize = (size == allOnes) ? EBML_UNKNOWN_SIZE : size;

        return new EbmlElement(id, sizePos + sizeLen, resolvedSize);
    }

    private static long validateDurationMillis(double durationMillis, long maxDurationSeconds) {
        if (!Double.isFinite(durationMillis) || durationMillis <= 0.0) {
            throw invalidVideo();
        }
        // Quy tắc nghiệp vụ: chỉ cho upload video có thời lượng < 30 giây.
        double maxDurationMillis = maxDurationSeconds * 1000.0;
        if (durationMillis >= maxDurationMillis) {
            throw new BusinessException(ErrorCode.VIDEO_TOO_LONG);
        }
        return Math.max(1L, Math.round(durationMillis));
    }

    private static long safeEnd(long start, long length, long limit) {
        if (length < 0 || length > limit - start) {
            throw invalidVideo();
        }
        return start + length;
    }

    private static int readSingleUnsignedByte(FileChannel channel, long pos) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(1);
        int read = channel.read(buf, pos);
        if (read != 1) {
            throw invalidVideo();
        }
        return buf.get(0) & 0xFF;
    }

    private static byte[] readBytes(FileChannel channel, long pos, int length) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(length);
        long currentPos = pos;
        while (buf.hasRemaining()) {
            int read = channel.read(buf, currentPos);
            if (read < 0) {
                throw invalidVideo();
            }
            currentPos += read;
        }
        return buf.array();
    }

    private static long readUInt32(byte[] data, int offset) {
        return ((data[offset] & 0xFFL) << 24)
                | ((data[offset + 1] & 0xFFL) << 16)
                | ((data[offset + 2] & 0xFFL) << 8)
                | (data[offset + 3] & 0xFFL);
    }

    private static long readUInt64NonNegative(byte[] data, int offset) {
        long value = ((data[offset] & 0xFFL) << 56)
                | ((data[offset + 1] & 0xFFL) << 48)
                | ((data[offset + 2] & 0xFFL) << 40)
                | ((data[offset + 3] & 0xFFL) << 32)
                | ((data[offset + 4] & 0xFFL) << 24)
                | ((data[offset + 5] & 0xFFL) << 16)
                | ((data[offset + 6] & 0xFFL) << 8)
                | (data[offset + 7] & 0xFFL);
        if (value < 0) {
            throw invalidVideo();
        }
        return value;
    }

    private static long readUnsignedBigEndian(byte[] bytes) {
        long value = 0;
        for (byte b : bytes) {
            value = (value << 8) | (b & 0xFFL);
        }
        if (value < 0) {
            throw invalidVideo();
        }
        return value;
    }

    private static boolean containsAscii(byte[] haystack, int len, String needle) {
        byte[] target = needle.getBytes(StandardCharsets.US_ASCII);
        if (target.length == 0 || len < target.length) {
            return false;
        }
        outer:
        for (int i = 0; i <= len - target.length; i++) {
            for (int j = 0; j < target.length; j++) {
                if (haystack[i + j] != target[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static BusinessException invalidVideo() {
        return new BusinessException(ErrorCode.INVALID_VIDEO);
    }
}
