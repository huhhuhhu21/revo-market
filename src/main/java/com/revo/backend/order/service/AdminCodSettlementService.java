package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.AdminSettleCodRequest;
import com.revo.backend.order.dto.AdminSettleCodResponse;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * D06b - ADMIN quyết toán COD thủ công cho đơn đã COMPLETED còn HELD (bỏ qua ngưỡng chờ 72h).
 */
@Service
public class AdminCodSettlementService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public AdminCodSettlementService(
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

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminSettleCodResponse settleCod(
            Long adminId,
            String rawOrderId,
            AdminSettleCodRequest request
    ) {
        // 1. Kiểm tra ID đơn và quyền ADMIN ACTIVE.
        Long orderId = parseOrderId(rawOrderId);
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        // 2. Chuẩn hóa ghi chú tùy chọn.
        String note = request == null ? null : request.note();
        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) {
                note = null;
            } else if (note.length() > 500) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
        }

        // 3. Khóa Order trước để đồng bộ với D01, D11 và Cron quyết toán COD.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // 4. Idempotent: nếu đơn COMPLETED đã được quyết toán COD trước đó -> trả 200 OK.
        if (order.getStatus() == OrderStatus.COMPLETED
                && order.getCodStatus() == CodStatus.SETTLED
                && order.getCodSettledAt() != null) {
            return buildResponse(order);
        }

        // 5. Chỉ quyết toán đơn đã COMPLETED (từ chối DELIVERED và các trạng thái khác).
        if (order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.ORDER_NOT_SETTLABLE);
        }

        // 6. Kiểm tra điều kiện COD và các mốc thời gian bắt buộc.
        if (order.getCodStatus() != CodStatus.HELD
                || order.getDeliveredAt() == null
                || order.getCompletedAt() == null
                || order.getCodCollectedAt() == null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_SETTLABLE);
        }

        // 7. Chặn nếu có yêu cầu trả hàng chưa kết thúc (chỉ cho phép khi REJECTED hoặc HANDOVER_EXPIRED).
        Optional<ReturnRequest> existingReturn = returnRepository.findByOrder_Id(orderId);
        if (existingReturn.isPresent()) {
            ReturnStatus returnStatus = existingReturn.get().getStatus();
            if (returnStatus != ReturnStatus.REJECTED
                    && returnStatus != ReturnStatus.HANDOVER_EXPIRED) {
                throw new BusinessException(ErrorCode.ORDER_HAS_ACTIVE_RETURN);
            }
        }

        // 8. Kiểm tra bất biến kế toán (COD = transactionPrice + shippingFee, sellerPayout = transactionPrice - platformFee).
        if (order.getTransactionPrice() == null
                || order.getShippingFee() == null
                || order.getShippingFee() < 0L
                || order.getCodAmount() == null
                || order.getPlatformFeeAmount() == null
                || order.getPlatformFeeAmount() < 0L
                || order.getSellerPayoutAmount() == null
                || order.getSellerPayoutAmount() < 0L) {
            throw new IllegalStateException("Invalid COD amount: " + orderId);
        }

        long expectedCodAmount;
        try {
            expectedCodAmount = Math.addExact(
                    order.getTransactionPrice(),
                    order.getShippingFee()
            );
        } catch (ArithmeticException ex) {
            throw new IllegalStateException("COD amount overflow: " + orderId, ex);
        }

        if (!order.getCodAmount().equals(expectedCodAmount)
                || !order.getSellerPayoutAmount().equals(
                        order.getTransactionPrice() - order.getPlatformFeeAmount()
                )) {
            throw new IllegalStateException("Invalid COD/fee breakdown: " + orderId);
        }

        // 9. Kiểm tra mốc thời gian hiện tại không nhỏ hơn các mốc trước đó.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        if (now.isBefore(order.getDeliveredAt())
                || now.isBefore(order.getCompletedAt())
                || now.isBefore(order.getCodCollectedAt())) {
            throw new BusinessException(ErrorCode.ORDER_NOT_SETTLABLE);
        }

        // 10. Cập nhật COD HELD -> SETTLED (bỏ qua ngưỡng chờ 72h).
        order.settleCodManually(now);
        orderRepository.saveAndFlush(order);

        // 11. Nối sự kiện COD_SETTLED với actor_type = 'ADMIN'.
        String isoAt = now.atOffset(ZoneOffset.UTC).toString();
        int updated = orderRepository.appendAdminCodSettledEvent(
                orderId,
                order.getSeller().getId(),
                order.getCodAmount(),
                order.getPlatformFeeAmount(),
                order.getSellerPayoutAmount(),
                adminId,
                isoAt,
                note,
                now
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append admin COD_SETTLED event: " + orderId);
        }

        // 12. Thông báo cho người bán.
        notificationRepository.save(
                Notification.codSettled(
                        order.getSeller(),
                        orderId,
                        order.getSellerPayoutAmount(),
                        order.getPlatformFeeAmount()
                )
        );

        // 13. Đồng bộ entity sau native UPDATE và trả response.
        entityManager.refresh(order);
        return buildResponse(order);
    }

    private AdminSettleCodResponse buildResponse(Order order) {
        Long orderId = order.getId();
        List<OrderDetailResponse.ShippingEvent> timeline = new ArrayList<>();
        for (Object[] row : orderRepository.findShippingTimeline(orderId)) {
            timeline.add(
                    new OrderDetailResponse.ShippingEvent(
                            row[0] == null ? null : row[0].toString(),
                            parseTime(row[1]),
                            parseTime(row[2]),
                            row[3] == null ? null : row[3].toString()
                    )
            );
        }

        return new AdminSettleCodResponse(
                orderId,
                order.getBuyer().getId(),
                order.getSeller().getId(),
                order.getStatus(),
                order.getCodStatus(),
                order.getTransactionPrice(),
                order.getShippingFee(),
                order.getCodAmount(),
                order.getPlatformFeeRate(),
                order.getPlatformFeeAmount(),
                order.getSellerPayoutAmount(),
                utc(order.getCompletedAt()),
                utc(order.getCodSettledAt()),
                timeline
        );
    }

    private static Long parseOrderId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuyển sang lỗi chuẩn bên dưới.
        }
        throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static OffsetDateTime parseTime(Object value) {
        if (value == null) {
            return null;
        }
        return OffsetDateTime.parse(value.toString())
                .withOffsetSameInstant(ZoneOffset.UTC);
    }
}
