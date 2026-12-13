package com.revo.backend.payment.repository;

import com.revo.backend.payment.entity.PaymentTransaction;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentTransactionRepository
        extends JpaRepository<PaymentTransaction, Long> {

    /**
     * Tra cứu orderId không khóa để bảo đảm luôn khóa Order trước rồi mới khóa PaymentTransaction.
     */
    @Query("SELECT t.order.id FROM PaymentTransaction t WHERE t.txnRef = :txnRef")
    Optional<Long> findOrderIdByTxnRef(@Param("txnRef") String txnRef);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PaymentTransaction t WHERE t.txnRef = :txnRef")
    Optional<PaymentTransaction> findByTxnRefForUpdate(@Param("txnRef") String txnRef);

    /**
     * Hết hạn các giao dịch PENDING của đơn hàng bằng tham số kiểu enum (tương thích Hibernate 7).
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE PaymentTransaction t
            SET t.status = :expiredStatus
            WHERE t.order.id = :orderId AND t.status = :pendingStatus
            """)
    int expirePendingByOrderId(
            @Param("orderId") Long orderId,
            @Param("pendingStatus") PaymentTransaction.Status pendingStatus,
            @Param("expiredStatus") PaymentTransaction.Status expiredStatus
    );

    default int expirePendingByOrderId(Long orderId) {
        return expirePendingByOrderId(
                orderId,
                PaymentTransaction.Status.PENDING,
                PaymentTransaction.Status.EXPIRED
        );
    }
}