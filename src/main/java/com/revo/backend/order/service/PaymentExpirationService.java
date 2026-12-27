package com.revo.backend.order.service;

import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class PaymentExpirationService {
    private static final String CANCEL_REASON =
            "Quá thời hạn thanh toán trực tuyến.";

    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final PaymentTransactionRepository txRepository;
    private final NotificationRepository notificationRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;

    public PaymentExpirationService(
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            PaymentTransactionRepository txRepository,
            NotificationRepository notificationRepository,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.txRepository = txRepository;
        this.notificationRepository = notificationRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    @Transactional
    public boolean cancelIfExpired(Long orderId) {
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);
        if (order == null) {
            return false;
        }

        ProductListing listing = listingRepository
                .findByIdForUpdate(order.getListing().getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Listing not found for order: " + orderId
                ));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return false;
        }

        LocalDateTime deadline = order.getPaymentExpiresAt();
        if (deadline == null || !now.isAfter(deadline)) {
            return false;
        }

        if (order.getPickedUpAt() != null
                || order.getDeliveredAt() != null
                || order.getCompletedAt() != null
                || order.getCanceledAt() != null
                || order.getCodStatus() != CodStatus.NOT_COLLECTED
                || order.getCodCollectedAt() != null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null) {
            throw new IllegalStateException(
                    "Inconsistent pending payment order: " + orderId
            );
        }

        if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
            throw new IllegalStateException(
                    "Inconsistent listing for order: " + orderId
            );
        }

        order.cancelBeforePickup(null, OrderCancelCode.PAYMENT_EXPIRED, CANCEL_REASON, now);
        listing.releaseAfterCancellation();

        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);
        txRepository.expirePendingByOrderId(orderId);

        String isoAt = now.atOffset(ZoneOffset.UTC).toString();
        int changed = orderRepository.appendShippingEvent(
                orderId,
                "ORDER_CANCELED",
                isoAt,
                "SYSTEM",
                null,
                CANCEL_REASON,
                now
        );
        if (changed != 1) {
            throw new IllegalStateException(
                    "Cannot append payment timeout cancel event: " + orderId
            );
        }

        notificationRepository.saveAll(List.of(
                Notification.orderCancellation(order.getBuyer(), orderId, false),
                Notification.orderCancellation(order.getSeller(), orderId, false)
        ));
        orderPaymentEmailService.schedulePaymentExpiredEmails(order);

        return true;
    }
}