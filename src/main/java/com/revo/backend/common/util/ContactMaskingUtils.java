package com.revo.backend.common.util;

/**
 * Tiện ích che thông tin liên hệ nhạy cảm (SĐT người nhận) khi trả dữ liệu cho phía người bán
 * ở các API chi tiết yêu cầu mua (C04) và chi tiết đơn hàng (C09).
 */
public final class ContactMaskingUtils {

    private ContactMaskingUtils() {
    }

    public static String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("+84") && trimmed.length() >= 6) {
            return trimmed.substring(0, 3) + "******" + trimmed.substring(trimmed.length() - 2);
        }
        if (trimmed.length() >= 5) {
            return trimmed.substring(0, 2) + "******" + trimmed.substring(trimmed.length() - 2);
        }
        return "****";
    }
}
