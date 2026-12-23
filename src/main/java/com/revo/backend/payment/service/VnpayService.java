package com.revo.backend.payment.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.payment.entity.PaymentTransaction;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VnpayService {

    private static final Logger log = LoggerFactory.getLogger(VnpayService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VNP_TIME =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public record VnpayCallbackResult(
            String rspCode,
            String message,
            String paymentStatus,
            String orderStatus
    ) {}

    private final OrderRepository orderRepository;
    private final PaymentTransactionRepository txRepository;
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final OrderTimeoutConfig timeoutConfig;
    private final ListingRepository listingRepository;
    private final PurchaseRequestRepository purchaseRequestRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;
    private final String tmnCode;
    private final String hashSecret;
    private final String payUrl;
    private final String returnUrl;

    public VnpayService(
            OrderRepository orderRepository,
            PaymentTransactionRepository txRepository,
            NotificationRepository notificationRepository,
            UserRepository userRepository,
            OrderTimeoutConfig timeoutConfig,
            ListingRepository listingRepository,
            PurchaseRequestRepository purchaseRequestRepository,
            OrderPaymentEmailService orderPaymentEmailService,
            @Value("${app.vnpay.tmn-code}") String tmnCode,
            @Value("${app.vnpay.hash-secret}") String hashSecret,
            @Value("${app.vnpay.pay-url}") String payUrl,
            @Value("${app.vnpay.return-url}") String returnUrl
    ) {
        if (tmnCode == null || tmnCode.isBlank()) {
            throw new IllegalArgumentException("app.vnpay.tmn-code must not be blank");
        }
        if (hashSecret == null || hashSecret.isBlank()) {
            throw new IllegalArgumentException("app.vnpay.hash-secret must not be blank");
        }
        if (payUrl == null || payUrl.isBlank()) {
            throw new IllegalArgumentException("app.vnpay.pay-url must not be blank");
        }
        if (returnUrl == null || returnUrl.isBlank()) {
            throw new IllegalArgumentException("app.vnpay.return-url must not be blank");
        }
        this.orderRepository = orderRepository;
        this.txRepository = txRepository;
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.timeoutConfig = timeoutConfig;
        this.listingRepository = listingRepository;
        this.purchaseRequestRepository = purchaseRequestRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
        this.tmnCode = tmnCode;
        this.hashSecret = hashSecret;
        this.payUrl = payUrl;
        this.returnUrl = returnUrl;
    }

    @Transactional
    public CreatePaymentResponse createPaymentUrl(
            Long currentUserId, Long orderId, String clientIp
    ) {
        return createPaymentUrl(currentUserId, orderId, clientIp, null);
    }

    @Transactional
    public CreatePaymentResponse createPaymentUrl(
            Long currentUserId, Long orderId, String clientIp, String requestOrigin
    ) {
        // Luôn khóa Order trước để đồng bộ thứ tự khóa với toàn bộ hệ thống
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // Người ngoài giao dịch nhận 404 để không lộ sự tồn tại đơn; chỉ seller của đơn mới nhận 403
        boolean isBuyer = order.getBuyer().getId().equals(currentUserId);
        boolean isSeller = order.getSeller().getId().equals(currentUserId);
        if (!isBuyer && !isSeller) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!isBuyer) {
            throw new BusinessException(ErrorCode.ONLY_BUYER_CAN_PAY);
        }
        if (order.getPaymentMethod() != PaymentMethod.ONLINE
                || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessException(ErrorCode.ORDER_NOT_PENDING_PAYMENT);
        }
        // Phòng thủ: không tạo link thanh toán khi bài đăng đã bị ADMIN ẩn hoặc các bên không còn ACTIVE
        if (order.getListing().isAdminHidden()) {
            throw new BusinessException(ErrorCode.LISTING_ADMIN_HIDDEN);
        }
        if (order.getBuyer().getStatus() != User.Status.ACTIVE
                || order.getSeller().getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.PARTICIPANT_NOT_ELIGIBLE);
        }

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime expiresAtUtc = order.getPaymentExpiresAt();
        // Đảm bảo vnp_ExpireDate luôn lớn hơn vnp_CreateDate ít nhất 1 giây (đơn vị của VNPay là giây)
        if (expiresAtUtc == null || !nowUtc.plusSeconds(1).isBefore(expiresAtUtc)) {
            throw new BusinessException(ErrorCode.PAYMENT_EXPIRED);
        }

        // Tách tuổi thọ riêng cho từng link VNPay (tối đa vnpayLinkMinutes = 15p), không vượt quá hạn đơn hàng.
        LocalDateTime maxLinkExpiresAt = nowUtc.plusMinutes(timeoutConfig.getVnpayLinkMinutes());
        LocalDateTime txExpiresAtUtc = expiresAtUtc.isBefore(maxLinkExpiresAt)
                ? expiresAtUtc
                : maxLinkExpiresAt;

        // Thu tổng tiền đơn hàng gồm giá giao dịch + phí giao hàng (codAmount).
        long payableAmount = order.getCodAmount();
        long vnpAmount;
        try {
            vnpAmount = Math.multiplyExact(payableAmount, 100L);
        } catch (ArithmeticException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // Gắn hậu tố 8 ký tự hex ngẫu nhiên để chống trùng txn_ref khi tạo cùng mili-giây
        String txnRef = "REVO" + orderId + "T" + System.currentTimeMillis() + "R" + randomHex(4);
        PaymentTransaction tx = PaymentTransaction.createVnpay(
                order, txnRef, txExpiresAtUtc
        );
        txRepository.saveAndFlush(tx);

        // VNPay yêu cầu mốc thời gian theo múi giờ Việt Nam (GMT+7)
        ZonedDateTime createVn = nowUtc.atZone(ZoneOffset.UTC)
                .withZoneSameInstant(VN_ZONE);
        ZonedDateTime expireVn = txExpiresAtUtc.atZone(ZoneOffset.UTC)
                .withZoneSameInstant(VN_ZONE);

        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", String.valueOf(vnpAmount));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_OrderInfo", "Thanh toan don hang " + orderId);
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", resolveReturnUrl(requestOrigin));
        params.put("vnp_IpAddr", (clientIp == null || clientIp.isBlank()) ? "127.0.0.1" : clientIp);
        params.put("vnp_CreateDate", VNP_TIME.format(createVn));
        params.put("vnp_ExpireDate", VNP_TIME.format(expireVn));

        String queryData = buildSignedQuery(params);
        String secureHash = hmacSha512(hashSecret, queryData);
        String fullUrl = payUrl + "?" + queryData + "&vnp_SecureHash=" + secureHash;

        return new CreatePaymentResponse(
                orderId, txnRef, "VNPAY",
                payableAmount,
                fullUrl,
                txExpiresAtUtc.atOffset(ZoneOffset.UTC)
        );
    }

    @Transactional
    public Map<String, String> handleVnpayCallback(Map<String, String> allParams) {
        VnpayCallbackResult result = processVnpayCallback(allParams);
        return Map.of("RspCode", result.rspCode(), "Message", result.message());
    }

    @Transactional
    public VnpayCallbackResult handleVnpayReturn(Map<String, String> allParams) {
        return processVnpayCallback(allParams);
    }

    private VnpayCallbackResult processVnpayCallback(Map<String, String> allParams) {
        // 1. Xác thực chữ ký HMAC-SHA512 trước khi chạm vào database
        String receivedHash = allParams.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isBlank()) {
            return new VnpayCallbackResult("97", "Invalid Checksum", null, null);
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
            return new VnpayCallbackResult("97", "Invalid Checksum", null, null);
        }

        // Xác minh mã định danh merchant vnp_TmnCode khớp cấu hình hệ thống
        if (!tmnCode.equals(allParams.get("vnp_TmnCode"))) {
            return new VnpayCallbackResult("97", "Invalid Checksum", null, null);
        }

        String txnRef = allParams.get("vnp_TxnRef");
        if (txnRef == null || txnRef.isBlank()) {
            return new VnpayCallbackResult("01", "Order not found", null, null);
        }

        // 2. Lấy orderId không khóa, sau đó LUÔN khóa Order trước -> PaymentTransaction sau
        //    (trùng chiều khóa với PaymentExpirationService, OrderService, AdminRestrictionService)
        Long orderId = txRepository.findOrderIdByTxnRef(txnRef).orElse(null);
        if (orderId == null) {
            return new VnpayCallbackResult("01", "Order not found", null, null);
        }

        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null) {
            return new VnpayCallbackResult("01", "Order not found", null, null);
        }

        PaymentTransaction tx = txRepository.findByTxnRefForUpdate(txnRef).orElse(null);
        if (tx == null || !order.getId().equals(tx.getOrder().getId())) {
            return new VnpayCallbackResult("01", "Order not found", null, null);
        }

        // 3. Đối chiếu số tiền (VNPay nhân 100 theo quy ước đơn vị tiền tệ)
        long vnpAmount;
        long expectedVnpAmount;
        try {
            vnpAmount = Long.parseLong(allParams.getOrDefault("vnp_Amount", "0"));
            expectedVnpAmount = Math.multiplyExact(tx.getAmount(), 100L);
        } catch (NumberFormatException | ArithmeticException ex) {
            return new VnpayCallbackResult(
                    "04", "Invalid amount", tx.getStatus().name(), order.getStatus().name()
            );
        }
        if (vnpAmount != expectedVnpAmount) {
            return new VnpayCallbackResult(
                    "04", "Invalid amount", tx.getStatus().name(), order.getStatus().name()
            );
        }

        String responseCode = allParams.get("vnp_ResponseCode");
        String transactionStatus = allParams.get("vnp_TransactionStatus");
        String gatewayTxnNo = allParams.get("vnp_TransactionNo");
        boolean success = "00".equals(responseCode) && "00".equals(transactionStatus);

        // 4. Kiểm tra idempotency: giao dịch đã chốt SUCCESS hoặc REFUND_REQUIRED thì trả 02 ngay
        PaymentTransaction.Status currentTxStatus = tx.getStatus();
        if (currentTxStatus == PaymentTransaction.Status.SUCCESS
                || currentTxStatus == PaymentTransaction.Status.REFUND_REQUIRED) {
            return new VnpayCallbackResult(
                    "02", "Order already confirmed", currentTxStatus.name(), order.getStatus().name()
            );
        }

        // Nếu tx đã EXPIRED hoặc FAILED và VNPay báo không thành công -> khách không mất tiền, giữ nguyên trạng thái.
        // Ngược lại nếu callback hợp lệ 00/00 đến sau khi tx bị đánh dấu EXPIRED/FAILED thì vẫn đi tiếp xử lý / REFUND_REQUIRED.
        if ((currentTxStatus == PaymentTransaction.Status.EXPIRED
                || currentTxStatus == PaymentTransaction.Status.FAILED) && !success) {
            return new VnpayCallbackResult(
                    "02", "Order already confirmed", currentTxStatus.name(), order.getStatus().name()
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // 5. Giao dịch PENDING nhưng VNPay báo chưa hoàn tất / thất bại
        if (!success) {
            // Không chốt FAILED sớm khi VNPay báo giao dịch đang chờ hoàn tất (vnp_TransactionStatus == "01")
            if ("01".equals(transactionStatus)) {
                return new VnpayCallbackResult(
                        "00", "Confirm Success", tx.getStatus().name(), order.getStatus().name()
                );
            }
            tx.markFailed(gatewayTxnNo, responseCode);
            txRepository.saveAndFlush(tx);
            return new VnpayCallbackResult(
                    "00", "Confirm Success", tx.getStatus().name(), order.getStatus().name()
            );
        }

        // 6. Nhánh thanh toán thành công (00/00) NHƯNG đơn không còn chờ thanh toán
        //    (đã bị hủy hết hạn, bị người dùng hủy, hoặc đã thanh toán bằng txnRef khác)
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            log.warn(
                    "Late/duplicate VNPay payment detected: orderId={}, orderStatus={}, txnRef={}, gatewayTxnNo={}",
                    order.getId(), order.getStatus(), txnRef, gatewayTxnNo
            );
            tx.markRefundRequired(gatewayTxnNo, responseCode, now);
            txRepository.saveAndFlush(tx);

            String detailReason = "Thanh toán VNPay thành công (" + txnRef
                    + ", mã GD cổng: " + (gatewayTxnNo == null ? "N/A" : gatewayTxnNo)
                    + ") nhưng đơn đã ở trạng thái " + order.getStatus()
                    + ". Cần đối soát hoàn tiền.";

            orderRepository.appendShippingEvent(
                    order.getId(),
                    "LATE_PAYMENT_RECEIVED",
                    now.atOffset(ZoneOffset.UTC).toString(),
                    "SYSTEM",
                    null,
                    detailReason,
                    now
            );

            List<Notification> alerts = new ArrayList<>();
            alerts.add(Notification.latePaymentRefundRequired(
                    order.getBuyer(), order.getId(), txnRef, false
            ));
            for (User admin : userRepository.findAllByRoleAndStatus(
                    User.Role.ADMIN, User.Status.ACTIVE
            )) {
                alerts.add(Notification.latePaymentRefundRequired(
                        admin, order.getId(), txnRef, true
                ));
            }
            notificationRepository.saveAll(alerts);
            orderPaymentEmailService.scheduleLatePaymentRefundRequiredEmail(order, txnRef);

            // Transaction commit bình thường; trả 02 để VNPay dừng retry và return URL biết rõ REFUND_REQUIRED
            return new VnpayCallbackResult(
                    "02", "Order already confirmed", tx.getStatus().name(), order.getStatus().name()
            );
        }

        // 7. Nhánh thanh toán thành công chuẩn: chuyển đơn sang PENDING_PICKUP và giữ tiền (HELD)
        tx.markSuccess(gatewayTxnNo, responseCode, now);
        txRepository.saveAndFlush(tx);

        // Các giao dịch PENDING cũ khác (nếu khách từng mở nhiều tab thanh toán) chuyển EXPIRED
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

        // Khóa ProductListing sau Order (thứ tự Order -> Listing chống deadlock) để từ chối
        // các yêu cầu PENDING còn lại (hoãn từ luồng mua ngay C01 ONLINE).
        Long listingId = order.getListing().getId();
        listingRepository.findByIdForUpdate(listingId);
        purchaseRequestRepository.expirePendingForListing(listingId, now);
        Long acceptedRequestId = order.getPurchaseRequest().getId();
        List<Object[]> otherRecipients = purchaseRequestRepository.findOtherPendingRecipients(
                listingId,
                acceptedRequestId,
                PurchaseRequestStatus.PENDING
        );

        List<Notification> notifications = new ArrayList<>();
        notifications.add(Notification.paymentSucceeded(order.getBuyer(), order.getId(), true));
        notifications.add(Notification.paymentSucceeded(order.getSeller(), order.getId(), false));

        if (!otherRecipients.isEmpty()) {
            purchaseRequestRepository.rejectOtherPending(listingId, acceptedRequestId);
            for (Object[] row : otherRecipients) {
                Long otherRequestId = ((Number) row[0]).longValue();
                Long otherBuyerId = ((Number) row[1]).longValue();
                User otherBuyer = userRepository.getReferenceById(otherBuyerId);
                notifications.add(Notification.purchaseRequestUpdated(
                        otherBuyer,
                        otherRequestId,
                        "Yêu cầu mua của bạn đã bị từ chối vì sản phẩm đã được thanh toán."
                ));
            }
        }
        notificationRepository.saveAll(notifications);

        orderPaymentEmailService.schedulePaymentSucceededEmails(order, txnRef);

        return new VnpayCallbackResult(
                "00", "Confirm Success", tx.getStatus().name(), order.getStatus().name()
        );
    }

    private String resolveReturnUrl(String requestOrigin) {
        if (requestOrigin == null || requestOrigin.isBlank()) {
            return returnUrl;
        }
        try {
            java.net.URI configured = java.net.URI.create(returnUrl);
            String host = configured.getHost();
            boolean isLocalDefault = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            if (!isLocalDefault) {
                return returnUrl;
            }
            java.net.URI origin = java.net.URI.create(requestOrigin.trim());
            String originScheme = origin.getScheme();
            String originHost = origin.getHost();
            if (originScheme == null || originHost == null
                    || (!"http".equalsIgnoreCase(originScheme) && !"https".equalsIgnoreCase(originScheme))) {
                return returnUrl;
            }
            String path = (configured.getRawPath() == null || configured.getRawPath().isBlank())
                    ? "/api/v1/payments/vnpay-return"
                    : configured.getRawPath();
            int port = origin.getPort();
            boolean defaultPort = port <= 0
                    || ("http".equalsIgnoreCase(originScheme) && port == 80)
                    || ("https".equalsIgnoreCase(originScheme) && port == 443);
            String portPart = defaultPort ? "" : (":" + port);
            return originScheme.toLowerCase(Locale.ROOT) + "://" + originHost + portPart + path;
        } catch (IllegalArgumentException ex) {
            return returnUrl;
        }
    }

    private static String randomHex(int byteLength) {
        byte[] bytes = new byte[byteLength];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String buildSignedQuery(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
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