
package com.revo.backend.listing.service;

import com.revo.backend.listing.entity.ProductListing;

import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class ListingTransactionEffectService {

    private final OrderRepository orderRepository;
    private final NotificationRepository notificationRepository;
    private final PaymentTransactionRepository txRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;

    public ListingTransactionEffectService(
            OrderRepository orderRepository,
            NotificationRepository notificationRepository,
            PaymentTransactionRepository txRepository,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.orderRepository = orderRepository;
        this.notificationRepository = notificationRepository;
        this.txRepository = txRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    public record Effects(
            boolean canceledOrder,
            boolean returnShippingPending
    ) {}

    // Phải được gọi bên trong transaction.
    // Listing đã khóa, Order đã khóa nếu có.
    public Effects applyLocked(
            ProductListing listing,
            Order order,
            String reason,
            LocalDateTime now
    ) {
        Long listingId = listing.getId();
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        List<Notification> notifications = new ArrayList<>();

        boolean canceled = false;
        boolean returnPending = false;

        // Xử lý đơn liên quan, nếu có.
        if (order != null) {

            if (!order.getListing().getId()
                    .equals(listingId)) {
                throw new IllegalStateException(
                        "Order/listing mismatch"
                );
            }

            if (order.getStatus() == OrderStatus.PENDING_PAYMENT
                    || order.getStatus() == OrderStatus.PENDING_PICKUP) {

                boolean wasPendingPayment =
                        order.getStatus() == OrderStatus.PENDING_PAYMENT;
                boolean refundedOnline =
                        order.getCodStatus() == com.revo.backend.order.entity.CodStatus.HELD;

                // Chưa tiếp nhận: hủy ngay (đơn ONLINE đã HELD sẽ tự chuyển REFUNDED).
                order.cancelBeforePickup(
                        null,
                        OrderCancelCode.ADMIN_HIDE,
                        reason,
                        now
                );

                listing.releaseAfterCancellation();

                orderRepository.saveAndFlush(order);

                if (wasPendingPayment) {
                    txRepository.expirePendingByOrderId(order.getId());
                }

                int updated = orderRepository.appendShippingEvent(
                        order.getId(),
                        "ORDER_CANCELED",
                        isoAt,
                        "SYSTEM",
                        null,
                        reason,
                        now
                );

                if (updated != 1) {
                    throw new IllegalStateException(
                            "Cannot record system cancellation"
                    );
                }

                if (refundedOnline) {
                    orderRepository.appendCodRefundedEvent(
                            order.getId(),
                            order.getBuyer().getId(),
                            order.getCodAmount(),
                            isoAt,
                            reason,
                            now
                    );
                    notifications.add(
                            Notification.onlineOrderRefunded(order.getBuyer(), order.getId())
                    );
                    orderPaymentEmailService.scheduleOnlineOrderRefundedEmail(order, reason);
                }

                notifications.add(
                        Notification.orderCancellation(
                                order.getBuyer(),
                                order.getId(),
                                false
                        )
                );

                notifications.add(
                        Notification.orderCancellation(
                                order.getSeller(),
                                order.getId(),
                                false
                        )
                );

                canceled = true;

            } else if (order.getStatus()
                    == OrderStatus.IN_TRANSIT) {

                // Đang vận chuyển: chưa được hủy ngay.
                // Nếu đã có yêu cầu hủy qua C10,
                // giữ nguyên yêu cầu hủy ban đầu.
                boolean alreadyRequested =
                        !orderRepository
                                .findCancellationRequests(
                                        order.getId()
                                )
                                .isEmpty();

                if (!alreadyRequested) {

                    int a = orderRepository.appendCancelRequestedEvent(
                            order.getId(),
                            isoAt,
                            "SYSTEM",
                            null,
                            reason,
                            OrderCancelCode.ADMIN_HIDE.name(),
                            now
                    );

                    int b = orderRepository.appendShippingEvent(
                            order.getId(),
                            "RETURN_SHIPPING_STARTED",
                            isoAt,
                            "SYSTEM",
                            null,
                            reason,
                            now
                    );

                    if (a != 1 || b != 1) {
                        throw new IllegalStateException(
                                "Cannot start return shipping"
                        );
                    }

                    notifications.add(
                            Notification.systemReturnShippingRequested(
                                    order.getBuyer(),
                                    order.getId()
                            )
                    );

                    notifications.add(
                            Notification.systemReturnShippingRequested(
                                    order.getSeller(),
                                    order.getId()
                            )
                    );
                }

                returnPending = true;
            }

            // DELIVERED / COMPLETED:
            // không đảo đơn hoặc COD.
        }

        notificationRepository.saveAll(notifications);

        return new Effects(
                canceled,
                returnPending
        );
    }
}
