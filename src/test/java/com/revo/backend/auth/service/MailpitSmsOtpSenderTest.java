package com.revo.backend.auth.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MailpitSmsOtpSenderTest {

    @Test
    void shouldRejectBlankFromAddress() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        assertThrows(IllegalArgumentException.class, () -> new MailpitSmsOtpSender(mailSender, "   "));
        assertThrows(IllegalArgumentException.class, () -> new MailpitSmsOtpSender(mailSender, null));
    }

    @Test
    void shouldSendSimulatedSmsToMailpitInboxForLocalAndPlus84Phones() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MailpitSmsOtpSender sender = new MailpitSmsOtpSender(mailSender, " no-reply@revo.local ");

        sender.sendPhoneVerification("0912345678", "123456");
        sender.sendPhoneVerification("+84912345678", "654321");

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(captor.capture());

        SimpleMailMessage first = captor.getAllValues().get(0);
        assertEquals("no-reply@revo.local", first.getFrom());
        assertArrayEquals(new String[]{"sms.0912345678@revo.local"}, first.getTo());
        assertEquals("Revo SMS - Xac minh so dien thoai 0912345678", first.getSubject());
        assertEquals(
                "Ma OTP xac minh so dien thoai 0912345678 cua ban la: 123456\nMa co hieu luc trong 5 phut.",
                first.getText()
        );

        SimpleMailMessage second = captor.getAllValues().get(1);
        assertArrayEquals(new String[]{"sms.84912345678@revo.local"}, second.getTo());
        assertEquals("Revo SMS - Xac minh so dien thoai +84912345678", second.getSubject());
        assertEquals(
                "Ma OTP xac minh so dien thoai +84912345678 cua ban la: 654321\nMa co hieu luc trong 5 phut.",
                second.getText()
        );
    }

    @Test
    void shouldThrowOtpDeliveryUnavailableOnMailException() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        doThrow(new MailSendException("SMTP down")).when(mailSender).send(any(SimpleMailMessage.class));

        MailpitSmsOtpSender sender = new MailpitSmsOtpSender(mailSender, "no-reply@revo.local");
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> sender.sendPhoneVerification("0912345678", "123456")
        );
        assertEquals(ErrorCode.OTP_DELIVERY_UNAVAILABLE, ex.getErrorCode());
    }
}
