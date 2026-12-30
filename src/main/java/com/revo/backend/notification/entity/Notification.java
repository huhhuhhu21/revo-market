package com.revo.backend.notification.entity;

import com.revo.backend.auth.entity.User;
import jakarta.persistence.*;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.util.Locale;

@Entity
@Table(name = "notifications")
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "type", nullable = false, length = 48)
    private String type;

    @Column(name = "content", nullable = false, length = 2000)
    private String content;

    @Column(name = "ref_id")
    private Long refId;

    @Column(name = "ref_type", length = 32)
    private String refType;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Notification() {}

    public static Notification purchaseRequestReceived(User seller, Long requestId) {
        Notification notification = new Notification();
        notification.user = seller;
        notification.type = "PURCHASE_REQUEST_RECEIVED";
        notification.content = "Bạn có một yêu cầu mua mới.";
        notification.refType = "PURCHASE_REQUEST";
        notification.refId = requestId;
        return notification;
    }

    public static Notification instantBuyOrderCreated(
            User seller,
            Long orderId,
            String durationText
    ) {
        Notification notification = new Notification();
        notification.user = seller;
        notification.type = "INSTANT_BUY_ORDER_CREATED";
        notification.content =
                "Có người mua đặt mua ngay đúng giá niêm yết. "
                        + "Đơn hàng đang chờ thanh toán trực tuyến trong " + durationText + ".";
        notification.refType = "ORDER";
        notification.refId = orderId;
        return notification;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public String getType() { return type; }
    public String getContent() { return content; }
    public Long getRefId() { return refId; }
    public String getRefType() { return refType; }
    public LocalDateTime getReadAt() { return readAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public static Notification purchaseRequestUpdated(
            User buyer,
            Long requestId,
            String content
    ) {
        Notification notification = new Notification();

        notification.user = buyer;
        notification.type = "PURCHASE_REQUEST_UPDATED";
        notification.content = content;
        notification.refType = "PURCHASE_REQUEST";
        notification.refId = requestId;

        return notification;
    }


    public static Notification orderCancellation(
            User recipient,
            Long orderId,
            boolean pending
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = pending
                ? "ORDER_CANCEL_REQUESTED"
                : "ORDER_CANCELED";

        notification.content = pending
                ? "Người mua đã yêu cầu hủy đơn. "
                + "Đang chờ chuyển hoàn."
                : "Đơn hàng đã được hủy.";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    public static Notification orderDelivered(
            User recipient,
            Long orderId
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "ORDER_DELIVERED";
        notification.content =
                "Đơn hàng đã được giao thành công.";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }


    public static Notification returnRequestReceived(
            User recipient,
            Long returnId,
            boolean isAdmin
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_REQUEST_RECEIVED";
        notification.content = isAdmin
                ? "Có yêu cầu trả hàng mới cần xử lý."
                : "Người mua đã gửi yêu cầu trả hàng.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnRequestReceivedForSeller(
            User seller,
            Long returnId,
            String responseDuration
    ) {
        Notification notification = new Notification();

        notification.user = seller;
        notification.type = "RETURN_REQUEST_RECEIVED";
        notification.content =
                "Người mua đã gửi yêu cầu trả hàng. "
                        + "Vui lòng phản hồi (đồng ý hoặc phản biện) trong " + responseDuration + ".";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnSellerAgreed(
            User buyer,
            Long returnId,
            String handoverDuration
    ) {
        Notification notification = new Notification();

        notification.user = buyer;
        notification.type = "RETURN_SELLER_AGREED";
        notification.content =
                "Người bán đã đồng ý yêu cầu trả hàng. "
                        + "Vui lòng bàn giao hàng trong " + handoverDuration + ".";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnSellerDisputed(
            User buyer,
            Long returnId
    ) {
        Notification notification = new Notification();

        notification.user = buyer;
        notification.type = "RETURN_SELLER_DISPUTED";
        notification.content =
                "Người bán đã gửi phản biện cho yêu cầu trả hàng. "
                        + "Quản trị viên sẽ xem xét và quyết định.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnSellerResponseExpired(
            User recipient,
            Long returnId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_SELLER_RESPONSE_EXPIRED";
        notification.content = isBuyer
                ? "Người bán đã quá hạn phản hồi yêu cầu trả hàng. "
                + "Yêu cầu đã được chuyển lên quản trị viên xem xét."
                : "Bạn đã quá hạn phản hồi yêu cầu trả hàng. "
                + "Yêu cầu đã được chuyển lên quản trị viên xem xét.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnApproved(
            User recipient,
            Long returnId,
            boolean isBuyer,
            String durationText
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_APPROVED";

        notification.content = isBuyer
                ? "Yêu cầu trả hàng đã được phê duyệt. "
                + "Vui lòng bàn giao hàng trong " + durationText + "."
                : "Yêu cầu trả hàng của đơn hàng "
                + "đã được ADMIN phê duyệt.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnHandoverRecorded(
            User recipient,
            Long returnId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_HANDOVER_RECORDED";

        notification.content = isBuyer
                ? "Đã ghi nhận bạn bàn giao hàng trả. "
                + "Hàng đang được chuyển về người bán."
                : "Người mua đã bàn giao hàng trả. "
                + "Hàng đang được chuyển hoàn.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    // C11 - Chỉ gửi cho người bán khi người mua xác nhận hoàn thành.
    public static Notification orderCompleted(
            User seller,
            Long orderId
    ) {
        Notification notification = new Notification();
        notification.user = seller;
        notification.type = "ORDER_COMPLETED";
        notification.content = "Người mua đã xác nhận hoàn thành đơn hàng.";
        notification.refType = "ORDER";
        notification.refId = orderId;
        return notification;
    }

    public static Notification codRefunded(
            User buyer,
            Long orderId
    ) {
        Notification notification = new Notification();

        notification.user = buyer;
        notification.type = "COD_REFUNDED";
        notification.content =
                "Đơn hàng đã hoàn tất trả hàng. "
                        + "COD đã được hoàn cho bạn (mô phỏng).";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    /**
     * Thông báo hoàn tiền cho người mua khi đơn thanh toán trực tuyến (ONLINE) đã giữ tiền (HELD)
     * bị hủy trước khi giao thành công.
     */
    public static Notification onlineOrderRefunded(
            User buyer,
            Long orderId
    ) {
        Notification notification = new Notification();

        notification.user = buyer;
        notification.type = "COD_REFUNDED";
        notification.content =
                "Đơn hàng thanh toán trực tuyến đã được hủy. "
                        + "Số tiền đã thanh toán đã được hoàn lại cho bạn (mô phỏng).";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    public static Notification returnRejected(
            User recipient,
            Long returnId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_REJECTED";

        notification.content = isBuyer
                ? "Yêu cầu trả hàng của bạn đã bị từ chối. "
                + "Vui lòng xem lý do trong chi tiết yêu cầu."
                : "ADMIN đã từ chối yêu cầu trả hàng "
                + "của người mua.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnShippingCompleted(
            User recipient,
            Long orderId,
            boolean isAdmin
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_SHIPPING_COMPLETED";
        notification.content = isAdmin
                ? "Đơn hàng đã hoàn tất chuyển hoàn và hủy."
                : "Đơn hàng đã được hủy sau khi "
                + "hàng chuyển hoàn về người bán.";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    public static Notification returnHandoverExpired(
            User recipient,
            Long returnId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_HANDOVER_EXPIRED";

        notification.content = isBuyer
                ? "Yêu cầu trả hàng đã hết hạn bàn giao. "
                + "Không thể tiếp tục trả hàng hoặc "
                + "nhận hoàn COD từ yêu cầu này."
                : "Yêu cầu trả hàng đã kết thúc do "
                + "người mua không bàn giao đúng hạn.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification returnHandoverFailed(
            User recipient,
            Long returnId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "RETURN_HANDOVER_FAILED";

        notification.content = isBuyer
                ? "Bàn giao hàng trả không thành công. "
                + "Yêu cầu trả hàng đã kết thúc và không thể nhận hoàn tiền từ yêu cầu này."
                : "Người mua bàn giao hàng trả không thành công. "
                + "Yêu cầu trả hàng đã kết thúc.";

        notification.refType = "RETURN_REQUEST";
        notification.refId = returnId;

        return notification;
    }

    public static Notification orderAutoCompleted(
            User recipient,
            Long orderId,
            boolean isBuyer,
            String durationText
    ) {
        Notification notification = new Notification();

        notification.user = recipient;
        notification.type = "ORDER_COMPLETED";

        notification.content = isBuyer
                ? "Đơn hàng của bạn đã được hệ thống "
                + "tự động hoàn thành sau " + durationText + " "
                + "kể từ khi giao thành công."
                : "Đơn hàng đã được hệ thống "
                + "tự động hoàn thành. "
                + "COD sẽ được quyết toán "
                + "khi đủ điều kiện.";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    public static Notification codSettled(
            User seller,
            Long orderId,
            Long sellerPayoutAmount,
            Long platformFeeAmount
    ) {
        Notification notification = new Notification();

        notification.user = seller;
        notification.type = "COD_SETTLED";

        long payout = sellerPayoutAmount == null ? 0L : sellerPayoutAmount;
        long fee = platformFeeAmount == null ? 0L : platformFeeAmount;
        notification.content =
                "COD của đơn hàng đã được hệ thống quyết toán (mô phỏng): "
                        + "bạn thực nhận " + formatVnd(payout)
                        + " (đã trừ phí sàn " + formatVnd(fee) + ").";

        notification.refType = "ORDER";
        notification.refId = orderId;

        return notification;
    }

    private static String formatVnd(long amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        DecimalFormat formatter = new DecimalFormat("#,###", symbols);
        return formatter.format(amount) + " VND";
    }

    public static Notification listingAdminHidden(
            User seller,
            Long listingId
    ) {
        Notification n = new Notification();
        n.user = seller;
        n.type = "LISTING_ADMIN_HIDDEN";
        n.content =
                "Bài đăng của bạn đã bị ADMIN ẩn. "
                        + "Vui lòng xem kết quả kiểm duyệt.";
        n.refType = "LISTING";
        n.refId = listingId;
        return n;
    }

    public static Notification systemReturnShippingRequested(
            User recipient,
            Long orderId
    ) {
        Notification n = new Notification();
        n.user = recipient;
        n.type = "ORDER_CANCEL_REQUESTED";
        n.content =
                "Đơn hàng đang vận chuyển cần được "
                        + "chuyển hoàn trước khi hủy.";
        n.refType = "ORDER";
        n.refId = orderId;
        return n;
    }

    public static Notification accountRestricted(
            User user,
            Long restrictionId
    ) {
        Notification n = new Notification();
        n.user = user;
        n.type = "ACCOUNT_RESTRICTED";
        n.content =
                "Tài khoản của bạn đã bị hạn chế. "
                        + "Bạn vẫn có thể xem lịch sử và "
                        + "hoàn tất các nghĩa vụ được phép.";
        n.refType = "ACCOUNT_RESTRICTION";
        n.refId = restrictionId;
        return n;
    }

    public static Notification requestEndedByRestriction(
            User recipient,
            Long requestId
    ) {
        Notification n = new Notification();
        n.user = recipient;
        n.type = "PURCHASE_REQUEST_UPDATED";
        n.content =
                "Yêu cầu mua đã kết thúc do một "
                        + "tài khoản liên quan bị hạn chế.";
        n.refType = "PURCHASE_REQUEST";
        n.refId = requestId;
        return n;
    }

    public static Notification restrictionReturnShipping(
            User recipient,
            Long orderId
    ) {
        Notification n = new Notification();
        n.user = recipient;
        n.type = "ORDER_CANCEL_REQUESTED";
        n.content =
                "Đơn hàng đang vận chuyển cần "
                        + "chuyển hoàn trước khi hủy.";
        n.refType = "ORDER";
        n.refId = orderId;
        return n;
    }

    public static Notification accountRestrictionReleased(
            User user,
            Long restrictionId
    ) {
        Notification notification = new Notification();

        notification.user = user;
        notification.type = "ACCOUNT_RESTRICTION_RELEASED";

        notification.content =
                "Tài khoản của bạn đã được gỡ hạn chế. "
                        + "Bạn có thể tiếp tục sử dụng các "
                        + "chức năng mua bán theo quy định.";

        notification.refType = "ACCOUNT_RESTRICTION";
        notification.refId = restrictionId;

        return notification;
    }

    public static Notification deliveryFailed(User recipient, Long orderId) {
        Notification n = new Notification();
        n.user = recipient;
        n.type = "ORDER_DELIVERY_FAILED";
        n.content = "Giao hàng không thành công. Đơn hàng đang được chuyển hoàn về người bán.";
        n.refType = "ORDER";
        n.refId = orderId;
        return n;
    }

    public static Notification pickupFailed(User recipient, Long orderId, boolean isBuyer) {
        Notification n = new Notification();
        n.user = recipient;
        n.type = "ORDER_PICKUP_FAILED";
        n.content = isBuyer
                ? "Lấy hàng từ người bán không thành công. Đơn hàng đã được hủy."
                : "Đơn vị vận chuyển không thể lấy hàng từ bạn. Đơn hàng đã bị hủy.";
        n.refType = "ORDER";
        n.refId = orderId;
        return n;
    }

    public static Notification paymentSucceeded(
            User recipient,
            Long orderId,
            boolean isBuyer
    ) {
        Notification notification = new Notification();
        notification.user = recipient;
        notification.type = "PAYMENT_SUCCEEDED";
        notification.content = isBuyer
                ? "Thanh toán trực tuyến thành công. Đơn hàng đang chờ người bán bàn giao."
                : "Người mua đã thanh toán trực tuyến thành công. Vui lòng bàn giao hàng trong thời hạn quy định.";
        notification.refType = "ORDER";
        notification.refId = orderId;
        return notification;
    }

    public static Notification listingAdminUnhidden(
            User seller,
            Long listingId
    ) {
        Notification n = new Notification();
        n.user = seller;
        n.type = "LISTING_ADMIN_UNHIDDEN";
        n.content =
                "Bài đăng của bạn đã được ADMIN gỡ ẩn vi phạm.";
        n.refType = "LISTING";
        n.refId = listingId;
        return n;
    }

    public static Notification reportReceived(
            User admin,
            Long reportId,
            boolean isOrderComplaint
    ) {
        Notification n = new Notification();
        n.user = admin;
        n.type = "REPORT_RECEIVED";
        n.content = isOrderComplaint
                ? "Có khiếu nại đơn hàng mới cần xử lý."
                : "Có báo cáo vi phạm người dùng mới cần xử lý.";
        n.refType = "REPORT";
        n.refId = reportId;
        return n;
    }

    public static Notification reportResolved(
            User reporter,
            Long reportId,
            boolean isOrderComplaint
    ) {
        Notification n = new Notification();
        n.user = reporter;
        n.type = "REPORT_RESOLVED";
        n.content = isOrderComplaint
                ? "Khiếu nại đơn hàng của bạn đã được ADMIN giải quyết."
                : "Báo cáo vi phạm của bạn đã được ADMIN giải quyết.";
        n.refType = "REPORT";
        n.refId = reportId;
        return n;
    }

    /**
     * Đánh dấu thông báo đã đọc ở lần đầu tiên (idempotent: không ghi đè readAt cũ).
     */
    public boolean markAsRead(LocalDateTime now) {
        if (this.readAt != null) {
            return false;
        }
        this.readAt = now;
        return true;
    }
    /**
     * Thông báo cho người mua và ADMIN khi phát hiện giao dịch VNPay trừ tiền thành công
     * nhưng đơn hàng đã hết hạn hủy hoặc đã được thanh toán trước đó.
     */
    public static Notification latePaymentRefundRequired(
            User recipient,
            Long orderId,
            String txnRef,
            boolean isAdmin
    ) {
        Notification notification = new Notification();
        notification.user = recipient;
        notification.type = "PAYMENT_REFUND_REQUIRED";
        notification.content = isAdmin
                ? "Phát hiện thanh toán VNPay muộn hoặc trùng (" + txnRef
                + ") cho đơn #" + orderId + ". Vui lòng kiểm tra đối soát hoàn tiền."
                : "Hệ thống ghi nhận giao dịch VNPay (" + txnRef
                + ") đã trừ tiền sau khi đơn hàng không còn chờ thanh toán. "
                + "Quản trị viên đã được thông báo để hỗ trợ đối soát hoàn tiền.";
        notification.refType = "ORDER";
        notification.refId = orderId;
        return notification;
    }

}
