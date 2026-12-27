
package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.AdminPickupFailedRequest;
import com.revo.backend.order.dto.AdminPickupRequest;
import com.revo.backend.order.dto.AdminPickupResponse;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;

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
public class AdminPickupService {

    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final OrderTimeoutConfig timeoutConfig;
    private final OrderPaymentEmailService orderPaymentEmailService;

    @PersistenceContext
    private EntityManager entityManager;

    public AdminPickupService(
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository,
            UserRepository userRepository,
            OrderTimeoutConfig timeoutConfig,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.timeoutConfig = timeoutConfig;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminPickupResponse pickupOrder(
            Long adminId,
            String rawOrderId,
            AdminPickupRequest request
    ) {
        // 1. Kiểm tra dữ liệu đầu vào.
        Long orderId = parseOrderId(rawOrderId);

        if (request == null || request.actualAt() == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        // 2. Kiểm tra ADMIN theo trạng thái hiện tại.
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.FORBIDDEN
                ));

        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        // 3. Khóa đơn để tránh tiếp nhận hoặc hủy đồng thời.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        // 4. Chuẩn hóa hai thời điểm về UTC, chính xác ms.
        LocalDateTime recordedAt =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime actualAt =
                request.actualAt()
                        .withOffsetSameInstant(ZoneOffset.UTC)
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.MILLIS);

        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(
                    ErrorCode.PICKUP_TIME_INVALID
            );
        }

        // 5. Idempotency: tiếp nhận trước đó.
        if (order.getPickedUpAt() != null) {

            if (Objects.equals(
                    order.getPickedUpAt(),
                    actualAt
            )) {
                return buildResponse(order);
            }

            throw new BusinessException(
                    ErrorCode.PICKUP_ALREADY_RECORDED
            );
        }

        // 6. Kiểm tra trạng thái đơn và COD.
        if (order.getStatus() != OrderStatus.PENDING_PICKUP
                || !order.isValidPreDeliveryPaymentState()
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_PICKUP);
        }

        LocalDateTime pickupBase = order.getPickupBaseTime();
        if (actualAt.isBefore(pickupBase)) {
            throw new BusinessException(ErrorCode.PICKUP_TIME_INVALID);
        }
        if (actualAt.isAfter(pickupBase.plusMinutes(timeoutConfig.getPickupDeadlineMinutes()))) {
            throw new BusinessException(ErrorCode.PICKUP_DEADLINE_EXPIRED);
        }

        // 7. Không tiếp nhận khi bài đăng đã bị ADMIN ẩn hoặc người tham gia bị hạn chế.
        if (order.getListing().isAdminHidden()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ADMIN_HIDDEN
            );
        }

        if (order.getBuyer().getStatus() != User.Status.ACTIVE
                || order.getSeller().getStatus() != User.Status.ACTIVE) {

            throw new BusinessException(
                    ErrorCode.PARTICIPANT_NOT_ELIGIBLE
            );
        }

        // 9. Chuẩn hóa ghi chú.
        String note = request.note();

        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) {
                note = null;
            }
        }

        // 10. Ghi nhận tiếp nhận và chuyển sang IN_TRANSIT.
        order.recordPickedUp(actualAt, recordedAt);
        orderRepository.saveAndFlush(order);

        // 11. Ghi sự kiện trong cùng transaction.
        String actualIso =
                actualAt.atOffset(ZoneOffset.UTC).toString();

        String recordedIso =
                recordedAt.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendAdminPickupEvent(
                orderId,
                actualIso,
                recordedIso,
                adminId,
                note,
                recordedAt
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Could not append pickup event: " + orderId
            );
        }

        // Đồng bộ entity sau khi dùng native UPDATE.
        if (entityManager != null) {
            entityManager.refresh(order);
        }

        return buildResponse(order);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminPickupResponse markPickupFailed(
            Long adminId,
            String rawOrderId,
            AdminPickupFailedRequest request
    ) {
        // 1. Kiểm tra dữ liệu đầu vào.
        Long orderId = parseOrderId(rawOrderId);

        if (request == null || request.actualAt() == null || request.reason() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // 2. Kiểm tra ADMIN theo trạng thái hiện tại.
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));

        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        // 3. Khóa đơn trước khi kiểm tra trạng thái.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // 4. Chuẩn hóa hai thời điểm về UTC, chính xác ms.
        LocalDateTime recordedAt =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime actualAt =
                request.actualAt()
                        .withOffsetSameInstant(ZoneOffset.UTC)
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.MILLIS);

        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.PICKUP_TIME_INVALID);
        }

        // 5. Idempotency: cùng ADMIN đã ghi nhận lấy hàng thất bại với cùng lý do.
        if (order.getStatus() == OrderStatus.CANCELED
                && order.getCancelCode() == OrderCancelCode.PICKUP_FAILED) {
            if (order.getCanceledBy() != null
                    && Objects.equals(order.getCanceledBy().getId(), adminId)
                    && Objects.equals(order.getCancelReason(), reason)) {
                return buildResponse(order);
            }
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_PICKUP);
        }

        if (order.getPickedUpAt() != null) {
            throw new BusinessException(ErrorCode.PICKUP_ALREADY_RECORDED);
        }

        // 6. Chỉ chấp nhận đơn đang chờ lấy hàng hợp lệ.
        if (order.getStatus() != OrderStatus.PENDING_PICKUP
                || !order.isValidPreDeliveryPaymentState()
                || order.getCanceledAt() != null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_PICKUP);
        }

        LocalDateTime pickupBase = order.getPickupBaseTime();
        if (actualAt.isBefore(pickupBase)) {
            throw new BusinessException(ErrorCode.PICKUP_TIME_INVALID);
        }

        // 7. Khóa bài đăng theo thứ tự Order -> Listing để giải phóng giao dịch.
        ProductListing listing = listingRepository.findByIdForUpdate(order.getListing().getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Listing not found for order: " + orderId
                ));

        if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
            throw new IllegalStateException(
                    "Inconsistent listing for order: " + orderId
            );
        }

        // 8. Hủy đơn (tự hoàn tiền nếu đơn ONLINE đang HELD) và mở bán lại bài đăng.
        boolean refundedOnline = order.getCodStatus() == CodStatus.HELD;
        order.cancelBeforePickup(
                admin,
                OrderCancelCode.PICKUP_FAILED,
                reason,
                recordedAt
        );
        listing.releaseAfterCancellation();

        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        // 9. Ghi lịch sử giao vận (PICKUP_FAILED + ORDER_CANCELED, kèm COD_REFUNDED nếu hoàn online).
        String actualIso = actualAt.atOffset(ZoneOffset.UTC).toString();
        String recordedIso = recordedAt.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendAdminPickupFailedEvents(
                orderId,
                actualIso,
                recordedIso,
                adminId,
                reason,
                recordedAt
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Could not append pickup failed events: " + orderId
            );
        }

        List<Notification> notifications = new ArrayList<>();
        notifications.add(Notification.pickupFailed(order.getBuyer(), orderId, true));
        notifications.add(Notification.pickupFailed(order.getSeller(), orderId, false));

        if (refundedOnline) {
            int refundUpdated = orderRepository.appendCodRefundedEvent(
                    orderId,
                    order.getBuyer().getId(),
                    order.getCodAmount(),
                    recordedIso,
                    reason,
                    recordedAt
            );
            if (refundUpdated != 1) {
                throw new IllegalStateException(
                        "Could not append COD refunded event: " + orderId
                );
            }
            notifications.add(Notification.onlineOrderRefunded(order.getBuyer(), orderId));
            orderPaymentEmailService.scheduleOnlineOrderRefundedEmail(order, reason);
        }

        notificationRepository.saveAll(notifications);

        if (entityManager != null) {
            entityManager.refresh(order);
        }

        return buildResponse(order);
    }

    private AdminPickupResponse buildResponse(Order order) {

        Long orderId = order.getId();

        // Tái sử dụng truy vấn điều kiện UI của C08/D03.
        List<Object[]> conditions =
                orderRepository.findOrderUiConditions(
                        List.of(orderId)
                );

        if (conditions.size() != 1) {
            throw new IllegalStateException(
                    "Missing conditions for order " + orderId
            );
        }

        Object[] flags = conditions.get(0);

        // Đọc lịch sử hiện tại của đơn.
        List<OrderDetailResponse.ShippingEvent> timeline =
                new ArrayList<>();

        for (Object[] row :
                orderRepository.findShippingTimeline(orderId)) {

            timeline.add(
                    new OrderDetailResponse.ShippingEvent(
                            row[0] == null
                                    ? null : row[0].toString(),
                            parseTime(row[1]),
                            parseTime(row[2]),
                            row[3] == null
                                    ? null : row[3].toString()
                    )
            );
        }

        return new AdminPickupResponse(
                orderId,
                order.getBuyer().getId(),
                order.getSeller().getId(),
                order.getStatus(),
                order.getCodStatus(),
                order.getTransactionPrice(),
                utc(order.getPickedUpAt()),
                utc(order.getDeliveredAt()),
                sqlTrue(flags[2]),
                utc(order.getCreatedAt()),
                utc(order.getUpdatedAt()),
                timeline
        );
    }

    private static Long parseOrderId(String raw) {

        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_ORDER_ID
            );
        }

        try {
            long id = Long.parseLong(raw);

            if (id > 0) {
                return id;
            }

        } catch (NumberFormatException ignored) {
            // Chuyển thành mã lỗi API chuẩn bên dưới.
        }

        throw new BusinessException(
                ErrorCode.INVALID_ORDER_ID
        );
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null
                ? null
                : value.atOffset(ZoneOffset.UTC);
    }

    private static OffsetDateTime parseTime(Object value) {
        return value == null
                ? null
                : OffsetDateTime.parse(
                value.toString()
        ).withOffsetSameInstant(ZoneOffset.UTC);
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
