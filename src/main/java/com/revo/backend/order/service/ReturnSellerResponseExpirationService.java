package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Chuyển yêu cầu trả hàng từ PENDING_SELLER_RESPONSE sang PENDING khi người bán quá hạn 24h phản hồi.
 */
@Service
public class ReturnSellerResponseExpirationService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;

    public ReturnSellerResponseExpirationService(
            OrderRepository orderRepository,
            ReturnRequestRepository returnRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository
    ) {
        this.orderRepository = orderRepository;
        this.returnRepository = returnRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public boolean escalateIfExpired(Long returnId) {
        // 1. Lấy orderId trước khi khóa để tuân thủ thứ tự khóa Order -> ReturnRequest.
        Long orderId = returnRepository.findOrderIdByReturnId(returnId)
                .orElse(null);
        if (orderId == null) {
            return false;
        }

        // 2. Khóa Order trước, ReturnRequest sau.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElse(null);
        if (order == null) {
            return false;
        }

        ReturnRequest returnRequest = returnRepository.findByIdForUpdate(returnId)
                .orElse(null);
        if (returnRequest == null) {
            return false;
        }

        if (!orderId.equals(returnRequest.getOrder().getId())) {
            throw new IllegalStateException("Return request and order mismatch");
        }

        // 3. Lấy thời điểm sau khi đã giữ khóa.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime deadline = returnRequest.getSellerResponseDeadline();
        if (returnRequest.getStatus() != ReturnStatus.PENDING_SELLER_RESPONSE
                || returnRequest.getSellerRespondedAt() != null
                || deadline == null
                || !now.isAfter(deadline)) {
            return false;
        }

        // 4. Chuyển sang PENDING cho ADMIN xử lý.
        returnRequest.escalateToAdmin(now);
        returnRepository.saveAndFlush(returnRequest);

        // 5. Ghi sự kiện hết hạn phản hồi người bán vào lịch sử đơn hàng.
        String isoAt = now.atOffset(ZoneOffset.UTC).toString();
        String deadlineIso = deadline.atOffset(ZoneOffset.UTC).toString();
        int updated = orderRepository.appendReturnSellerResponseExpiredEvent(
                orderId,
                returnId,
                isoAt,
                deadlineIso,
                now
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append RETURN_SELLER_RESPONSE_EXPIRED event");
        }

        // 6. Thông báo cho người mua, người bán và toàn bộ ADMIN ACTIVE.
        List<Notification> notifications = new ArrayList<>();
        notifications.add(
                Notification.returnSellerResponseExpired(order.getBuyer(), returnId, true)
        );
        notifications.add(
                Notification.returnSellerResponseExpired(order.getSeller(), returnId, false)
        );
        List<User> admins = userRepository.findAllByRoleAndStatus(
                User.Role.ADMIN,
                User.Status.ACTIVE
        );
        for (User admin : admins) {
            notifications.add(
                    Notification.returnRequestReceived(admin, returnId, true)
            );
        }
        notificationRepository.saveAll(notifications);

        return true;
    }
}
