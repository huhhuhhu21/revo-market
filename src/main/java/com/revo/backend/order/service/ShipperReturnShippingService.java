package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.AdminReturnShippingRequest;
import com.revo.backend.order.dto.AdminReturnShippingResponse;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;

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
public class ShipperReturnShippingService {

    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;

    public ShipperReturnShippingService(
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminReturnShippingResponse complete(
            Long shipperId,
            String rawOrderId,
            AdminReturnShippingRequest request
    ) {
        Long orderId = parseOrderId(rawOrderId);

        if (request == null || request.actualAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        requireActiveShipper(shipperId);

        // Khóa Order trước -> Listing sau.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        verifyAssignedShipper(order, shipperId);

        ProductListing listing = listingRepository
                .findByIdForUpdate(order.getListing().getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        LocalDateTime recordedAt =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime actualAt = request.actualAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);

        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_TIME_INVALID);
        }

        List<String> completedTimes =
                orderRepository.findReturnShippingCompletedTimes(orderId);

        if (order.getStatus() == OrderStatus.CANCELED) {
            if (completedTimes.isEmpty()) {
                throw new BusinessException(ErrorCode.RETURN_SHIPPING_NOT_READY);
            }
            if (Objects.equals(parseIsoTime(completedTimes.get(0)), actualAt)) {
                return buildResponse(order, listing);
            }
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_ALREADY_COMPLETED);
        }

