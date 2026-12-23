
package com.revo.backend.order.service;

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

@Service
public class ReturnHandoverExpirationService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final NotificationRepository notificationRepository;

    public ReturnHandoverExpirationService(
            OrderRepository orderRepository,
            ReturnRequestRepository returnRepository,
            NotificationRepository notificationRepository
    ) {
        this.orderRepository = orderRepository;
        this.returnRepository = returnRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public boolean expireIfNeeded(Long returnId) {

        // 1. Lấy Order ID trước khi khóa.
        Long orderId = returnRepository
                .findOrderIdByReturnId(returnId)
                .orElse(null);

        if (orderId == null) {
            return false;
        }

        // 2. Khóa Order trước, ReturnRequest sau.
        // Giữ đúng thứ tự của D08/D09/D10/D11.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);

        if (order == null) {
            return false;
        }

        ReturnRequest returnRequest = returnRepository
                .findByIdForUpdate(returnId)
                .orElse(null);

        if (returnRequest == null) {
            return false;
        }

        if (!orderId.equals(
                returnRequest.getOrder().getId()
        )) {
            throw new IllegalStateException(
                    "Return request and order mismatch"
            );
        }

        // 3. Lấy thời gian sau khi đã khóa.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 4. Không xử lý lại các yêu cầu đã kết thúc.
        if (returnRequest.getStatus()
                != ReturnStatus.AWAITING_HANDOVER) {
            return false;
        }

        LocalDateTime approvalTime =
                returnRequest.getApprovalTime();

        LocalDateTime deadline =
                returnRequest.getReturnDeadline();

        if (approvalTime == null || deadline == null) {
            throw new IllegalStateException(
                    "Missing handover deadline: "
                            + returnId
            );
        }

        // 5. Chỉ hết hạn khi đã quá deadline.
        if (!now.isAfter(deadline)) {
            return false;
        }

        // 6. Bảo vệ trường hợp ADMIN đã bàn giao.
        if (returnRequest.getHandedOverAt() != null
                || returnRequest.getReturnedAt() != null) {
            throw new IllegalStateException(
                    "Inconsistent handover status: "
                            + returnId
            );
        }

        // 7. Không xử lý nếu trạng thái đơn/COD
        // có dấu hiệu không nhất quán.
        if (order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus()
                != OrderStatus.COMPLETED) {
            throw new IllegalStateException(
                    "Order not eligible for handover expiry: "
                            + orderId
            );
        }

        if (order.getCodStatus() != CodStatus.HELD) {
            throw new IllegalStateException(
                    "COD not held for return: "
                            + returnId
            );
        }

        // 8. Chuyển yêu cầu sang HANDOVER_EXPIRED.
        returnRequest.expireHandover(now);

        returnRepository.saveAndFlush(returnRequest);

        // 9. Ghi lịch sử trên đơn.
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        String deadlineIso =
                deadline.atOffset(ZoneOffset.UTC).toString();

        int updated =
                orderRepository.appendReturnHandoverExpiredEvent(
                        orderId,
                        returnId,
                        isoAt,
                        deadlineIso,
                        now
                );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot append handover expired event"
            );
        }

        // 10. Thông báo cho hai bên.
        notificationRepository.saveAll(
                List.of(
                        Notification.returnHandoverExpired(
                                order.getBuyer(),
                                returnId,
                                true
                        ),
                        Notification.returnHandoverExpired(
                                order.getSeller(),
                                returnId,
                                false
                        )
                )
        );

        // 11. Không cập nhật Order.status,
        // Order.codStatus hoặc Listing.status.
        return true;
    }
}
