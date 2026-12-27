package com.revo.backend.payment.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.entity.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPaymentEmailServiceTest {

    private JavaMailSender mailSender;
    private OrderPaymentEmailService emailService;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        OrderTimeoutConfig timeoutConfig = new OrderTimeoutConfig(
                2880L, 2880L, 2880L, 1440L, 2880L, 2880L, 4320L, 720L, 15L, 15L
        );
        TaskExecutor syncExecutor = Runnable::run;
        emailService = new OrderPaymentEmailService(
                mailSender,
                "no-reply@revo.local",
                timeoutConfig,
                syncExecutor
        );
    }

    @Test
    void schedulesAwaitingPaymentPaymentSucceededExpiredRefundAndLatePaymentEmails() {
        Order order = mockOrder(
                501L,
                "iPhone 15 Pro",
                "buyer@test.local",
                "Nguyen Van Mua",
                "seller@test.local",
                "Tran Van Ban",
                10_000_000L,
                25_000L,
                10_025_000L,
                LocalDateTime.of(2026, 12, 23, 12, 0)
        );

        // 1. Awaiting payment -> 2 emails (buyer & seller)
        emailService.scheduleOrderAwaitingPaymentEmails(order);
        ArgumentCaptor<SimpleMailMessage> awaitingCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(awaitingCaptor.capture());
        List<SimpleMailMessage> awaiting = awaitingCaptor.getAllValues();
        assertArrayEquals(new String[]{"buyer@test.local"}, awaiting.get(0).getTo());
        assertTrue(awaiting.get(0).getText().contains("10.025.000 VND"));
        assertTrue(awaiting.get(0).getText().contains("GMT+7"));
        assertTrue(awaiting.get(0).getText().contains("UTC"));
        assertArrayEquals(new String[]{"seller@test.local"}, awaiting.get(1).getTo());

        reset(mailSender);

        // 2. Payment succeeded -> 2 emails (buyer receipt + seller handover reminder)
        emailService.schedulePaymentSucceededEmails(order, "REVO501T123");
        ArgumentCaptor<SimpleMailMessage> paidCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(paidCaptor.capture());
        List<SimpleMailMessage> paid = paidCaptor.getAllValues();
        assertArrayEquals(new String[]{"buyer@test.local"}, paid.get(0).getTo());
        assertTrue(paid.get(0).getText().contains("REVO501T123"));
        assertArrayEquals(new String[]{"seller@test.local"}, paid.get(1).getTo());
        assertTrue(paid.get(1).getText().contains("48 giờ"));

        reset(mailSender);

        // 3. Payment expired -> 2 emails (buyer & seller)
        emailService.schedulePaymentExpiredEmails(order);
        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));

        reset(mailSender);

        // 4. Online refunded -> 1 email (buyer)
        emailService.scheduleOnlineOrderRefundedEmail(order, "Người mua hủy đơn");
        ArgumentCaptor<SimpleMailMessage> refundCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(1)).send(refundCaptor.capture());
        assertArrayEquals(new String[]{"buyer@test.local"}, refundCaptor.getValue().getTo());
        assertTrue(refundCaptor.getValue().getText().contains("Người mua hủy đơn"));

        reset(mailSender);

        // 5. Late payment refund required -> 1 email (buyer)
        emailService.scheduleLatePaymentRefundRequiredEmail(order, "REVO501LATE");
        ArgumentCaptor<SimpleMailMessage> lateCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(1)).send(lateCaptor.capture());
        assertArrayEquals(new String[]{"buyer@test.local"}, lateCaptor.getValue().getTo());
        assertTrue(lateCaptor.getValue().getText().contains("REVO501LATE"));
    }

    @Test
    void swallowsSmtpFailureAndSkipsBlankRecipient() {
        Order order = mockOrder(
                502L, "MacBook", "buyer@test.local", "Buyer", "   ", "Seller",
                5_000_000L, 25_000L, 5_025_000L, LocalDateTime.of(2026, 12, 23, 12, 0)
        );
        doThrow(new MailSendException("SMTP unavailable")).when(mailSender).send(any(SimpleMailMessage.class));

        assertDoesNotThrow(() -> emailService.schedulePaymentSucceededEmails(order, "REVO502T1"));
        // Chỉ thử gửi cho buyer (bỏ qua seller email rỗng)
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    private static Order mockOrder(
            Long id,
            String listingTitle,
            String buyerEmail,
            String buyerName,
            String sellerEmail,
            String sellerName,
            long transactionPrice,
            long shippingFee,
            long codAmount,
            LocalDateTime paymentExpiresAt
    ) {
        User buyer = mock(User.class);
        when(buyer.getEmail()).thenReturn(buyerEmail);
        when(buyer.getFullName()).thenReturn(buyerName);

        User seller = mock(User.class);
        when(seller.getEmail()).thenReturn(sellerEmail);
        when(seller.getFullName()).thenReturn(sellerName);

        ProductListing listing = mock(ProductListing.class);
        when(listing.getTitle()).thenReturn(listingTitle);

        Order order = mock(Order.class);
        when(order.getId()).thenReturn(id);
        when(order.getListing()).thenReturn(listing);
        when(order.getBuyer()).thenReturn(buyer);
        when(order.getSeller()).thenReturn(seller);
        when(order.getTransactionPrice()).thenReturn(transactionPrice);
        when(order.getShippingFee()).thenReturn(shippingFee);
        when(order.getCodAmount()).thenReturn(codAmount);
        when(order.getPaymentExpiresAt()).thenReturn(paymentExpiresAt);
        return order;
    }
}
