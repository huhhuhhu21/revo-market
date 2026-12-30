package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.AdminDeliveryFailedRequest;
import com.revo.backend.order.dto.AdminDeliveryRequest;
import com.revo.backend.order.dto.AdminDeliveryResponse;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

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
import java.util.Objects;

@Service
public class ShipperDeliveryService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public ShipperDeliveryService(
            OrderRepository orderRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository
    ) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminDeliveryResponse deliver(
            Long shipperId,
            String rawOrderId,
            AdminDeliveryRequest request
    ) {
        Long orderId = parseOrderId(rawOrderId);

        if (request == null || request.actualAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        requireActiveShipper(shipperId);

        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // Chỉ shipper đã nhận & lấy hàng mới được xác nhận giao đơn này.
        verifyAssignedShipper(order, shipperId);

        LocalDateTime recordedAt =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime actualAt =
                request.actualAt()
                        .withOffsetSameInstant(ZoneOffset.UTC)
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.MILLIS);

        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.DELIVERY_TIME_INVALID);
        }

        // Idempotency: đơn đã ghi nhận giao thành công bởi chính shipper này.
        if (order.getDeliveredAt() != null) {
            if (Objects.equals(order.getDeliveredAt(), actualAt)) {
                if (order.getCodCollectedAt() == null
                        || (order.getStatus() != OrderStatus.DELIVERED
                            && order.getStatus() != OrderStatus.COMPLETED
                            && order.getStatus() != OrderStatus.RETURNED)) {
                    throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_DELIVERY);
                }
                return buildResponse(order);
            }
            throw new BusinessException(ErrorCode.DELIVERY_ALREADY_RECORDED);
        }

        if (order.getStatus() != OrderStatus.IN_TRANSIT
                || order.getPickedUpAt() == null
                || order.getDeliveredAt() != null
                || !order.isValidPreDeliveryPaymentState()
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_DELIVERY);
        }

        if (actualAt.isBefore(order.getPickedUpAt())) {
            throw new BusinessException(ErrorCode.DELIVERY_TIME_INVALID);
        }

        List<Object[]> conditionRows =
                orderRepository.findOrderUiConditions(List.of(orderId));

        if (conditionRows.size() != 1) {
            throw new IllegalStateException(
                    "Missing conditions for order " + orderId
            );
        }

        Object[] conditions = conditionRows.get(0);

        if (sqlTrue(conditions[2])) {
            throw new BusinessException(ErrorCode.DELIVERY_HAS_PENDING_CANCELLATION);
        }

        if (sqlTrue(conditions[1])) {
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_DELIVERY);
        }

        String note = request.note();
        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) {
                note = null;
            }
        }

        String actualIso = utc(actualAt).toString();
        String recordedIso = utc(recordedAt).toString();

        order.recordDelivered(actualAt, recordedAt);
        orderRepository.saveAndFlush(order);

        int updated = orderRepository.appendShipperDeliveryEvent(
                orderId,
                actualIso,
                recordedIso,
                shipperId,
                note,
                recordedAt
        );

        if (updated != 1) {
            throw new IllegalStateException("Cannot append delivery event");
        }

        if (entityManager != null) {
            entityManager.refresh(order);
        }

        notificationRepository.saveAll(
                List.of(
                        Notification.orderDelivered(order.getBuyer(), orderId),
                        Notification.orderDelivered(order.getSeller(), orderId)
                )
        );

        return buildResponse(order);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminDeliveryResponse markDeliveryFailed(
            Long shipperId,
            String rawOrderId,
            AdminDeliveryFailedRequest request
    ) {
        Long orderId = parseOrderId(rawOrderId);
        if (request == null || request.actualAt() == null || request.reason() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        requireActiveShipper(shipperId);

        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        verifyAssignedShipper(order, shipperId);

        LocalDateTime recordedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime actualAt = request.actualAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);

        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.DELIVERY_TIME_INVALID);
        }

        if (order.getStatus() != OrderStatus.IN_TRANSIT
                || order.getPickedUpAt() == null
                || order.getDeliveredAt() != null
                || !order.isValidPreDeliveryPaymentState()
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_DELIVERY);
        }

        if (actualAt.isBefore(order.getPickedUpAt())) {
            throw new BusinessException(ErrorCode.DELIVERY_TIME_INVALID);
        }

        // Idempotency: chỉ trả 200 nếu yêu cầu hủy chờ chuyển hoàn trước đó do SHIPPER tạo với cùng lý do.
        List<Object[]> previous = orderRepository.findCancellationRequests(orderId);
        if (!previous.isEmpty()) {
            Object[] latest = previous.get(0);
            String previousReason = latest[1] == null ? null : latest[1].toString();
            String previousActorType = latest.length > 2 && latest[2] != null ? latest[2].toString() : null;
            if ("SHIPPER".equals(previousActorType) && Objects.equals(reason, previousReason)) {
                return buildResponse(order);
            }
            throw new BusinessException(ErrorCode.CANCELLATION_ALREADY_PENDING);
        }

        int updated = orderRepository.appendShipperDeliveryFailedEvents(
                orderId,
                utc(actualAt).toString(),
                utc(recordedAt).toString(),
                shipperId,
                reason,
                recordedAt
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append delivery failed events");
        }
        if (entityManager != null) {
            entityManager.refresh(order);
        }
        notificationRepository.saveAll(List.of(
                Notification.deliveryFailed(order.getBuyer(), orderId),
                Notification.deliveryFailed(order.getSeller(), orderId)
        ));
        return buildResponse(order);
    }

    private void requireActiveShipper(Long shipperId) {
        if (shipperId == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        User shipper = userRepository.findById(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (shipper.getRole() != User.Role.SHIPPER
                || shipper.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static void verifyAssignedShipper(Order order, Long shipperId) {
        if (order.getShipper() != null) {
            if (!Objects.equals(order.getShipper().getId(), shipperId)) {
                throw new BusinessException(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER);
            }
        } else if (order.getStatus() == OrderStatus.IN_TRANSIT) {
            throw new BusinessException(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER);
        }
    }

    private AdminDeliveryResponse buildResponse(Order order) {
        Long orderId = order.getId();

        List<Object[]> rows =
                orderRepository.findOrderUiConditions(List.of(orderId));

        if (rows.size() != 1) {
            throw new IllegalStateException(
                    "Missing UI conditions for " + orderId
            );
        }

        Object[] flags = rows.get(0);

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

        return new AdminDeliveryResponse(
                orderId,
                order.getBuyer().getId(),
                order.getSeller().getId(),
                order.getShipper() == null ? null : order.getShipper().getId(),
                order.getStatus(),
                order.getCodStatus(),
                order.getTransactionPrice(),
                order.getCodAmount(),
                utc(order.getPickedUpAt()),
                utc(order.getDeliveredAt()),
                utc(order.getCodCollectedAt()),
                sqlTrue(flags[2]),
                utc(order.getCreatedAt()),
                utc(order.getUpdatedAt()),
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
            // Chuyển thành lỗi API chuẩn.
        }
        throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
    }

    private static OffsetDateTime utc(LocalDateTime time) {
        return time == null ? null : time.atOffset(ZoneOffset.UTC);
    }

    private static OffsetDateTime parseTime(Object value) {
        if (value == null) {
            return null;
        }
        return OffsetDateTime.parse(value.toString())
                .withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static boolean sqlTrue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return false;
    }
}
