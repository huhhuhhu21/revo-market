package com.revo.backend.order.entity;

import com.revo.backend.auth.entity.User;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.service.PlatformFeeService;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "listing_id", nullable = false)
    private ProductListing listing;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id", nullable = false)
    private User buyer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seller_id", nullable = false)
    private User seller;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipper_id")
    private User shipper;

    @Column(name = "transaction_price", nullable = false)
    private Long transactionPrice;

    @Column(name = "shipping_fee", nullable = false)
    private Long shippingFee;

    @Column(name = "platform_fee_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal platformFeeRate = BigDecimal.ZERO.setScale(2);

    @Column(name = "platform_fee_amount", nullable = false)
    private Long platformFeeAmount = 0L;

    @Column(name = "seller_payout_amount", nullable = false)
    private Long sellerPayoutAmount = 0L;

    @Column(name = "cod_amount", nullable = false)
    private Long codAmount;

    @Column(name = "recipient_name", nullable = false, length = 120)
    private String recipientName;

    @Column(name = "recipient_phone", nullable = false, length = 20)
    private String recipientPhone;

    @Column(name = "delivery_address_line", nullable = false, length = 255)
    private String deliveryAddressLine;

    @Column(name = "delivery_province", nullable = false, length = 100)
    private String deliveryProvince;

    @Column(name = "delivery_ward", nullable = false, length = 100)
    private String deliveryWard;

    @Column(name = "note", length = 2000)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "cod_status", nullable = false, length = 24)
    private CodStatus codStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "delivered_recorded_at")
    private LocalDateTime deliveredRecordedAt;

    @Column(name = "picked_up_at")
    private LocalDateTime pickedUpAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "canceled_by")
    private User canceledBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_code", length = 32)
    private OrderCancelCode cancelCode;

    @Column(name = "cancel_reason", columnDefinition = "TEXT")
    private String cancelReason;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @Column(name = "cod_collected_at")
    private LocalDateTime codCollectedAt;

    @Column(name = "cod_settled_at")
    private LocalDateTime codSettledAt;

    @Column(name = "cod_refunded_at")
    private LocalDateTime codRefundedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 16)
    private PaymentMethod paymentMethod = PaymentMethod.COD;

    @Column(name = "payment_expires_at")
    private LocalDateTime paymentExpiresAt;

    protected Order() {}

    public Long getId() {
        return id;
    }

    public String getNote() {
        return note;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public CodStatus getCodStatus() {
        return codStatus;
    }

    public Long getTransactionPrice() {
        return transactionPrice;
    }

    public Long getShippingFee() {
        return shippingFee;
    }

    public BigDecimal getPlatformFeeRate() {
        return platformFeeRate;
    }

    public Long getPlatformFeeAmount() {
        return platformFeeAmount;
    }

    public Long getSellerPayoutAmount() {
        return sellerPayoutAmount;
    }

    public Long getCodAmount() {
        return codAmount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public ProductListing getListing() {
        return listing;
    }

    public User getBuyer() {
        return buyer;
    }

    public User getSeller() {
        return seller;
    }

    public User getShipper() {
        return shipper;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public LocalDateTime getDeliveredAt() {
        return deliveredAt;
    }

    public LocalDateTime getDeliveredRecordedAt() {
        return deliveredRecordedAt;
    }

    /**
     * Mốc tính cửa sổ 48h trả hàng / tự hoàn thành và 72h quyết toán COD:
     * ưu tiên thời điểm hệ thống ghi nhận giao hàng (deliveredRecordedAt) để việc ADMIN nhập actualAt
     * lùi quá khứ không làm hụt quyền lợi của người mua; fallback về deliveredAt cho dữ liệu cũ.
     */
    public LocalDateTime getReturnWindowBaseTime() {
        return deliveredRecordedAt != null ? deliveredRecordedAt : deliveredAt;
    }

    public LocalDateTime getPickedUpAt() {
        return pickedUpAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public User getCanceledBy() {
        return canceledBy;
    }

    public OrderCancelCode getCancelCode() {
        return cancelCode;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public LocalDateTime getCanceledAt() {
        return canceledAt;
    }

    public LocalDateTime getCodCollectedAt() {
        return codCollectedAt;
    }

    public LocalDateTime getCodSettledAt() {
        return codSettledAt;
    }

    public LocalDateTime getCodRefundedAt() {
        return codRefundedAt;
    }
    public String getRecipientName() {
        return recipientName;
    }

    public String getRecipientPhone() {
        return recipientPhone;
    }

    public String getDeliveryAddressLine() {
        return deliveryAddressLine;
    }

    public String getDeliveryProvince() {
        return deliveryProvince;
    }

    public String getDeliveryWard() {
        return deliveryWard;
    }

    public LocalDateTime getPaymentExpiresAt() {
        return paymentExpiresAt;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public static Order createDirect(
            ProductListing listing,
            User buyer,
            User seller,
            long shippingFee,
            PlatformFeeService.PlatformFeeBreakdown fee,
            String recipientName,
            String recipientPhone,
            String deliveryAddressLine,
            String deliveryProvince,
            String deliveryWard,
            String note,
            PaymentMethod paymentMethod,
            LocalDateTime now,
            long paymentMinutes
    ) {
        Objects.requireNonNull(listing, "listing must not be null");
        Objects.requireNonNull(buyer, "buyer must not be null");
        Objects.requireNonNull(seller, "seller must not be null");
        Objects.requireNonNull(fee, "platform fee breakdown must not be null");
        if (shippingFee < 0L) {
            throw new IllegalStateException("Order shippingFee must be >= 0");
        }

        Order order = new Order();
        order.listing = listing;
        order.buyer = buyer;
        order.seller = seller;
        order.transactionPrice = listing.getListedPrice();
        order.paymentMethod = paymentMethod == null ? PaymentMethod.COD : paymentMethod;
        order.shippingFee = shippingFee;
        order.codAmount = Math.addExact(order.transactionPrice, order.shippingFee);
        order.platformFeeRate = fee.ratePercent();
        order.platformFeeAmount = fee.feeAmount();
        order.sellerPayoutAmount = fee.sellerPayoutAmount();
        order.recipientName = recipientName;
        order.recipientPhone = recipientPhone;
        order.deliveryAddressLine = deliveryAddressLine;
        order.deliveryProvince = deliveryProvince;
        order.deliveryWard = deliveryWard;
        order.note = note;
        if (order.paymentMethod == PaymentMethod.ONLINE) {
            order.status = OrderStatus.PENDING_PAYMENT;
            order.paymentExpiresAt = now.plusMinutes(paymentMinutes);
        } else {
            order.status = OrderStatus.PENDING_PICKUP;
            order.paymentExpiresAt = null;
        }
        order.codStatus = CodStatus.NOT_COLLECTED;
        order.createdAt = now;
        order.updatedAt = now;
        return order;
    }

    public void markPaymentSucceeded(LocalDateTime now) {
        if (paymentMethod != PaymentMethod.ONLINE
                || status != OrderStatus.PENDING_PAYMENT
                || codStatus != CodStatus.NOT_COLLECTED) {
            throw new IllegalStateException("Order is not awaiting online payment");
        }
        this.status = OrderStatus.PENDING_PICKUP;
        this.codStatus = CodStatus.HELD;
        this.codCollectedAt = now;
        this.updatedAt = now;
    }

    public void cancelBeforePickup(
            User actor,
            OrderCancelCode cancelCode,
            String reason,
            LocalDateTime now
    ) {
        Objects.requireNonNull(cancelCode, "cancelCode must not be null");
        boolean validPendingPayment = status == OrderStatus.PENDING_PAYMENT
                && paymentMethod == PaymentMethod.ONLINE
                && codStatus == CodStatus.NOT_COLLECTED
                && codCollectedAt == null;
        boolean validPendingPickup = status == OrderStatus.PENDING_PICKUP
                && pickedUpAt == null
                && ((paymentMethod == PaymentMethod.COD && codStatus == CodStatus.NOT_COLLECTED && codCollectedAt == null)
                || (paymentMethod == PaymentMethod.ONLINE && codStatus == CodStatus.HELD && codCollectedAt != null));
        if (canceledAt != null || codSettledAt != null || codRefundedAt != null
                || (!validPendingPayment && !validPendingPickup)) {
            throw new IllegalStateException("Order cannot be canceled before pickup");
        }
        this.status = OrderStatus.CANCELED;
        if (this.codStatus == CodStatus.HELD) {
            this.codStatus = CodStatus.REFUNDED;
            this.codRefundedAt = now;
        } else {
            this.codStatus = CodStatus.NO_COLLECTION;
        }
        this.canceledBy = actor;
        if (cancelCode == OrderCancelCode.PICKUP_FAILED
                && actor != null
                && actor.getRole() == User.Role.SHIPPER) {
            this.shipper = actor;
        }
        this.cancelCode = cancelCode;
        this.cancelReason = reason;
        this.canceledAt = now;
        this.updatedAt = now;
    }


    public void recordPickedUp(User shipper, LocalDateTime actualAt, LocalDateTime recordedAt) {
        Objects.requireNonNull(shipper, "shipper must not be null");
        if (shipper.getRole() != User.Role.SHIPPER) {
            throw new IllegalStateException("Pickup actor must have SHIPPER role");
        }
        boolean validCod = (paymentMethod == PaymentMethod.COD
                && codStatus == CodStatus.NOT_COLLECTED)
                || (paymentMethod == PaymentMethod.ONLINE
                && codStatus == CodStatus.HELD);

        if (status != OrderStatus.PENDING_PICKUP || pickedUpAt != null || !validCod) {
            throw new IllegalStateException("Order is not ready for pickup");
        }
        this.shipper = shipper;
        this.pickedUpAt = actualAt;
        this.status = OrderStatus.IN_TRANSIT;
        this.updatedAt = recordedAt;
    }

    public void recordDelivered(LocalDateTime actualAt, LocalDateTime recordedAt) {
        boolean validCod = (paymentMethod == PaymentMethod.COD
                && codStatus == CodStatus.NOT_COLLECTED && codCollectedAt == null)
                || (paymentMethod == PaymentMethod.ONLINE
                && codStatus == CodStatus.HELD && codCollectedAt != null);

        if (status != OrderStatus.IN_TRANSIT || pickedUpAt == null
                || deliveredAt != null || deliveredRecordedAt != null
                || actualAt == null || recordedAt == null
                || recordedAt.isBefore(actualAt) || !validCod) {
            throw new IllegalStateException("Order is not ready for delivery");
        }

        this.deliveredAt = actualAt;
        this.deliveredRecordedAt = recordedAt;
        this.status = OrderStatus.DELIVERED;

        if (paymentMethod == PaymentMethod.COD) {
            this.codCollectedAt = recordedAt;
            this.codStatus = CodStatus.HELD;
        }
        this.updatedAt = recordedAt;
    }


    // C11 - Xác nhận hoàn thành, không quyết toán COD ở thời điểm này.
    public void confirmCompleted(LocalDateTime now) {
        if (status != OrderStatus.DELIVERED
                || deliveredAt == null
                || completedAt != null
                || now.isBefore(deliveredAt)
                || codStatus != CodStatus.HELD
                || codCollectedAt == null
                || codSettledAt != null
                || codRefundedAt != null) {
            throw new IllegalStateException(
                    "Order cannot be confirmed completed"
            );
        }

        this.status = OrderStatus.COMPLETED;
        this.completedAt = now;
        this.updatedAt = now;
        // COD giữ HELD. Job riêng mới được phép SETTLED từ mốc deliveredRecordedAt (fallback deliveredAt) + 72h.
    }

    public void finishReturnAndRefund(LocalDateTime recordedAt) {
        if ((status != OrderStatus.DELIVERED
                && status != OrderStatus.COMPLETED)
                || codStatus != CodStatus.HELD
                || codCollectedAt == null
                || codSettledAt != null
                || codRefundedAt != null) {
            throw new IllegalStateException(
                    "Order is not eligible for COD refund"
            );
        }

        this.status = OrderStatus.RETURNED;
        this.codStatus = CodStatus.REFUNDED;
        this.codRefundedAt = recordedAt;
        this.updatedAt = recordedAt;

        // Không thay đổi codAmount, transactionPrice.
        // Không xóa thời điểm giao hàng hoặc hoàn thành cũ.
    }

    public void completeReturnShippingCancellation(
            User cancellationActor,
            OrderCancelCode cancelCode,
            String reason,
            LocalDateTime recordedAt
    ) {
        Objects.requireNonNull(cancelCode, "cancelCode must not be null");
        boolean validCod = (paymentMethod == PaymentMethod.COD
                && codStatus == CodStatus.NOT_COLLECTED && codCollectedAt == null)
                || (paymentMethod == PaymentMethod.ONLINE
                && codStatus == CodStatus.HELD && codCollectedAt != null);

        if (status != OrderStatus.IN_TRANSIT || pickedUpAt == null
                || deliveredAt != null || canceledAt != null
                || codSettledAt != null || codRefundedAt != null || !validCod) {
            throw new IllegalStateException("Order cannot complete return shipping");
        }

        this.status = OrderStatus.CANCELED;

        if (paymentMethod == PaymentMethod.ONLINE) {
            this.codStatus = CodStatus.REFUNDED;
            this.codRefundedAt = recordedAt;
        } else {
            this.codStatus = CodStatus.NO_COLLECTION;
        }

        this.canceledBy = cancellationActor;
        this.cancelCode = cancelCode;
        this.cancelReason = reason;
        this.canceledAt = recordedAt;
        this.updatedAt = recordedAt;
    }


    public void settleCod(LocalDateTime now, long settleMinutes) {
        LocalDateTime windowBase = getReturnWindowBaseTime();
        if (status != OrderStatus.COMPLETED
                || completedAt == null
                || deliveredAt == null
                || windowBase == null
                || now.isBefore(windowBase.plusMinutes(settleMinutes))
                || codStatus != CodStatus.HELD
                || codCollectedAt == null
                || codSettledAt != null
                || codRefundedAt != null
                || canceledAt != null) {
            throw new IllegalStateException(
                    "Order is not eligible for COD settlement"
            );
        }

        // Chỉ cập nhật trạng thái và thời điểm quyết toán.
        this.codStatus = CodStatus.SETTLED;
        this.codSettledAt = now;
        this.updatedAt = now;

        // Giữ nguyên:
        // status = COMPLETED
        // codAmount
        // transactionPrice
        // completedAt
        // deliveredAt
        // codCollectedAt
    }

    /**
     * D06b - ADMIN quyết toán COD thủ công cho đơn COMPLETED còn HELD, bỏ qua ngưỡng chờ 72h.
     */
    public void settleCodManually(LocalDateTime now) {
        if (status != OrderStatus.COMPLETED
                || completedAt == null
                || deliveredAt == null
                || now == null
                || now.isBefore(deliveredAt)
                || now.isBefore(completedAt)
                || codStatus != CodStatus.HELD
                || codCollectedAt == null
                || now.isBefore(codCollectedAt)
                || codSettledAt != null
                || codRefundedAt != null
                || canceledAt != null) {
            throw new IllegalStateException(
                    "Order is not eligible for manual COD settlement"
            );
        }

        this.codStatus = CodStatus.SETTLED;
        this.codSettledAt = now;
        this.updatedAt = now;
    }

    public boolean isValidPreDeliveryPaymentState() {
        if (paymentMethod == PaymentMethod.ONLINE) {
            return codStatus == CodStatus.HELD && codCollectedAt != null;
        }
        return codStatus == CodStatus.NOT_COLLECTED && codCollectedAt == null;
    }

    public LocalDateTime getPickupBaseTime() {
        if (paymentMethod == PaymentMethod.ONLINE && codCollectedAt != null) {
            return codCollectedAt;
        }
        return createdAt;
    }

}