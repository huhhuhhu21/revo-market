package com.revo.backend.payment.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.entity.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Gửi email thông báo cho các mốc thanh toán trực tuyến (ONLINE) theo cơ chế best-effort:
 * - Trích xuất snapshot dữ liệu thuần ngay trong transaction để không mang Hibernate LAZY entity sang thread khác.
 * - Chỉ đẩy tác vụ sang emailTaskExecutor sau TransactionSynchronization.afterCommit().
 * - Nuốt toàn bộ lỗi SMTP để không bao giờ làm gián đoạn luồng HTTP hay rollback giao dịch thanh toán.
 */
@Service
public class OrderPaymentEmailService {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentEmailService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VN_DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final JavaMailSender mailSender;
    private final String from;
    private final OrderTimeoutConfig timeoutConfig;
    private final TaskExecutor emailTaskExecutor;

    public OrderPaymentEmailService(
            JavaMailSender mailSender,
            @Value("${app.mail.from}") String from,
            OrderTimeoutConfig timeoutConfig,
            @Qualifier("emailTaskExecutor") TaskExecutor emailTaskExecutor
    ) {
        if (from == null || from.isBlank()) {
            throw new IllegalArgumentException("app.mail.from must not be blank");
        }
        this.mailSender = mailSender;
        this.from = from.trim();
        this.timeoutConfig = timeoutConfig;
        this.emailTaskExecutor = emailTaskExecutor;
    }

    private record OrderEmailSnapshot(
            Long orderId,
            String listingTitle,
            String buyerEmail,
            String buyerName,
            String sellerEmail,
            String sellerName,
            long transactionPrice,
            long shippingFee,
            long codAmount,
            OffsetDateTime paymentExpiresAt
    ) {}

    public void scheduleOrderAwaitingPaymentEmails(Order order) {
        OrderEmailSnapshot snap = snapshot(order);
        if (snap == null) {
            return;
        }
        String deadlineText = formatDeadline(snap.paymentExpiresAt());
        dispatchAfterCommit(() -> {
            sendSafely(
                    snap.buyerEmail(),
                    "Revo - Don hang #" + snap.orderId() + " cho thanh toan truc tuyen",
                    "Xin chao " + safeName(snap.buyerName()) + ",\n\n"
                            + "Don hang #" + snap.orderId() + " cho san pham \"" + snap.listingTitle()
                            + "\" da duoc tao va dang cho thanh toan truc tuyen qua VNPay.\n"
                            + "- Gia san pham: " + formatVnd(snap.transactionPrice()) + "\n"
                            + "- Phi giao hang: " + formatVnd(snap.shippingFee()) + "\n"
                            + "- Tong can thanh toan: " + formatVnd(snap.codAmount()) + "\n"
                            + "- Han thanh toan: " + deadlineText + "\n\n"
                            + "Vui long hoan tat thanh toan truoc thoi han tren de tranh don bi tu dong huy."
            );
            sendSafely(
                    snap.sellerEmail(),
                    "Revo - San pham co don thanh toan truc tuyen #" + snap.orderId(),
                    "Xin chao " + safeName(snap.sellerName()) + ",\n\n"
                            + "San pham \"" + snap.listingTitle() + "\" da co don hang #" + snap.orderId()
                            + " (" + formatVnd(snap.codAmount()) + ") dang cho nguoi mua thanh toan truc tuyen.\n"
                            + "- Han thanh toan cua nguoi mua: " + deadlineText + "\n\n"
                            + "He thong se thong bao ngay khi thanh toan hoan tat."
            );
        });
    }

    public void schedulePaymentSucceededEmails(Order order, String txnRef) {
        OrderEmailSnapshot snap = snapshot(order);
        if (snap == null) {
            return;
        }
        String safeTxnRef = txnRef == null ? "N/A" : txnRef;
        String pickupDuration = OrderTimeoutConfig.formatDuration(
                timeoutConfig.getPickupDeadlineMinutes()
        );
        dispatchAfterCommit(() -> {
            sendSafely(
                    snap.buyerEmail(),
                    "Revo - Xac nhan thanh toan thanh cong don hang #" + snap.orderId(),
                    "Xin chao " + safeName(snap.buyerName()) + ",\n\n"
                            + "He thong xac nhan ban da thanh toan thanh cong don hang #" + snap.orderId() + " qua VNPay.\n"
                            + "- San pham: " + snap.listingTitle() + "\n"
                            + "- Ma giao dich: " + safeTxnRef + "\n"
                            + "- So tien da thanh toan: " + formatVnd(snap.codAmount()) + "\n\n"
                            + "Don hang da chuyen sang trang thai cho ban giao cho don vi van chuyen."
            );
            sendSafely(
                    snap.sellerEmail(),
                    "Revo - Nguoi mua da thanh toan don hang #" + snap.orderId(),
                    "Xin chao " + safeName(snap.sellerName()) + ",\n\n"
                            + "Nguoi mua da thanh toan VNPay thanh cong cho don hang #" + snap.orderId()
                            + " (\"" + snap.listingTitle() + "\", tong tien " + formatVnd(snap.codAmount()) + ").\n"
                            + "Vui long chuan bi va ban giao hang cho don vi van chuyen trong vong "
                            + pickupDuration + "."
            );
        });
    }

