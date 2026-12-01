
package com.revo.backend.listing.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import com.revo.backend.listing.dto.AdminHideListingRequest;
import com.revo.backend.listing.dto.AdminHideListingResponse;
import com.revo.backend.listing.entity.ListingModeration;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingModerationRepository;
import com.revo.backend.listing.repository.ListingRepository;

import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class AdminListingModerationService {

    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final ListingModerationRepository moderationRepository;
    private final OrderRepository orderRepository;
    private final ListingTransactionEffectService effectService;
    private final NotificationRepository notificationRepository;

    public AdminListingModerationService(
            UserRepository userRepository,
            ListingRepository listingRepository,
            ListingModerationRepository moderationRepository,
            OrderRepository orderRepository,
            ListingTransactionEffectService effectService,
            NotificationRepository notificationRepository
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.moderationRepository = moderationRepository;
        this.orderRepository = orderRepository;
        this.effectService = effectService;
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public AdminHideListingResponse hide(
            Long adminId,
            String rawListingId,
            AdminHideListingRequest request
    ) {
        // 1. Kiểm tra ID.
        Long listingId = parseListingId(rawListingId);

        // 2. Lý do bắt buộc.
        if (request == null
                || request.reason() == null
                || request.reason().isBlank()) {
            throw new BusinessException(
                    ErrorCode.MODERATION_REASON_REQUIRED
            );
        }

        String reason = request.reason().trim();

        // 3. Kiểm tra ADMIN ACTIVE.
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

        // 4. Tìm Order liên quan trước khi khóa.
        // Chỉ một đơn đang xử lý trên mỗi bài.

        List<Long> orderIds =
                orderRepository.findModerationOrderIds(
                        listingId,
                        List.of(
                                OrderStatus.PENDING_PICKUP,
                                OrderStatus.IN_TRANSIT,
                                OrderStatus.DELIVERED,
                                OrderStatus.PENDING_PAYMENT
                        )
                );

        if (orderIds.size() > 1) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }

        // 5. Nếu có Order đang xử lý, khóa Order trước.
        Order order = null;

        if (!orderIds.isEmpty()) {
            order = orderRepository
                    .findByIdForUpdate(orderIds.get(0))
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.MODERATION_CONCURRENT_CHANGE
                    ));
        }

        // 6. Khóa Listing sau Order.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LISTING_NOT_FOUND
                ));

        if (listing.isDeleted()) {
            throw new BusinessException(
                    ErrorCode.LISTING_ALREADY_DELETED
            );
        }

        // Nếu có giao dịch mới xuất hiện trong lúc
        // chuẩn bị khóa Listing, không xử lý thiếu Order.
        if (order == null
                && listing.getStatus()
                == ListingStatus.IN_TRANSACTION) {
            throw new BusinessException(
                    ErrorCode.MODERATION_CONCURRENT_CHANGE
            );
        }

        // 7. Kiểm tra đã ẩn trước đó.
        if (listing.isAdminHidden()) {

            ListingModeration previous = moderationRepository
                    .findTopByListing_IdOrderByCreatedAtDescIdDesc(
                            listingId
                    )
                    .orElseThrow(() -> new IllegalStateException(
                            "Missing moderation history"
                    ));

            if ("HIDE".equals(previous.getAction())
                    && reason.equals(previous.getReason())) {

                return buildResponse(
                        listing,
                        previous,
                        new ListingTransactionEffectService.Effects(
                                0, false, false
                        )
                );
            }

            throw new BusinessException(
                    ErrorCode.LISTING_ALREADY_ADMIN_HIDDEN
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 8. Bật cờ ẩn ADMIN.
        listing.hideByAdmin();

        // 9. Kết thúc yêu cầu và xử lý đơn liên quan.
        String systemReason =
                "Bài đăng bị ADMIN ẩn vì vi phạm.";

        ListingTransactionEffectService.Effects effects =
                effectService.applyLocked(
                        listing,
                        order,
                        systemReason,
                        now
                );

        listingRepository.saveAndFlush(listing);

        // 10. Lưu lịch sử kiểm duyệt.
        ListingModeration moderation =
                moderationRepository.saveAndFlush(
                        ListingModeration.hide(
                                listing,
                                admin,
                                reason,
                                now
                        )
                );

        // 11. Thông báo người bán.
        notificationRepository.save(
                Notification.listingAdminHidden(
                        listing.getSeller(),
                        listingId
                )
        );

        // 12. Trả kết quả.
        return buildResponse(
                listing,
                moderation,
                effects
        );
    }

    private static AdminHideListingResponse buildResponse(
            ProductListing listing,
            ListingModeration moderation,
            ListingTransactionEffectService.Effects effects
    ) {
        return new AdminHideListingResponse(
                listing.getId(),
                listing.getSeller().getId(),
                listing.getTitle(),
                listing.getStatus(),
                listing.getHiddenReasonType(),
                listing.isAdminHidden(),
                listing.isDeleted(),
                new AdminHideListingResponse.CurrentModeration(
                        moderation.getId(),
                        moderation.getAction(),
                        moderation.getReason(),
                        moderation.getAdmin().getId(),
                        moderation.getCreatedAt()
                                .atOffset(ZoneOffset.UTC)
                ),
                effects.endedRequests(),
                effects.canceledOrder(),
                effects.returnShippingPending()
        );
    }

    private static Long parseListingId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_LISTING_ID
            );
        }

        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuẩn hóa lỗi ID.
        }

        throw new BusinessException(
                ErrorCode.INVALID_LISTING_ID
        );
    }
}
