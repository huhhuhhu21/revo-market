package com.revo.backend.auth.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Triển khai giả lập gửi SMS OTP xác minh SĐT qua Mailpit SMTP cục bộ:
 * gửi về hộp thư ảo sms.<phone_no_plus>@revo.local để kiểm thử mà không cần nhà cung cấp SMS trả phí.
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "mailpit", matchIfMissing = true)
public class MailpitSmsOtpSender implements SmsOtpSender {

    private static final Logger log = LoggerFactory.getLogger(MailpitSmsOtpSender.class);

    private final JavaMailSender mailSender;
    private final String from;

    public MailpitSmsOtpSender(
            JavaMailSender mailSender,
            @Value("${app.mail.from}") String from
    ) {
        if (from == null || from.isBlank()) {
            throw new IllegalArgumentException("app.mail.from must not be blank");
        }
        this.mailSender = mailSender;
        this.from = from.trim();
    }

    @Override
    public void sendPhoneVerification(String phone, String otp) {
        String recipient = "sms." + phone.replace("+", "") + "@revo.local";
        String subject = "Revo SMS - Xac minh so dien thoai " + phone;
        String content = "Ma OTP xac minh so dien thoai " + phone + " cua ban la: " + otp
                + "\nMa co hieu luc trong 5 phut.";

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(content);

        try {
            mailSender.send(message);
        } catch (MailException ex) {
            // Không ghi log mã OTP thô; chỉ ghi nhận đích và tiêu đề phục vụ chẩn đoán SMTP.
            log.error("Mailpit SMS delivery failed for recipient={} subject={}", recipient, subject, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        }
    }
}