    public void schedulePaymentExpiredEmails(Order order) {
        OrderEmailSnapshot snap = snapshot(order);
        if (snap == null) {
            return;
        }
        dispatchAfterCommit(() -> {
            sendSafely(
                    snap.buyerEmail(),
                    "Revo - Don hang #" + snap.orderId() + " da huy do qua han thanh toan",
                    "Xin chao " + safeName(snap.buyerName()) + ",\n\n"
                            + "Don hang #" + snap.orderId() + " (\"" + snap.listingTitle()
                            + "\") da duoc he thong tu dong huy do qua thoi han thanh toan truc tuyen.\n"
                            + "San pham da duoc mo ban tro lai tren Revo."
            );
            sendSafely(
                    snap.sellerEmail(),
                    "Revo - Don hang #" + snap.orderId() + " da huy do qua han thanh toan",
                    "Xin chao " + safeName(snap.sellerName()) + ",\n\n"
                            + "Don hang #" + snap.orderId() + " (\"" + snap.listingTitle()
                            + "\") da tu dong huy do nguoi mua khong thanh toan dung han.\n"
                            + "San pham cua ban da duoc mo ban tro lai."
            );
        });
    }

    public void scheduleOnlineOrderRefundedEmail(Order order, String reason) {
        OrderEmailSnapshot snap = snapshot(order);
        if (snap == null) {
            return;
        }
        String safeReason = (reason == null || reason.isBlank())
                ? "Don hang bi huy truoc khi giao thanh cong."
                : reason.trim();
        dispatchAfterCommit(() -> sendSafely(
                snap.buyerEmail(),
                "Revo - Thong bao hoan tien don hang #" + snap.orderId(),
                "Xin chao " + safeName(snap.buyerName()) + ",\n\n"
                        + "Don hang thanh toan truc tuyen #" + snap.orderId() + " (\"" + snap.listingTitle()
                        + "\") da bi huy.\n"
                        + "- Ly do: " + safeReason + "\n"
                        + "- So tien duoc hoan lai (mo phong): " + formatVnd(snap.codAmount()) + "\n\n"
                        + "Cam on ban da su dung Revo."
        ));
    }

    public void scheduleLatePaymentRefundRequiredEmail(Order order, String txnRef) {
        OrderEmailSnapshot snap = snapshot(order);
        if (snap == null) {
            return;
        }
        String safeTxnRef = txnRef == null ? "N/A" : txnRef;
        dispatchAfterCommit(() -> sendSafely(
                snap.buyerEmail(),
                "Revo - Can doi soat hoan tien giao dich VNPay don hang #" + snap.orderId(),
                "Xin chao " + safeName(snap.buyerName()) + ",\n\n"
                        + "He thong ghi nhan giao dich VNPay (" + safeTxnRef + ") voi so tien "
                        + formatVnd(snap.codAmount()) + " da tru tien sau khi don hang #" + snap.orderId()
                        + " (\"" + snap.listingTitle() + "\") khong con o trang thai cho thanh toan.\n"
                        + "Quan tri vien Revo da duoc thong bao de ho tro doi soat va hoan tien cho ban."
        ));
    }

    private static OrderEmailSnapshot snapshot(Order order) {
        if (order == null || order.getId() == null) {
            return null;
        }
        ProductListing listing = order.getListing();
        User buyer = order.getBuyer();
        User seller = order.getSeller();
        String listingTitle = listing == null || listing.getTitle() == null
                ? ("San pham #" + order.getId())
                : listing.getTitle();
        return new OrderEmailSnapshot(
                order.getId(),
                listingTitle,
                buyer == null ? null : buyer.getEmail(),
                buyer == null ? null : buyer.getFullName(),
                seller == null ? null : seller.getEmail(),
                seller == null ? null : seller.getFullName(),
                order.getTransactionPrice() == null ? 0L : order.getTransactionPrice(),
                order.getShippingFee() == null ? 0L : order.getShippingFee(),
                order.getCodAmount() == null ? 0L : order.getCodAmount(),
                order.getPaymentExpiresAt() == null
                        ? null
                        : order.getPaymentExpiresAt().atOffset(ZoneOffset.UTC)
        );
    }

    private void dispatchAfterCommit(Runnable emailTask) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submitAsync(emailTask);
                }
            });
        } else {
            submitAsync(emailTask);
        }
    }

    private void submitAsync(Runnable emailTask) {
        try {
            emailTaskExecutor.execute(emailTask);
        } catch (RuntimeException ex) {
            log.warn("Could not dispatch async payment email task", ex);
        }
    }

    private void sendSafely(String to, String subject, String content) {
        if (to == null || to.isBlank()) {
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to.trim());
            message.setSubject(subject);
            message.setText(content);
            mailSender.send(message);
        } catch (RuntimeException ex) {
            log.warn("Payment email delivery failed (ignored) recipient={} subject={}", to, subject, ex);
        }
    }

    private static String safeName(String name) {
        return (name == null || name.isBlank()) ? "ban" : name.trim();
    }

    private static String formatDeadline(OffsetDateTime utcDeadline) {
        if (utcDeadline == null) {
            return "khong xac dinh";
        }
        String vnTime = VN_DISPLAY_FORMAT.format(utcDeadline.atZoneSameInstant(VN_ZONE));
        return vnTime + " GMT+7 (" + utcDeadline + " UTC)";
    }

    private static String formatVnd(long amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        DecimalFormat formatter = new DecimalFormat("#,###", symbols);
        return formatter.format(amount) + " VND";
    }
}
