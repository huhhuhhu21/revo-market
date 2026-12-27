package com.revo.backend.media.service;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Tạo dữ liệu nhị phân MP4 / MOV / WebM chuẩn tối thiểu phục vụ kiểm thử đơn vị và tích hợp.
 */
public final class TestVideoFixtures {

    private TestVideoFixtures() {
    }

    public static byte[] validMp4(long durationMillis) {
        return buildIsoBmff("isom", "mp42", 1000L, durationMillis, false, false);
    }

    public static byte[] validMp4MoovAtEnd(long durationMillis) {
        return buildIsoBmff("mp42", "isom", 1000L, durationMillis, false, true);
    }

    public static byte[] validMp4V1(long timescale, long duration) {
        return buildIsoBmff("avc1", "isom", timescale, duration, true, false);
    }

    public static byte[] validMov(long durationMillis) {
        return buildIsoBmff("qt  ", "qt  ", 600L, (durationMillis * 600L) / 1000L, false, false);
    }

    public static byte[] validMovViaCompatibleBrand(long durationMillis) {
        return buildIsoBmff("M4A ", "qt  ", 1000L, durationMillis, false, false);
    }

    public static byte[] isoBmffHeaderOnly(String majorBrand, String compatBrand) {
        return buildFtypBox(majorBrand, compatBrand);
    }

    public static byte[] buildIsoBmff(
            String majorBrand,
            String compatBrand,
            long timescale,
            long duration,
            boolean mvhdVersion1,
            boolean moovAfterMdat
    ) {
        byte[] ftyp = buildFtypBox(majorBrand, compatBrand);
        byte[] mvhd = buildMvhdBox(timescale, duration, mvhdVersion1);
        byte[] moov = wrapIsoBox("moov", mvhd);
        byte[] mdat = wrapIsoBox("mdat", new byte[16]);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ftyp);
        if (moovAfterMdat) {
            out.writeBytes(mdat);
            out.writeBytes(moov);
        } else {
            out.writeBytes(moov);
            out.writeBytes(mdat);
        }
        return out.toByteArray();
    }

    public static byte[] validWebm(double durationMillis) {
        return buildWebm("webm", 1_000_000L, durationMillis, false);
    }

    public static byte[] validWebmFloat64(long timecodeScaleNs, double durationTicks) {
        return buildWebm("webm", timecodeScaleNs, durationTicks, true);
    }

    public static byte[] buildWebm(
            String docType,
            long timecodeScaleNs,
            double durationTicks,
            boolean useFloat64
    ) {
        // EBML header: DocType (0x4282)
        byte[] docTypeBytes = docType.getBytes(StandardCharsets.US_ASCII);
        byte[] docTypeElem = ebmlElement(new byte[]{0x42, (byte) 0x82}, docTypeBytes);
        byte[] ebmlHeader = ebmlElement(new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3}, docTypeElem);

        // Info children: TimecodeScale (0x2AD7B1) + Duration (0x4489)
        ByteArrayOutputStream infoBody = new ByteArrayOutputStream();
        if (timecodeScaleNs > 0) {
            byte[] scaleBytes = ByteBuffer.allocate(4).putInt((int) timecodeScaleNs).array();
            infoBody.writeBytes(ebmlElement(new byte[]{0x2A, (byte) 0xD7, (byte) 0xB1}, scaleBytes));
        }
        if (durationTicks >= 0) {
            byte[] durBytes = useFloat64
                    ? ByteBuffer.allocate(8).putDouble(durationTicks).array()
                    : ByteBuffer.allocate(4).putFloat((float) durationTicks).array();
            infoBody.writeBytes(ebmlElement(new byte[]{0x44, (byte) 0x89}, durBytes));
        }

        byte[] infoElem = ebmlElement(new byte[]{0x15, 0x49, (byte) 0xA9, 0x66}, infoBody.toByteArray());
        byte[] segmentElem = ebmlElement(new byte[]{0x18, 0x53, (byte) 0x80, 0x67}, infoElem);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ebmlHeader);
        out.writeBytes(segmentElem);
        return out.toByteArray();
    }

    public static byte[] webmHeaderOnly(String docType) {
        byte[] docTypeBytes = docType.getBytes(StandardCharsets.US_ASCII);
        byte[] docTypeElem = ebmlElement(new byte[]{0x42, (byte) 0x82}, docTypeBytes);
        return ebmlElement(new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3}, docTypeElem);
    }

    private static byte[] buildFtypBox(String majorBrand, String compatBrand) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes(majorBrand.getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes(new byte[]{0, 0, 0, 0}); // minor_version
        payload.writeBytes(compatBrand.getBytes(StandardCharsets.US_ASCII));
        return wrapIsoBox("ftyp", payload.toByteArray());
    }

    private static byte[] buildMvhdBox(long timescale, long duration, boolean version1) {
        ByteBuffer payload;
        if (!version1) {
            payload = ByteBuffer.allocate(100);
            payload.put((byte) 0); // version 0
            payload.put(new byte[3]); // flags
            payload.putInt(0); // creation_time
            payload.putInt(0); // modification_time
            payload.putInt((int) timescale);
            payload.putInt((int) duration);
        } else {
            payload = ByteBuffer.allocate(112);
            payload.put((byte) 1); // version 1
            payload.put(new byte[3]); // flags
            payload.putLong(0L); // creation_time
            payload.putLong(0L); // modification_time
            payload.putInt((int) timescale);
            payload.putLong(duration);
        }
        return wrapIsoBox("mvhd", payload.array());
    }

    private static byte[] wrapIsoBox(String type, byte[] payload) {
        ByteBuffer buf = ByteBuffer.allocate(8 + payload.length);
        buf.putInt(8 + payload.length);
        buf.put(type.getBytes(StandardCharsets.US_ASCII));
        buf.put(payload);
        return buf.array();
    }

    private static byte[] ebmlElement(byte[] id, byte[] payload) {
        if (payload.length > 126) {
            throw new IllegalArgumentException("Helper only encodes 1-byte VINT size (<127)");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(id);
        out.write(0x80 | payload.length);
        out.writeBytes(payload);
        return out.toByteArray();
    }
}
