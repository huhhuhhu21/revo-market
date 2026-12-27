package com.revo.backend.auth.service;

/**
 * Cổng gửi mã OTP xác minh số điện thoại (A12).
 */
public interface SmsOtpSender {

    void sendPhoneVerification(String phone, String otp);
}
