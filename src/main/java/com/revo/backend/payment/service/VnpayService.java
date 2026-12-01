package com.revo.backend.payment.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.payment.entity.PaymentTransaction;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class VnpayService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VNP_TIME =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderRepository orderRepository;
    private final PaymentTransactionRepository txRepository;
    private final NotificationRepository notificationRepository;
    private final String tmnCode;
    private final String hashSecret;
    private final String payUrl;
    private final String returnUrl;

    public VnpayService(
            OrderRepository orderRepository,
            PaymentTransactionRepository txRepository,
            NotificationRepository notificationRepository,
            @Value("${app.vnpay.tmn-code}") String tmnCode,
            @Value("${app.vnpay.hash-secret}") String hashSecret,
            @Value("${app.vnpay.pay-url}") String payUrl,
            @Value("${app.vnpay.return-url}") String returnUrl
    ) {
        this.orderRepository = orderRepository;
        this.txRepository = txRepository;
        this.notificationRepository = notificationRepository;
        this.tmnCode = tmnCode;
        this.hashSecret = hashSecret;
        this.payUrl = payUrl;
        this.returnUrl = returnUrl;
    }

    @Transactional
    public CreatePaymentResponse createPaymentUrl(
            Long currentUserId, Long orderId, String clientIp
    ) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        if (!order.getBuyer().getId().equals(currentUserId)) {
            throw new BusinessException(ErrorCode.ONLY_BUYER_CAN_PAY);
        }
        if (order.getPaymentMethod() != PaymentMethod.ONLINE
                || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessException(ErrorCode.ORDER_NOT_PENDING_PAYMENT);
        }

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime expiresAtUtc = order.getPaymentExpiresAt();
        if (expiresAtUtc == null || !nowUtc.isBefore(expiresAtUtc)) {
            throw new BusinessException(ErrorCode.PAYMENT_EXPIRED);
        }

        String txnRef = "REVO" + orderId + "T" + System.currentTimeMillis();
        PaymentTransaction tx = PaymentTransaction.createVnpay(
                order, txnRef, expiresAtUtc
        );
        txRepository.saveAndFlush(tx);

        ZonedDateTime createVn = nowUtc.atZone(ZoneOffset.UTC)
                .withZoneSameInstant(VN_ZONE);
        ZonedDateTime expireVn = expiresAtUtc.atZone(ZoneOffset.UTC)
                .withZoneSameInstant(VN_ZONE);

        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", String.valueOf(order.getTransactionPrice() * 100L));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_OrderInfo", "Thanh toan don hang " + orderId);
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", returnUrl);
        params.put("vnp_IpAddr", (clientIp == null || clientIp.isBlank()) ? "127.0.0.1" : clientIp);
        params.put("vnp_CreateDate", VNP_TIME.format(createVn));
        params.put("vnp_ExpireDate", VNP_TIME.format(expireVn));

        String queryData = buildSignedQuery(params);
        String secureHash = hmacSha512(hashSecret, queryData);
        String fullUrl = payUrl + "?" + queryData + "&vnp_SecureHash=" + secureHash;

        return new CreatePaymentResponse(
                orderId, txnRef, "VNPAY",
                order.getTransactionPrice(),
                fullUrl,
                expiresAtUtc.atOffset(ZoneOffset.UTC)
        );
    }

    @Transactional
    public Map<String, String> handleVnpayCallback(Map<String, String> allParams) {
        String receivedHash = allParams.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isBlank()) {
            return Map.of("RspCode", "97", "Message", "Invalid Checksum");
        }

        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : allParams.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (!"vnp_SecureHash".equals(key)
                    && !"vnp_SecureHashType".equals(key)
                    && value != null && !value.isEmpty()) {
                sorted.put(key, value);
            }
        }

        String expectedHash = hmacSha512(hashSecret, buildSignedQuery(sorted));
        if (!MessageDigest.isEqual(
                expectedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                receivedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)
        )) {
            return Map.of("RspCode", "97", "Message", "Invalid Checksum");
        }

        String txnRef = allParams.get("vnp_TxnRef");
        PaymentTransaction tx = txRepository.findByTxnRefForUpdate(txnRef).orElse(null);
        if (tx == null) {
            return Map.of("RspCode", "01", "Message", "Order not found");
        }

        long vnpAmount;
        try {
            vnpAmount = Long.parseLong(allParams.getOrDefault("vnp_Amount", "0"));
        } catch (NumberFormatException ex) {
            return Map.of("RspCode", "04", "Message", "Invalid amount");
        }
        if (vnpAmount != tx.getAmount() * 100L) {
            return Map.of("RspCode", "04", "Message", "Invalid amount");
        }

        if (tx.getStatus() != PaymentTransaction.Status.PENDING) {
            return Map.of("RspCode", "02", "Message", "Order already confirmed");
        }

        Order order = orderRepository.findByIdForUpdate(tx.getOrder().getId())
                .orElse(null);
        if (order == null) {
            return Map.of("RspCode", "01", "Message", "Order not found");
        }

        String responseCode = allParams.get("vnp_ResponseCode");
        String transactionStatus = allParams.get("vnp_TransactionStatus");
        String gatewayTxnNo = allParams.get("vnp_TransactionNo");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        boolean success = "00".equals(responseCode) && "00".equals(transactionStatus);
        if (!success) {
            tx.markFailed(gatewayTxnNo, responseCode);
            txRepository.saveAndFlush(tx);
            return Map.of("RspCode", "00", "Message", "Confirm Success");
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            tx.markFailed(gatewayTxnNo, "ORDER_NOT_PENDING_PAYMENT");
            txRepository.saveAndFlush(tx);
            return Map.of("RspCode", "02", "Message", "Order already confirmed");
        }

        tx.markSuccess(gatewayTxnNo, responseCode, now);
        txRepository.saveAndFlush(tx);
        txRepository.expirePendingByOrderId(order.getId());

        order.markPaymentSucceeded(now);
        orderRepository.saveAndFlush(order);

        orderRepository.appendShippingEvent(
                order.getId(),
                "PAYMENT_SUCCEEDED",
                now.atOffset(ZoneOffset.UTC).toString(),
                "SYSTEM",
                null,
                "Thanh toán VNPay thành công (" + txnRef + ")",
                now
        );

        notificationRepository.saveAll(List.of(
                Notification.paymentSucceeded(order.getBuyer(), order.getId(), true),
                Notification.paymentSucceeded(order.getSeller(), order.getId(), false)
        ));

        return Map.of("RspCode", "00", "Message", "Confirm Success");
    }

    private static String buildSignedQuery(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.US_ASCII));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }

    private static String hmacSha512(String key, String data) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA512");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            byte[] bytes = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA512 unavailable", ex);
        }
    }
}