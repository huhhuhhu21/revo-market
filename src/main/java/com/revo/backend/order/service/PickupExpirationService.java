
package com.revo.backend.order.service;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;

import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class PickupExpirationService {

    private static final String CANCEL_REASON =
            "Quá 48 giờ kể từ lúc tạo đơn nhưng "
                    + "chưa được ADMIN tiếp nhận hàng.";

    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final NotificationRepository notificationRepository;
    private final OrderTimeoutConfig timeoutConfig;

    public PickupExpirationService(
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
        this.timeoutConfig = timeoutConfig;
    }

    @Transactional
    public boolean cancelIfExpired(Long orderId) {


        // 1. Khóa Order trước.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);

        if (order == null) {
            return false;
        }

        // 2. Khóa Listing sau Order.
        ProductListing listing = listingRepository
                .findByIdForUpdate(
                        order.getListing().getId()
                )
                .orElseThrow(() -> new IllegalStateException(
                        "Listing not found for order: "
                                + orderId
                ));


        // 3. Lấy thời gian sau khi đã khóa.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime deadline =
                order.getCreatedAt().plusMinutes(timeoutConfig.getPickupDeadlineMinutes());

        // 4. Nếu đơn đã được xử lý bởi API khác,
        // hoặc chưa quá hạn, bỏ qua.
        if (order.getStatus()
                != OrderStatus.PENDING_PICKUP) {
            return false;
        }

        if (!now.isAfter(deadline)) {
            return false;
        }

        // 5. Không thay đổi đơn có dữ liệu mâu thuẫn.
        if (order.getPickedUpAt() != null
                || order.getDeliveredAt() != null
                || order.getCompletedAt() != null
                || order.getCanceledAt() != null
                || order.getCodStatus()
                != CodStatus.NOT_COLLECTED
                || order.getCodCollectedAt() != null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null) {

            throw new IllegalStateException(
                    "Inconsistent pending pickup order: "
                            + orderId
            );
        }

        // 6. Bài phải đang nằm trong giao dịch.
        if (listing.getStatus()
                != ListingStatus.IN_TRANSACTION) {

            throw new IllegalStateException(
                    "Inconsistent listing for order: "
                            + orderId
            );
        }

        // 7. Hủy đơn bởi SYSTEM.
        // canceledBy = null.
        order.cancelBeforePickup(
                null,
                CANCEL_REASON,
                now
        );

        // 8. Giải phóng bài khỏi giao dịch.
        // Không gỡ cờ ẩn ADMIN hoặc cờ xóa.
        listing.releaseAfterCancellation();

        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        // 9. Ghi lịch sử hủy bởi SYSTEM.
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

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
                    "Cannot append system cancel event: "
                            + orderId
            );
        }

        // 10. Thông báo cho người mua và người bán.
        notificationRepository.saveAll(
                List.of(
                        Notification.orderCancellation(
                                order.getBuyer(),
                                orderId,
                                false
                        ),
                        Notification.orderCancellation(
                                order.getSeller(),
                                orderId,
                                false
                        )
                )
        );

        // Transaction thành công.
        return true;
    }
}