        if (!completedTimes.isEmpty()) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_NOT_READY);
        }

        if (order.getStatus() != OrderStatus.IN_TRANSIT
                || order.getPickedUpAt() == null
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_NOT_READY);
        }

        if (actualAt.isBefore(order.getPickedUpAt())) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_TIME_INVALID);
        }

        List<Object[]> cancellationRows =
                orderRepository.findReturnShippingCancellationBasis(orderId);

        if (cancellationRows.isEmpty()) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_CANCEL_BASIS_MISSING);
        }

        Object[] cancellation = cancellationRows.get(0);

        String actorType =
                cancellation[0] == null ? null : cancellation[0].toString();

        Long originalActorId =
                cancellation[1] instanceof Number number ? number.longValue() : null;

        String cancelReason =
                cancellation[2] == null ? null : cancellation[2].toString();

        LocalDateTime cancelRequestedAt =
                cancellation[3] == null ? null : parseIsoTime(cancellation[3].toString());

        Long adminActorId =
                cancellation[4] instanceof Number number ? number.longValue() : null;

        String rawCancelCode =
                cancellation.length > 5 && cancellation[5] != null
                        ? cancellation[5].toString()
                        : null;

        boolean buyerRequested =
                "BUYER".equals(actorType)
                        && order.getBuyer().getId().equals(originalActorId);

        boolean systemRequested =
                "SYSTEM".equals(actorType)
                        && originalActorId == null;

        boolean shipperRequested =
                "SHIPPER".equals(actorType)
                        && originalActorId != null;

        boolean adminRequested =
                "ADMIN".equals(actorType)
                        && adminActorId != null;

        if ((!buyerRequested && !systemRequested && !shipperRequested && !adminRequested)
                || cancelReason == null
                || cancelReason.isBlank()
                || cancelRequestedAt == null) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_CANCEL_BASIS_MISSING);
        }

        if (actualAt.isBefore(cancelRequestedAt)) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_TIME_INVALID);
        }

        User cancellationActor = buyerRequested
                ? order.getBuyer()
                : (shipperRequested
                        ? userRepository.getReferenceById(originalActorId)
                        : (adminRequested ? userRepository.getReferenceById(adminActorId) : null));

        String note = request.note();
        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) {
                note = null;
            }
        }

        String actualIso = actualAt.atOffset(ZoneOffset.UTC).toString();
        String recordedIso = recordedAt.atOffset(ZoneOffset.UTC).toString();

        boolean deliveryConflict = order.getDeliveredAt() != null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null
                || !order.isValidPreDeliveryPaymentState()
                || orderRepository.countDeliveryEvidence(orderId) > 0;

        if (deliveryConflict) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_DELIVERY_CONFLICT);
        }

        if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_NOT_READY);
        }

        if (orderRepository.findReturnRequestId(orderId).isPresent()) {
            throw new BusinessException(ErrorCode.RETURN_SHIPPING_NOT_READY);
        }

        OrderCancelCode cancelCode = resolveCancelCode(rawCancelCode, actorType, cancelReason);
        boolean refundedOnline = order.getCodStatus() == CodStatus.HELD;
        order.completeReturnShippingCancellation(
                cancellationActor,
                cancelCode,
                cancelReason,
                recordedAt
        );

        listing.releaseAfterCancellation();

        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        int updated = orderRepository.appendShipperReturnShippingCompletedEvent(
                orderId,
                actualIso,
                recordedIso,
                shipperId,
                cancelReason,
                note,
                recordedAt
        );

        if (updated != 1) {
            throw new IllegalStateException("Cannot record return shipping completion");
        }

        List<Notification> notifications = new ArrayList<>();

        if (refundedOnline) {
            orderRepository.appendCodRefundedEvent(
                    orderId,
                    order.getBuyer().getId(),
                    order.getCodAmount(),
                    recordedIso,
                    cancelReason,
                    recordedAt
            );
            notifications.add(Notification.onlineOrderRefunded(order.getBuyer(), orderId));
            orderPaymentEmailService.scheduleOnlineOrderRefundedEmail(order, cancelReason);
        }

        notifications.add(Notification.returnShippingCompleted(order.getBuyer(), orderId, false));
        notifications.add(Notification.returnShippingCompleted(order.getSeller(), orderId, false));

        List<User> admins = userRepository.findAllByRoleAndStatus(
                User.Role.ADMIN,
                User.Status.ACTIVE
        );
        for (User recipient : admins) {
            notifications.add(Notification.returnShippingCompleted(recipient, orderId, true));
        }

        notificationRepository.saveAll(notifications);

        return buildResponse(order, listing);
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

    private AdminReturnShippingResponse buildResponse(
            Order order,
            ProductListing listing
    ) {
        List<OrderDetailResponse.ShippingEvent> timeline = new ArrayList<>();
        for (Object[] row : orderRepository.findShippingTimeline(order.getId())) {
            timeline.add(
                    new OrderDetailResponse.ShippingEvent(
                            row[0] == null ? null : row[0].toString(),
                            parseNullableIso(row[1]),
                            parseNullableIso(row[2]),
                            row[3] == null ? null : row[3].toString()
                    )
            );
        }

        boolean publiclyVisible =
                listing.getStatus() == ListingStatus.AVAILABLE
                        && !listing.isAdminHidden()
                        && !listing.isDeleted()
                        && listing.getSeller().getStatus() == User.Status.ACTIVE;

        return new AdminReturnShippingResponse(
                order.getId(),
                order.getBuyer().getId(),
                order.getSeller().getId(),
                order.getShipper() == null ? null : order.getShipper().getId(),
                listing.getId(),
                order.getStatus(),
                order.getCodStatus(),
                order.getTransactionPrice(),
                utc(order.getPickedUpAt()),
                utc(order.getDeliveredAt()),
                utc(order.getCanceledAt()),
                order.getCanceledBy() == null ? null : order.getCanceledBy().getId(),
                order.getCancelReason(),
                listing.getStatus(),
                publiclyVisible,
                utc(order.getCreatedAt()),
                utc(order.getUpdatedAt()),
                timeline
        );
    }

    private static OrderCancelCode resolveCancelCode(
            String rawCancelCode,
            String actorType,
            String cancelReason
    ) {
        if (rawCancelCode != null && !rawCancelCode.isBlank()) {
            try {
                return OrderCancelCode.valueOf(rawCancelCode.trim());
            } catch (IllegalArgumentException ignored) {
                // Fallback theo actor_type.
            }
        }
        if ("BUYER".equals(actorType)) {
            return OrderCancelCode.BUYER_CANCEL_IN_TRANSIT;
        }
        if ("SHIPPER".equals(actorType) || "ADMIN".equals(actorType)) {
            return OrderCancelCode.DELIVERY_FAILED;
        }
        if (cancelReason != null && cancelReason.contains("ADMIN ẩn")) {
            return OrderCancelCode.ADMIN_HIDE;
        }
        return OrderCancelCode.USER_RESTRICTED;
    }

    private static Long parseOrderId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
        }
        try {
            long value = Long.parseLong(raw);
            if (value > 0) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // Chuyển thành mã lỗi API chuẩn.
        }
        throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static LocalDateTime parseIsoTime(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Invalid shipping history timestamp");
        }
        return OffsetDateTime.parse(raw)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);
    }

    private static OffsetDateTime parseNullableIso(Object value) {
        return value == null
                ? null
                : parseIsoTime(value.toString()).atOffset(ZoneOffset.UTC);
    }
}
