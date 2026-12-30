package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.dto.ShipperOrderPageResponse;
import com.revo.backend.order.dto.ShipperOrderPageResponse.ShipperOrderItem;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class ShipperOrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderTimeoutConfig timeoutConfig;

    public ShipperOrderService(
            OrderRepository orderRepository,
            UserRepository userRepository,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.timeoutConfig = timeoutConfig;
    }

    @Transactional(readOnly = true)
    public ShipperOrderPageResponse getShipperOrders(
            Long shipperId,
            String rawScope,
            String rawStatus,
            String rawOrderId,
            int page,
            int size
    ) {
        requireActiveShipper(shipperId);

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        String scope = rawScope == null || rawScope.isBlank()
                ? "AVAILABLE"
                : rawScope.trim().toUpperCase(Locale.ROOT);
        if (!"AVAILABLE".equals(scope) && !"MINE".equals(scope)) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }

        Long orderId = parseOrderId(rawOrderId);
        PageRequest pageable = PageRequest.of(page, size);

        Page<Order> orders;
        if ("AVAILABLE".equals(scope)) {
            orders = orderRepository.findShipperAvailablePickupOrders(orderId, pageable);
        } else {
            boolean filterCancelPending = rawStatus != null
                    && rawStatus.trim().equalsIgnoreCase("CANCEL_PENDING");
            if (filterCancelPending) {
                orders = orderRepository.findShipperCancelPendingOrders(shipperId, orderId, pageable);
            } else {
                OrderStatus orderStatus = parseStatus(rawStatus);
                orders = orderRepository.findShipperAssignedOrders(shipperId, orderId, orderStatus, pageable);
            }
        }

        Map<Long, Object[]> conditions = new HashMap<>();
        if (!orders.isEmpty()) {
            List<Long> ids = orders.getContent().stream().map(Order::getId).toList();
            for (Object[] row : orderRepository.findOrderUiConditions(ids)) {
                conditions.put(((Number) row[0]).longValue(), row);
            }
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        List<ShipperOrderItem> items = orders.getContent().stream()
                .map(order -> toItem(order, shipperId, conditions.get(order.getId()), now))
                .toList();

        return new ShipperOrderPageResponse(
                items,
                orders.getNumber(),
                orders.getSize(),
                orders.getTotalElements(),
                orders.hasNext()
        );
    }

    private ShipperOrderItem toItem(
            Order order,
            Long currentShipperId,
            Object[] flags,
            LocalDateTime now
    ) {
        if (flags == null) {
            throw new IllegalStateException("Missing UI conditions for order " + order.getId());
        }
        boolean activeReturn = isTrue(flags[1]);
        boolean hasCancelPending = isTrue(flags[2]);

        ProductListing listing = order.getListing();
        User seller = order.getSeller();
        User buyer = order.getBuyer();
        Long assignedShipperId = order.getShipper() == null ? null : order.getShipper().getId();
        boolean isAssignedToMe = Objects.equals(assignedShipperId, currentShipperId);

        LocalDateTime pickupDeadlineAt = (order.getStatus() == OrderStatus.PENDING_PAYMENT
                || (order.getPaymentMethod() == PaymentMethod.ONLINE && order.getCodCollectedAt() == null))
                ? null
                : order.getPickupBaseTime().plusMinutes(timeoutConfig.getPickupDeadlineMinutes());

        boolean pendingPickupValid = order.getStatus() == OrderStatus.PENDING_PICKUP
                && assignedShipperId == null
                && order.isValidPreDeliveryPaymentState()
                && order.getCanceledAt() == null;

        boolean canPickup = pendingPickupValid
                && !listing.isAdminHidden()
                && buyer.getStatus() == User.Status.ACTIVE
                && seller.getStatus() == User.Status.ACTIVE
                && (pickupDeadlineAt == null || !now.isAfter(pickupDeadlineAt));

        boolean canMarkPickupFailed = pendingPickupValid;

        boolean canDeliver = order.getStatus() == OrderStatus.IN_TRANSIT
                && isAssignedToMe
                && order.getPickedUpAt() != null
                && order.getDeliveredAt() == null
                && !hasCancelPending
                && !activeReturn;

        boolean canMarkDeliveryFailed = canDeliver;

        boolean canCompleteReturnShipping = order.getStatus() == OrderStatus.IN_TRANSIT
                && isAssignedToMe
                && order.getPickedUpAt() != null
                && order.getDeliveredAt() == null
                && hasCancelPending;

        return new ShipperOrderItem(
                order.getId(),
                listing.getId(),
                listing.getTitle(),
                buyer.getId(),
                buyer.getFullName(),
                seller.getId(),
                seller.getFullName(),
                seller.getPhone(),
                listing.getPickupAddressLine(),
                listing.getProvince(),
                listing.getWard(),
                order.getRecipientName(),
                order.getRecipientPhone(),
                order.getDeliveryAddressLine(),
                order.getDeliveryProvince(),
                order.getDeliveryWard(),
                assignedShipperId,
                order.getStatus(),
                order.getCodStatus(),
                order.getPaymentMethod(),
                order.getTransactionPrice(),
                order.getShippingFee(),
                order.getCodAmount(),
                utc(pickupDeadlineAt),
                utc(order.getPickedUpAt()),
                utc(order.getDeliveredAt()),
                hasCancelPending,
                canPickup,
                canMarkPickupFailed,
                canDeliver,
                canMarkDeliveryFailed,
                canCompleteReturnShipping,
                utc(order.getCreatedAt())
        );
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

    private static OrderStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return OrderStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_FILTER);
        }
    }

    private static Long parseOrderId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuyển sang mã lỗi chuẩn bên dưới.
        }
        throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static boolean isTrue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return false;
    }
}
