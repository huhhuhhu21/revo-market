package com.revo.backend.auth.service;

/**
 * Tiện ích chuẩn hóa định dạng số điện thoại Việt Nam và nội dung SMS OTP
 * (ASCII GSM-7 để đảm bảo gọn trong 1 phân đoạn SMS và tương thích mọi cổng gửi).
 */
final class PhoneFormatUtils {

    private PhoneFormatUtils() {
    }

    static String toE164Vietnam(String phone) {
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("phone must not be blank");
        }
        String trimmed = phone.strip();
        if (trimmed.startsWith("0") && trimmed.length() == 10) {
            return "+84" + trimmed.substring(1);
        }
        if (trimmed.startsWith("84") && trimmed.length() == 11) {
            return "+" + trimmed;
        }
        return trimmed;
    }

    static String toLocalVietnam(String phone) {
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("phone must not be blank");
        }
        String trimmed = phone.strip();
        if (trimmed.startsWith("+84") && trimmed.length() == 12) {
            return "0" + trimmed.substring(3);
        }
        if (trimmed.startsWith("84") && trimmed.length() == 11) {
            return "0" + trimmed.substring(2);
        }
        return trimmed;
    }

    static String buildOtpMessage(String otp) {
        return "Revo: Ma OTP xac minh so dien thoai cua ban la " + otp
                + ". Ma co hieu luc trong 5 phut.";
    }
}
