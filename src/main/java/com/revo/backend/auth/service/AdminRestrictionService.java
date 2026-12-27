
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
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;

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
    private final PaymentTransactionRepository txRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;

    public AdminRestrictionService(
            UserRepository userRepository,
            AccountRestrictionRepository restrictionRepository,
            PurchaseRequestRepository requestRepository,
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository,
            PaymentTransactionRepository txRepository,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.userRepository = userRepository;
        this.restrictionRepository = restrictionRepository;
        this.requestRepository = requestRepository;
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
        this.txRepository = txRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    public record ReportRestrictionResult(
            String effect,
            Long restrictionId
    ) {}

    /**
     * Được gọi từ E05 (trong cùng transaction giải quyết report) khi ADMIN chọn RESTRICT_USER.
     * Nếu user đã bị hạn chế sẵn: không tạo restriction mới, không kích hoạt lại FR-040.
     */
    public ReportRestrictionResult applyRestrictionFromReport(
            User admin,
            Long targetUserId,
            Long reportId,
            String reason,
            LocalDateTime now
    ) {
        if (admin.getId().equals(targetUserId)) {
            throw new BusinessException(ErrorCode.CANNOT_RESTRICT_SELF);
        }

        // Khóa bản ghi tài khoản mục tiêu để đồng bộ với E07/E08
        User target = userRepository
                .findByIdForUpdate(targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (target.getRole() != User.Role.USER
                || !target.isEmailVerified()
                || target.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.INVALID_RESTRICTION_TARGET);
        }

        // Nếu tài khoản đã có hạn chế hiệu lực, giữ nguyên bản ghi cũ và không nhân đôi tác động
        Optional<AccountRestriction> existingActive =
                restrictionRepository.findByUser_IdAndReleasedAtIsNull(targetUserId);
        if (target.getStatus() == User.Status.RESTRICTED || existingActive.isPresent()) {
            Long existingId = existingActive.map(AccountRestriction::getId).orElse(null);
            return new ReportRestrictionResult("ALREADY_ACTIVE", existingId);
        }

        AccountRestriction created = executeRestrictionLocked(
                admin,
                target,
                reportId,
                reason,
                now
        );
        return new ReportRestrictionResult("CREATED", created.getId());
    }

    /**
     * Lõi thực thi hạn chế tài khoản + FR-040 (dùng chung cho cả E05 và E07).
     * Yêu cầu caller đã khóa bản ghi target (findByIdForUpdate) trong transaction hiện hành.
     */
    private AccountRestriction executeRestrictionLocked(
            User admin,
            User target,
            Long reportId,
            String reason,
            LocalDateTime now
    ) {
        Long targetId = target.getId();
        String isoAt = now.atOffset(ZoneOffset.UTC).toString();

        target.restrict();
        userRepository.saveAndFlush(target);

        AccountRestriction restriction = restrictionRepository.saveAndFlush(
                reportId == null
                        ? AccountRestriction.direct(target, admin, reason, now)
                        : AccountRestriction.fromReport(target, reportId, admin, reason, now)
        );

        List<Notification> notifications = new ArrayList<>();
        notifications.add(
                Notification.accountRestricted(target, restriction.getId())
        );

        // 1. Xử lý các đơn đang mở liên quan theo FR-040 TRƯỚC
        //    (duy trì thứ tự khóa Order -> Listing -> PaymentTransaction toàn hệ thống, tránh deadlock với Listing -> Order)
        List<Long> orderIds = orderRepository.findOrdersAffectedByRestriction(targetId);
        for (Long orderId : orderIds) {
            Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
            if (order == null) {
                continue;
            }
            boolean related = targetId.equals(order.getBuyer().getId())
                    || targetId.equals(order.getSeller().getId());
            if (!related) {
                continue;
            }

            if (order.getStatus() == OrderStatus.PENDING_PAYMENT
                    || order.getStatus() == OrderStatus.PENDING_PICKUP) {
                boolean wasPendingPayment = order.getStatus() == OrderStatus.PENDING_PAYMENT;
                boolean invalidPaymentState = wasPendingPayment
                        ? order.getCodStatus() != CodStatus.NOT_COLLECTED
                        : !order.isValidPreDeliveryPaymentState();
                if (order.getPickedUpAt() != null || invalidPaymentState) {
                    throw new IllegalStateException("Invalid order before pickup: " + orderId);
                }

                ProductListing listing = listingRepository
                        .findByIdForUpdate(order.getListing().getId())
                        .orElseThrow(() -> new IllegalStateException(
                                "Listing not found for order: " + orderId
                        ));
                if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
                    throw new IllegalStateException("Listing not in transaction: " + orderId);
                }

                boolean refundedOnline = order.getCodStatus() == CodStatus.HELD;
                order.cancelBeforePickup(null, OrderCancelCode.USER_RESTRICTED, SYSTEM_REASON, now);
                listing.releaseAfterCancellation();
                orderRepository.saveAndFlush(order);
                listingRepository.saveAndFlush(listing);

                if (wasPendingPayment) {
                    txRepository.expirePendingByOrderId(orderId);
                }

                int updated = orderRepository.appendShippingEvent(
                        orderId,
                        "ORDER_CANCELED",
                        isoAt,
                        "SYSTEM",
                        null,
                        SYSTEM_REASON,
                        now
                );
                if (updated != 1) {
                    throw new IllegalStateException("Cannot record cancellation: " + orderId);
                }

                if (refundedOnline) {
                    orderRepository.appendCodRefundedEvent(
                            orderId,
                            order.getBuyer().getId(),
                            order.getCodAmount(),
                            isoAt,
                            SYSTEM_REASON,
                            now
                    );
                    notifications.add(Notification.onlineOrderRefunded(order.getBuyer(), orderId));
                    orderPaymentEmailService.scheduleOnlineOrderRefundedEmail(order, SYSTEM_REASON);
                }

                notifications.add(
                        Notification.orderCancellation(order.getBuyer(), orderId, false)
                );
                notifications.add(
                        Notification.orderCancellation(order.getSeller(), orderId, false)
                );
            } else if (order.getStatus() == OrderStatus.IN_TRANSIT) {
                if (order.getPickedUpAt() == null
                        || order.getDeliveredAt() != null
                        || !order.isValidPreDeliveryPaymentState()) {
                    throw new IllegalStateException("Invalid in-transit order: " + orderId);
                }

                boolean alreadyRequested = !orderRepository
                        .findCancellationRequests(orderId)
                        .isEmpty();
                if (!alreadyRequested) {
                    int first = orderRepository.appendCancelRequestedEvent(
                            orderId,
                            isoAt,
                            "SYSTEM",
                            null,
                            SYSTEM_REASON,
                            OrderCancelCode.USER_RESTRICTED.name(),
                            now
                    );
                    int second = orderRepository.appendShippingEvent(
                            orderId,
                            "RETURN_SHIPPING_STARTED",
                            isoAt,
                            "SYSTEM",
                            null,
                            SYSTEM_REASON,
                            now
                    );
                    if (first != 1 || second != 1) {
                        throw new IllegalStateException("Cannot start return shipping: " + orderId);
                    }

                    notifications.add(
                            Notification.restrictionReturnShipping(order.getBuyer(), orderId)
                    );
                    notifications.add(
                            Notification.restrictionReturnShipping(order.getSeller(), orderId)
                    );
                }
            }
        }

        // 2. Sau khi xử lý đơn hàng mới chấm dứt toàn bộ yêu cầu mua PENDING (khóa Listing -> PurchaseRequest)
        List<Object[]> pendingRows =
                requestRepository.findPendingAffectedByRestriction(targetId);
        for (Object[] row : pendingRows) {
            Long requestId = ((Number) row[0]).longValue();
            Long listingId = ((Number) row[1]).longValue();

            ProductListing listing = listingRepository
                    .findByIdForUpdate(listingId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Listing not found: " + listingId
                    ));
            PurchaseRequest purchaseRequest = requestRepository
                    .findByIdForUpdate(requestId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Request not found: " + requestId
                    ));

            if (!listing.getId().equals(purchaseRequest.getListing().getId())) {
                throw new IllegalStateException("Purchase request/listing mismatch");
            }
            if (purchaseRequest.getStatus() != PurchaseRequestStatus.PENDING) {
                continue;
            }
            boolean related = targetId.equals(purchaseRequest.getBuyer().getId())
                    || targetId.equals(listing.getSeller().getId());
            if (!related) {
                continue;
            }

            if (now.isAfter(purchaseRequest.getExpiresAt())) {
                // Yêu cầu đã quá hạn trước thời điểm hạn chế: chốt EXPIRED thay vì ENDED và không gửi thông báo nhầm
                purchaseRequest.expire();
                requestRepository.saveAndFlush(purchaseRequest);
                continue;
            }

            purchaseRequest.withdraw();
            requestRepository.saveAndFlush(purchaseRequest);

            notifications.add(
                    Notification.requestEndedByRestriction(purchaseRequest.getBuyer(), requestId)
            );
            notifications.add(
                    Notification.requestEndedByRestriction(listing.getSeller(), requestId)
            );
        }

        notificationRepository.saveAll(notifications);
        return restriction;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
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
        if (reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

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
                || !target.isEmailVerified()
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

        AccountRestriction restriction =
                executeRestrictionLocked(admin, target, null, reason, now);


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


    @Transactional(isolation = Isolation.READ_COMMITTED)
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
        if (reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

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
