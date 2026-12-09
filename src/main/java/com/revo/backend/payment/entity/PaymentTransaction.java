package com.revo.backend.payment.entity;

import com.revo.backend.auth.entity.User;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.entity.Order;
import com.revo.backend.purchase.entity.PurchaseRequest;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {
    public enum Status {
        PENDING,
        SUCCESS,
        FAILED,
        EXPIRED,
        REFUND_REQUIRED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "txn_ref", nullable = false, length = 64, unique = true)
    private String txnRef;

    @Column(name = "provider", nullable = false, length = 24)
    private String provider = "VNPAY";

    @Column(name = "amount", nullable = false)
    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(name = "gateway_txn_no", length = 64)
    private String gatewayTxnNo;

    @Column(name = "gateway_response_code", length = 16)
    private String gatewayResponseCode;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private LocalDateTime updatedAt;

    protected PaymentTransaction() {}

    public static PaymentTransaction createVnpay(
            Order order, String txnRef, LocalDateTime expiresAt
    ) {
        PaymentTransaction tx = new PaymentTransaction();
        tx.order = order;
        tx.txnRef = txnRef;
        tx.provider = "VNPAY";
        tx.amount = order.getTransactionPrice();
        tx.status = Status.PENDING;
        tx.expiresAt = expiresAt;
        return tx;
    }


    public void markSuccess(String gatewayTxnNo, String responseCode, LocalDateTime now) {
        this.status = Status.SUCCESS;
        this.gatewayTxnNo = gatewayTxnNo;
        this.gatewayResponseCode = responseCode;
        this.paidAt = now;
    }

    public void markFailed(String gatewayTxnNo, String responseCode) {
        this.status = Status.FAILED;
        this.gatewayTxnNo = gatewayTxnNo;
        this.gatewayResponseCode = responseCode;
    }

    public void markExpired() {
        if (this.status == Status.PENDING) {
            this.status = Status.EXPIRED;
        }
    }

    public void markRefundRequired(
            String gatewayTxnNo,
            String responseCode,
            LocalDateTime now
    ) {
        this.status = Status.REFUND_REQUIRED;
        this.gatewayTxnNo = gatewayTxnNo;
        this.gatewayResponseCode = responseCode;
        this.paidAt = now;
    }

    public Long getId() { return id; }
    public Order getOrder() { return order; }
    public String getTxnRef() { return txnRef; }
    public Long getAmount() { return amount; }
    public Status getStatus() { return status; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
}