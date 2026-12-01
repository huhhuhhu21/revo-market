package com.revo.backend.payment.repository;

import com.revo.backend.payment.entity.PaymentTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PaymentTransactionRepository
        extends JpaRepository<PaymentTransaction, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PaymentTransaction t WHERE t.txnRef = :txnRef")
    Optional<PaymentTransaction> findByTxnRefForUpdate(@Param("txnRef") String txnRef);

    @Modifying(flushAutomatically = true)
    @Query("""
        UPDATE PaymentTransaction t
        SET t.status = 'EXPIRED'
        WHERE t.order.id = :orderId AND t.status = 'PENDING'
    """)
    int expirePendingByOrderId(@Param("orderId") Long orderId);
}