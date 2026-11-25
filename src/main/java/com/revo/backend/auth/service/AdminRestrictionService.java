
package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.CreateRestrictionRequest;
import com.revo.backend.auth.dto.ReleaseRestrictionRequest;
import com.revo.backend.auth.dto.RestrictionResponse;
import com.revo.backend.auth.entity.AccountRestriction;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;

import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminRestrictionService {

    private static final String SYSTEM_REASON =
            "Tài khoản liên quan bị hạn chế hoạt động mua bán.";

    private final UserRepository userRepository;
    private final AccountRestrictionRepository restrictionRepository;
    private final PurchaseRequestRepository requestRepository;
    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final NotificationRepository notificationRepository;

    public AdminRestrictionService(
            UserRepository userRepository,
            AccountRestrictionRepository restrictionRepository,
            PurchaseRequestRepository requestRepository,
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository
    ) {
        this.userRepository = userRepository;
        this.restrictionRepository = restrictionRepository;
        this.requestRepository = requestRepository;
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public RestrictionResponse restrict(
            Long adminId,
            String rawUserId,
            CreateRestrictionRequest request
    ) {
        // 1. Kiểm tra ID và lý do.
        Long targetId = parseUserId(rawUserId);

        if (adminId.equals(targetId)) {
            throw new BusinessException(
                    ErrorCode.CANNOT_RESTRICT_SELF
            );
        }

        if (request == null || request.reason() == null
                || request.reason().trim().isEmpty()) {
            throw new BusinessException(
                    ErrorCode.RESTRICTION_REASON_REQUIRED
            );
        }

        String reason = request.reason().trim();

        // 2. Kiểm tra ADMIN ACTIVE.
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

        // 3. Khóa USER bị hạn chế.
        User target = userRepository
                .findByIdForUpdate(targetId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.USER_NOT_FOUND
                ));

        if (target.getRole() != User.Role.USER
                || target.getStatus()
                == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.INVALID_RESTRICTION_TARGET
            );
        }

        // 4. Không hạn chế trùng.
        if (target.getStatus() == User.Status.RESTRICTED
                || restrictionRepository
                .findByUser_IdAndReleasedAtIsNull(targetId)
                .isPresent()) {
            throw new BusinessException(
                    ErrorCode.USER_ALREADY_RESTRICTED
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        // 5. Chuyển USER thành RESTRICTED.
        target.restrict();
        userRepository.saveAndFlush(target);

        // 6. Tạo lịch sử hạn chế.
        AccountRestriction restriction =
                restrictionRepository.saveAndFlush(
                        AccountRestriction.direct(
                                target, admin, reason, now
                        )
                );

        List<Notification> notifications = new ArrayList<>();

        notifications.add(
                Notification.accountRestricted(
                        target, restriction.getId()
                )
        );

        // 7. Kết thúc các yêu cầu mua PENDING.
        List<Object[]> pendingRows =
                requestRepository
                        .findPendingAffectedByRestriction(targetId);

        for (Object[] row : pendingRows) {
            Long requestId =
                    ((Number) row[0]).longValue();

            Long listingId =
                    ((Number) row[1]).longValue();

            // Khóa Listing -> PurchaseRequest,
            // cùng thứ tự với C05/C06/JOB05.
            ProductListing listing = listingRepository
                    .findByIdForUpdate(listingId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Listing not found: " + listingId
                    ));

            PurchaseRequest purchaseRequest =
                    requestRepository.findByIdForUpdate(requestId)
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Request not found: " + requestId
                                    )
                            );

            if (!listing.getId().equals(
                    purchaseRequest.getListing().getId()
            )) {
                throw new IllegalStateException(
                        "Purchase request/listing mismatch"
                );
            }

            if (purchaseRequest.getStatus()
                    != PurchaseRequestStatus.PENDING) {
                continue;
            }

            boolean related =
                    targetId.equals(
                            purchaseRequest.getBuyer().getId()
                    )
                            || targetId.equals(
                            listing.getSeller().getId()
                    );

            if (!related) {
                continue;
            }

            // PENDING -> ENDED.
            // Không điền respondedAt.
            purchaseRequest.withdraw();

            requestRepository.saveAndFlush(
                    purchaseRequest
            );

            // Thông báo cho người mua và người bán.
            notifications.add(
                    Notification.requestEndedByRestriction(
                            purchaseRequest.getBuyer(),
                            requestId
                    )
            );

            notifications.add(
                    Notification.requestEndedByRestriction(
                            listing.getSeller(),
                            requestId
                    )
            );
        }

        // 8. Tìm đơn cần xử lý sau khi
        // kết thúc yêu cầu mua đang chờ.
        List<Long> orderIds =
                orderRepository.findOrdersAffectedByRestriction(
                        targetId
                );

        for (Long orderId : orderIds) {

            // Đơn hàng: khóa Order trước Listing.
            Order order = orderRepository
                    .findByIdForUpdate(orderId)
                    .orElse(null);

            if (order == null) {
                continue;
            }

            boolean related =
                    targetId.equals(order.getBuyer().getId())
                            || targetId.equals(
                            order.getSeller().getId()
                    );

            if (!related) {
                continue;
            }

            if (order.getStatus()
                    == OrderStatus.PENDING_PICKUP) {

                // Chưa tiếp nhận hàng: hủy ngay.
                if (order.getPickedUpAt() != null
                        || order.getCodStatus()
                        != CodStatus.NOT_COLLECTED) {
                    throw new IllegalStateException(
                            "Invalid pending pickup order: "
                                    + orderId
                    );
                }

                ProductListing listing = listingRepository
                        .findByIdForUpdate(
                                order.getListing().getId()
                        )
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Listing not found for order: "
                                                + orderId
                                )
                        );

                if (listing.getStatus()
                        != ListingStatus.IN_TRANSACTION) {
                    throw new IllegalStateException(
                            "Listing not in transaction: "
                                    + orderId
                    );
                }

                order.cancelBeforePickup(
                        null,
                        SYSTEM_REASON,
                        now
                );

                listing.releaseAfterCancellation();

                orderRepository.saveAndFlush(order);
                listingRepository.saveAndFlush(listing);

                int updated =
                        orderRepository.appendShippingEvent(
                                orderId,
                                "ORDER_CANCELED",
                                isoAt,
                                "SYSTEM",
                                null,
                                SYSTEM_REASON,
                                now
                        );

                if (updated != 1) {
                    throw new IllegalStateException(
                            "Cannot record cancellation: "
                                    + orderId
                    );
                }

                notifications.add(
                        Notification.orderCancellation(
                                order.getBuyer(),
                                orderId,
                                false
                        )
                );

                notifications.add(
                        Notification.orderCancellation(
                                order.getSeller(),
                                orderId,
                                false
                        )
                );

            } else if (order.getStatus()
                    == OrderStatus.IN_TRANSIT) {

                // Đang vận chuyển: bắt buộc chờ
                // D06 xác nhận hàng về người bán.
                if (order.getPickedUpAt() == null
                        || order.getDeliveredAt() != null
                        || order.getCodStatus()
                        != CodStatus.NOT_COLLECTED) {
                    throw new IllegalStateException(
                            "Invalid in-transit order: "
                                    + orderId
                    );
                }

                // Giữ nguyên yêu cầu hủy do người mua
                // nếu C10 đã ghi nhận trước.
                boolean alreadyRequested =
                        !orderRepository
                                .findCancellationRequests(
                                        orderId
                                )
                                .isEmpty();

                if (!alreadyRequested) {
                    int first =
                            orderRepository.appendShippingEvent(
                                    orderId,
                                    "CANCEL_REQUESTED",
                                    isoAt,
                                    "SYSTEM",
                                    null,
                                    SYSTEM_REASON,
                                    now
                            );

                    int second =
                            orderRepository.appendShippingEvent(
                                    orderId,
                                    "RETURN_SHIPPING_STARTED",
                                    isoAt,
                                    "SYSTEM",
                                    null,
                                    SYSTEM_REASON,
                                    now
                            );

                    if (first != 1 || second != 1) {
                        throw new IllegalStateException(
                                "Cannot start return shipping: "
                                        + orderId
                        );
                    }

                    notifications.add(
                            Notification.restrictionReturnShipping(
                                    order.getBuyer(),
                                    orderId
                            )
                    );

                    notifications.add(
                            Notification.restrictionReturnShipping(
                                    order.getSeller(),
                                    orderId
                            )
                    );
                }

                // Order vẫn IN_TRANSIT.
                // COD vẫn NOT_COLLECTED.
            }

            // DELIVERED / COMPLETED / CANCELED / RETURNED
            // không bị thay đổi bởi E07.
        }

        // 9. Ghi thông báo cùng transaction.
        notificationRepository.saveAll(notifications);

        // 10. Trả RestrictionDTO.
        return new RestrictionResponse(
                restriction.getId(),
                target.getId(),
                null,
                restriction.getReason(),
                admin.getId(),
                utc(restriction.getRestrictedAt()),
                true,
                null,
                null,
                null
        );
    }

    private static Long parseUserId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_USER_ID
            );
        }

        try {
            long id = Long.parseLong(raw);

            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuẩn hóa lỗi.
        }

        throw new BusinessException(
                ErrorCode.INVALID_USER_ID
        );
    }

    private static OffsetDateTime utc(
            LocalDateTime value
    ) {
        return value == null
                ? null
                : value.atOffset(ZoneOffset.UTC);
    }


    @Transactional
    public RestrictionResponse release(
            Long adminId,
            String rawRestrictionId,
            ReleaseRestrictionRequest request
    ) {
        // 1. Kiểm tra ID và lý do.
        Long restrictionId = parseRestrictionId(
                rawRestrictionId
        );

        if (request == null
                || request.releaseReason() == null
                || request.releaseReason().isBlank()) {
            throw new BusinessException(
                    ErrorCode.RELEASE_REASON_REQUIRED
            );
        }

        String reason = request.releaseReason().trim();

        // 2. Kiểm tra ADMIN hiện đang ACTIVE.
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

        // 3. Tìm USER của bản ghi hạn chế.
        Long targetId = restrictionRepository
                .findUserIdByRestrictionId(restrictionId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESTRICTION_NOT_FOUND
                ));

        // 4. Khóa USER trước.
        User target = userRepository
                .findByIdForUpdate(targetId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESTRICTION_NOT_FOUND
                ));

        // 5. Khóa AccountRestriction sau USER.
        AccountRestriction restriction =
                restrictionRepository
                        .findByIdForUpdate(restrictionId)
                        .orElseThrow(() -> new BusinessException(
                                ErrorCode.RESTRICTION_NOT_FOUND
                        ));

        if (!target.getId().equals(
                restriction.getUser().getId()
        )) {
            throw new BusinessException(
                    ErrorCode.RESTRICTION_STATE_CONFLICT
            );
        }

        // 6. Xử lý retry nếu hạn chế đã được gỡ.
        if (!restriction.isActive()) {

            if (reason.equals(
                    restriction.getReleaseReason()
            )) {
                // Retry cùng lý do:
                // giữ nguyên releasedBy, releasedAt.
                // Không gửi thêm thông báo.
                return buildRestrictionResponse(
                        restriction
                );
            }

            throw new BusinessException(
                    ErrorCode.RESTRICTION_ALREADY_RELEASED
            );
        }

        // 7. Hạn chế đang hiệu lực phải tương ứng
        // với trạng thái RESTRICTED của USER.
        if (target.getRole() != User.Role.USER
                || target.getStatus()
                != User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.RESTRICTION_STATE_CONFLICT
            );
        }

        // 8. Bắt buộc kiểm tra USER_REPORT đang PENDING.
        // ORDER_COMPLAINT không chặn gỡ hạn chế.
        long pendingReports =
                restrictionRepository
                        .countPendingUserReports(targetId);

        if (pendingReports > 0) {
            throw new BusinessException(
                    ErrorCode.PENDING_USER_REPORTS_EXIST
            );
        }

        // 9. Backend tạo thời điểm gỡ.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 10. Gỡ hạn chế.
        restriction.release(
                admin,
                reason,
                now
        );

        // USER: RESTRICTED -> ACTIVE.
        target.releaseRestriction();

        // 11. Lưu trong cùng transaction.
        restrictionRepository.saveAndFlush(
                restriction
        );

        userRepository.saveAndFlush(target);

        // 12. Thông báo USER một lần.
        notificationRepository.save(
                Notification.accountRestrictionReleased(
                        target,
                        restrictionId
                )
        );

        // 13. Không khôi phục đơn/yêu cầu mua cũ.
        return buildRestrictionResponse(
                restriction
        );
    }

    private static RestrictionResponse buildRestrictionResponse(
            AccountRestriction restriction
    ) {
        return new RestrictionResponse(
                restriction.getId(),
                restriction.getUser().getId(),
                restriction.getReportId(),
                restriction.getReason(),

                restriction.getRestrictedBy().getId(),
                utc(restriction.getRestrictedAt()),

                restriction.isActive(),

                restriction.getReleasedBy() == null
                        ? null
                        : restriction.getReleasedBy().getId(),

                utc(restriction.getReleasedAt()),
                restriction.getReleaseReason()
        );
    }


    private static Long parseRestrictionId(String raw) {
        if (raw == null
                || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_RESTRICTION_ID
            );
        }

        try {
            long id = Long.parseLong(raw);

            if (id > 0) {
                return id;
            }

        } catch (NumberFormatException ignored) {
            // Chuyển thành lỗi API chuẩn.
        }

        throw new BusinessException(
                ErrorCode.INVALID_RESTRICTION_ID
        );
    }

}
