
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
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;

import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Service
public class AutoCompletionService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final ListingRepository listingRepository;
    private final NotificationRepository notificationRepository;
    private final OrderTimeoutConfig timeoutConfig;

    public AutoCompletionService(
            OrderRepository orderRepository,
            ReturnRequestRepository returnRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.returnRepository = returnRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
        this.timeoutConfig = timeoutConfig;
    }

    @Transactional
    public boolean completeIfEligible(Long orderId) {

        // 1. Khóa Order trước.
        // Cùng thứ tự với C11, D01, D08-D11.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);

        if (order == null) {
            return false;
        }

        // 2. Chỉ xử lý đơn còn DELIVERED.
        // Nếu C11 hoặc job khác đã hoàn thành,
        // bỏ qua để tránh thực hiện trùng.
        if (order.getStatus() != OrderStatus.DELIVERED) {
            return false;
        }

        // 3. Thời gian tính tại lúc đã khóa Order.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime deliveredAt =
                order.getDeliveredAt();

        if (deliveredAt == null) {
            throw new IllegalStateException(
                    "DELIVERED order has no deliveredAt: "
                            + orderId
            );
        }

        // Tính hạn tự hoàn thành từ thời điểm hệ thống ghi nhận giao hàng (fallback deliveredAt)
        // để việc ADMIN nhập actualAt lùi quá khứ không làm hụt cửa sổ 48h của người mua.
        LocalDateTime windowBase = order.getReturnWindowBaseTime();
        LocalDateTime deadline = windowBase.plusMinutes(timeoutConfig.getAutoCompleteMinutes());

        // Chưa đủ 48 giờ thì không hoàn thành.
        if (now.isBefore(deadline)) {
            return false;
        }

        // 4. Kiểm tra tính nhất quán của Order/COD.
        if (order.getCompletedAt() != null
                || order.getCanceledAt() != null
                || order.getCodStatus() != CodStatus.HELD
                || order.getCodCollectedAt() == null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null) {

            // Không sửa dữ liệu mâu thuẫn.
            // Job sẽ ghi lỗi vào log.
            throw new IllegalStateException(
                    "Inconsistent order for auto completion: "
                            + orderId
            );
        }

        // 5. Kiểm tra lại ReturnRequest.
        // D01 cũng khóa Order trước khi tạo return.
        Optional<ReturnRequest> existingReturn =
                returnRepository.findByOrder_Id(orderId);

        if (existingReturn.isPresent()) {

            ReturnStatus returnStatus =
                    existingReturn.get().getStatus();

            switch (returnStatus) {

                case PENDING_SELLER_RESPONSE,
                     PENDING,
                     AWAITING_HANDOVER,
                     RETURNING -> {
                    // Đang có yêu cầu trả hàng:
                    // không được tự hoàn thành.
                    return false;
                }

                case REJECTED,
                     HANDOVER_EXPIRED -> {
                    // Return đã kết thúc mà không
                    // hoàn COD, được đi tiếp.
                }

                case RETURNED -> {
                    // Return đã thành công nhưng
                    // Order còn DELIVERED:
                    // dữ liệu không nhất quán.
                    throw new IllegalStateException(
                            "Returned request with "
                                    + "DELIVERED order: "
                                    + orderId
                    );
                }
            }
        }

        // 6. Khóa Listing sau Order.
        ProductListing listing = listingRepository
                .findByIdForUpdate(
                        order.getListing().getId()
                )
                .orElseThrow(() -> new IllegalStateException(
                        "Listing not found for order: "
                                + orderId
                ));

        if (listing.getStatus()
                != ListingStatus.IN_TRANSACTION) {

            throw new IllegalStateException(
                    "Listing is not in transaction: "
                            + orderId
            );
        }

        // 7. Dùng lại nghiệp vụ đã có của C11.
        // Order: DELIVERED -> COMPLETED.
        // Listing: IN_TRANSACTION -> SOLD.
        order.confirmCompleted(now);
        listing.markSoldAfterOrderCompletion();

        // COD vẫn HELD, không quyết toán.
        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        // 8. Ghi lịch sử hoàn thành bởi SYSTEM.
        String duration = OrderTimeoutConfig.formatDuration(
                timeoutConfig.getAutoCompleteMinutes()
        );
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();
        int updated = orderRepository.appendShippingEvent(
                orderId,
                "ORDER_COMPLETED",
                isoAt,
                "SYSTEM",
                null,
                "Hệ thống tự hoàn thành sau " + duration
                        + " kể từ khi giao hàng.",
                now
        );
        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot append ORDER_COMPLETED: "
                            + orderId
            );
        }
        notificationRepository.saveAll(
                List.of(
                        Notification.orderAutoCompleted(
                                order.getBuyer(),
                                orderId,
                                true,
                                duration
                        ),
                        Notification.orderAutoCompleted(
                                order.getSeller(),
                                orderId,
                                false,
                                duration
                        )
                )
        );
        // 10. Hoàn thành transaction.
        return true;
    }
}
