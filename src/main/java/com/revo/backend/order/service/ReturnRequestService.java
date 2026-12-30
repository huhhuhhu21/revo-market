
package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.media.service.MediaService.ReturnEvidenceTicket;

import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.ReturnRequestResponse;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnRequest;

import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import com.revo.backend.order.dto.ReturnRequestLookupResponse;
import com.revo.backend.order.entity.ReturnStatus;

import com.revo.backend.order.dto.ApproveReturnRequest;
import com.revo.backend.order.dto.AdminReturnHandoverFailedRequest;
import com.revo.backend.order.dto.AdminReturnHandoverRequest;
import com.revo.backend.order.dto.SellerReturnResponseRequest;
import com.revo.backend.order.entity.SellerReturnAction;

import java.util.Locale;
import java.util.Objects;

import org.springframework.transaction.annotation.Isolation;

import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;

import com.revo.backend.order.dto.AdminReturnReceiptRequest;
import com.revo.backend.order.dto.AdminReturnReceiptResponse;

import com.revo.backend.order.dto.RejectReturnRequest;


@Service
public class ReturnRequestService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final MediaService mediaService;
    private final ListingRepository listingRepository;
    private final OrderTimeoutConfig timeoutConfig;

    public ReturnRequestService(
            OrderRepository orderRepository,
            ReturnRequestRepository returnRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            MediaService mediaService,
            ListingRepository listingRepository,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.returnRepository = returnRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
        this.mediaService = mediaService;
        this.listingRepository = listingRepository;
        this.timeoutConfig = timeoutConfig;
    }

    public record CreateResult(
            ReturnRequestResponse response,
            boolean created
    ) {}

    @Transactional
    public CreateResult create(
            Long currentUserId,
            String rawOrderId,
            CreateReturnRequest request
    ) {
        // 1. Kiểm tra request và ID đơn.
        Long orderId = parseOrderId(rawOrderId);

        if (request == null
                || request.reason() == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        String reason = request.reason().trim();

        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        List<CreateReturnRequest.EvidenceImage> rawImages =
                request.evidenceImages() == null ? List.of() : request.evidenceImages();
        String rawVideoToken = trimToNull(request.evidenceVideoUploadToken());
        // Phải có ít nhất 1 ảnh HOẶC 1 video bằng chứng; tối đa 5 ảnh.
        if (rawImages.size() > 5 || (rawImages.isEmpty() && rawVideoToken == null)) {
            throw new BusinessException(
                    ErrorCode.INVALID_RETURN_EVIDENCE
            );
        }

        // 2. Khóa đơn để tránh tạo trùng hoặc tranh chấp
        // với các tác vụ thay đổi trạng thái/COD.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        // 3. Người ngoài giao dịch nhận 404 để che sự tồn tại đơn; chỉ seller của đơn nhận 403.
        boolean isBuyer = order.getBuyer().getId().equals(currentUserId);
        boolean isSeller = order.getSeller().getId().equals(currentUserId);
        if (!isBuyer && !isSeller) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_FOUND
            );
        }
        if (!isBuyer) {
            throw new BusinessException(
                    ErrorCode.ONLY_BUYER_CAN_RETURN
            );
        }

        // 4. Kiểm tra tài khoản.
        User buyer = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (buyer.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        // 5. Xử lý yêu cầu đã tồn tại trước khi kiểm tra
        // thời hạn hoặc sự tồn tại của ảnh tạm trên R2.
        ReturnRequest existing =
                returnRepository.findByOrder_Id(orderId)
                        .orElse(null);

        if (existing != null) {
            List<String> submittedKeys = validateOptionalTickets(
                    rawImages,
                    currentUserId,
                    orderId,
                    false
            ).stream()
                    .map(ReturnEvidenceTicket::destinationKey)
                    .toList();
            String submittedVideoKey = rawVideoToken == null
                    ? null
                    : mediaService.validateReturnEvidenceVideoTicket(
                            rawVideoToken,
                            currentUserId,
                            orderId,
                            false
                    ).destinationKey();

            List<String> existingKeys = existing.getEvidenceImages() == null
                    ? List.of()
                    : existing.getEvidenceImages();

            if (existing.getReason().equals(reason)
                    && Objects.equals(existingKeys, submittedKeys)
                    && Objects.equals(existing.getEvidenceVideoUrl(), submittedVideoKey)) {

                // Retry cùng payload: không ghi dữ liệu mới.
                return new CreateResult(
                        buildResponse(existing),
                        false
                );
            }

            throw new BusinessException(
                    ErrorCode.RETURN_REQUEST_ALREADY_EXISTS
            );
        }

        // 6. Cho phép tài khoản đã xác thực email (kể cả RESTRICTED) tạo yêu cầu trả hàng cho đơn hợp lệ.
        if (!buyer.isEmailVerified()
                || buyer.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        // 7. Kiểm tra trạng thái đơn và COD.
        if ((order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.COMPLETED)
                || order.getDeliveredAt() == null
                || order.getCodStatus() != CodStatus.HELD) {

            throw new BusinessException(
                    ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 8. Kiểm tra hạn 48 giờ tính từ mốc hệ thống ghi nhận giao hàng (fallback deliveredAt).
        // Đúng mốc deadline vẫn hợp lệ.
        LocalDateTime windowBase = order.getReturnWindowBaseTime();
        if (windowBase == null) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN
            );
        }

        LocalDateTime deadline =
                windowBase.plusMinutes(
                        timeoutConfig.getReturnWindowMinutes()
                );

        if (now.isAfter(deadline)) {
            throw new BusinessException(
                    ErrorCode.RETURN_REQUEST_WINDOW_EXPIRED
            );
        }

        if (now.isBefore(order.getDeliveredAt())) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN
            );
        }

        // 10. Xác thực tất cả ảnh và video bằng chứng trước khi sử dụng.
        List<ReturnEvidenceTicket> tickets =
                validateOptionalTickets(
                        rawImages,
                        currentUserId,
                        orderId,
                        true
                );
        ReturnEvidenceTicket videoTicket = rawVideoToken == null
                ? null
                : mediaService.validateReturnEvidenceVideoTicket(
                        rawVideoToken,
                        currentUserId,
                        orderId,
                        true
                );

        List<String> evidenceKeys = tickets.stream()
                .map(ReturnEvidenceTicket::destinationKey)
                .toList();
        String evidenceVideoKey = videoTicket == null ? null : videoTicket.destinationKey();

        // 11. Tạo return_requests ở trạng thái PENDING_SELLER_RESPONSE (chờ người bán phản hồi trong 24h).
        ReturnRequest created = ReturnRequest.create(
                order,
                buyer,
                reason,
                evidenceKeys,
                evidenceVideoKey,
                now,
                timeoutConfig.getReturnSellerResponseMinutes()
        );

        created = returnRepository.saveAndFlush(created);

        // 12. Chuyển ảnh và video (nếu có) từ staging sang khu vực
        // lưu bằng chứng riêng tư trên Cloudflare R2.
        for (ReturnEvidenceTicket ticket : tickets) {
            mediaService.promoteReturnEvidence(ticket);
        }
        if (videoTicket != null) {
            mediaService.promoteReturnEvidenceVideo(videoTicket);
        }

        // 13. Ghi sự kiện lịch sử trong cùng transaction.
        String isoAt = now.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendReturnRequestedEvent(
                orderId,
                created.getId(),
                currentUserId,
                isoAt,
                now
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot record return event for order "
                            + orderId
            );
        }

        // 14. Chỉ gửi thông báo cho người bán phản hồi; chưa thông báo ADMIN tại bước D01.
        String responseDuration = OrderTimeoutConfig.formatDuration(
                timeoutConfig.getReturnSellerResponseMinutes()
        );
        notificationRepository.save(
                Notification.returnRequestReceivedForSeller(
                        order.getSeller(),
                        created.getId(),
                        responseDuration
                )
        );

        // Không thay đổi orders.status hoặc cod_status.
        return new CreateResult(
                buildResponse(created),
                true
        );
    }

    /**
     * D01b - Người bán phản hồi yêu cầu trả hàng (AGREE hoặc DISPUTE) trong cửa sổ 24h.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnRequestResponse respondBySeller(
            Long currentUserId,
            String rawOrderId,
            SellerReturnResponseRequest request
    ) {
        // 1. Kiểm tra ID đơn và hành động phản hồi.
        Long orderId = parseOrderId(rawOrderId);
        if (request == null || request.action() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        SellerReturnAction action;
        try {
            action = SellerReturnAction.valueOf(
                    request.action().trim().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_SELLER_RETURN_ACTION);
        }

        // 2. Chuẩn hóa nội dung phản hồi và ràng buộc ảnh đính kèm theo từng action.
        String responseText = request.response() == null
                ? null
                : request.response().trim();
        if (responseText != null && responseText.isEmpty()) {
            responseText = null;
        }
        if (responseText != null && responseText.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        List<CreateReturnRequest.EvidenceImage> rawImages = request.evidenceImages();
        String rawVideoToken = trimToNull(request.evidenceVideoUploadToken());
        if (action == SellerReturnAction.DISPUTE) {
            if (responseText == null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
            if (rawImages != null && rawImages.size() > 5) {
                throw new BusinessException(ErrorCode.INVALID_RETURN_EVIDENCE);
            }
        } else {
            if ((rawImages != null && !rawImages.isEmpty()) || rawVideoToken != null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
        }

        // 3. Khóa Order trước -> ReturnRequest sau để tránh deadlock với D01/D08/D09/Cron.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // 4. Kiểm tra quyền: người ngoài nhận 404, người mua nhận 403; cho phép cả seller ACTIVE và RESTRICTED.
        boolean isBuyer = order.getBuyer().getId().equals(currentUserId);
        boolean isSeller = order.getSeller().getId().equals(currentUserId);
        if (!isBuyer && !isSeller) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!isSeller) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        User seller = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (seller.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!seller.isEmailVerified()
                || seller.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }

        ReturnRequest found = returnRepository.findByOrder_Id(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RETURN_REQUEST_NOT_FOUND));
        ReturnRequest returnRequest = returnRepository.findByIdForUpdate(found.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RETURN_REQUEST_NOT_FOUND));

        // 5. Idempotency khi người bán đã phản hồi trước đó.
        if (returnRequest.getSellerRespondedAt() != null) {
            List<String> submittedKeys = (rawImages == null || rawImages.isEmpty())
                    ? List.of()
                    : validateOptionalTickets(rawImages, currentUserId, orderId, false)
                            .stream()
                            .map(ReturnEvidenceTicket::destinationKey)
                            .toList();
            String submittedVideoKey = rawVideoToken == null
                    ? null
                    : mediaService.validateReturnEvidenceVideoTicket(
                            rawVideoToken,
                            currentUserId,
                            orderId,
                            false
                    ).destinationKey();
            List<String> existingKeys = returnRequest.getSellerEvidenceImages() == null
                    ? List.of()
                    : returnRequest.getSellerEvidenceImages();

            if (returnRequest.getSellerResponseAction() == action
                    && Objects.equals(returnRequest.getSellerResponse(), responseText)
                    && Objects.equals(existingKeys, submittedKeys)
                    && Objects.equals(returnRequest.getSellerEvidenceVideoUrl(), submittedVideoKey)) {
                return buildResponse(returnRequest, false, true);
            }
            throw new BusinessException(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED);
        }

        // 6. Kiểm tra trạng thái và thời hạn phản hồi của người bán.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        if (returnRequest.getStatus() != ReturnStatus.PENDING_SELLER_RESPONSE
                || returnRequest.getSellerResponseDeadline() == null
                || now.isAfter(returnRequest.getSellerResponseDeadline())) {
            throw new BusinessException(ErrorCode.RETURN_SELLER_RESPONSE_CLOSED);
        }

        // 7. Kiểm tra đơn hàng và COD vẫn đủ điều kiện trả hàng.
        if ((order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.COMPLETED)
                || order.getDeliveredAt() == null
                || order.getCodStatus() != CodStatus.HELD) {
            throw new BusinessException(ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN);
        }

        String isoAt = now.atOffset(ZoneOffset.UTC).toString();

        // 8. Nhánh AGREE: bỏ qua bước ADMIN duyệt, chuyển thẳng sang AWAITING_HANDOVER.
        if (action == SellerReturnAction.AGREE) {
            returnRequest.sellerAgree(
                    responseText,
                    now,
                    timeoutConfig.getReturnHandoverMinutes()
            );
            returnRepository.saveAndFlush(returnRequest);

            int updated = orderRepository.appendReturnSellerAgreedEvent(
                    orderId,
                    returnRequest.getId(),
                    currentUserId,
                    isoAt,
                    responseText,
                    now
            );
            if (updated != 1) {
                throw new IllegalStateException("Cannot append RETURN_SELLER_AGREED event");
            }

            String handoverDuration = OrderTimeoutConfig.formatDuration(
                    timeoutConfig.getReturnHandoverMinutes()
            );
            notificationRepository.save(
                    Notification.returnSellerAgreed(
                            order.getBuyer(),
                            returnRequest.getId(),
                            handoverDuration
                    )
            );
        } else {
            // 9. Nhánh DISPUTE: xác thực/promote ảnh và video (nếu có), chuyển PENDING để ADMIN xử lý.
            List<ReturnEvidenceTicket> tickets = (rawImages == null || rawImages.isEmpty())
                    ? List.of()
                    : validateOptionalTickets(rawImages, currentUserId, orderId, true);
            ReturnEvidenceTicket sellerVideoTicket = rawVideoToken == null
                    ? null
                    : mediaService.validateReturnEvidenceVideoTicket(
                            rawVideoToken,
                            currentUserId,
                            orderId,
                            true
                    );
            List<String> evidenceKeys = tickets.stream()
                    .map(ReturnEvidenceTicket::destinationKey)
                    .toList();
            String sellerVideoKey = sellerVideoTicket == null ? null : sellerVideoTicket.destinationKey();

            returnRequest.sellerDispute(responseText, evidenceKeys, sellerVideoKey, now);
            returnRepository.saveAndFlush(returnRequest);

            for (ReturnEvidenceTicket ticket : tickets) {
                mediaService.promoteReturnEvidence(ticket);
            }
            if (sellerVideoTicket != null) {
                mediaService.promoteReturnEvidenceVideo(sellerVideoTicket);
            }

            int updated = orderRepository.appendReturnSellerDisputedEvent(
                    orderId,
                    returnRequest.getId(),
                    currentUserId,
                    isoAt,
                    responseText,
                    now
            );
            if (updated != 1) {
                throw new IllegalStateException("Cannot append RETURN_SELLER_DISPUTED event");
            }

            List<Notification> notifications = new ArrayList<>();
            notifications.add(
                    Notification.returnSellerDisputed(
                            order.getBuyer(),
                            returnRequest.getId()
                    )
            );
            List<User> admins = userRepository.findAllByRoleAndStatus(
                    User.Role.ADMIN,
                    User.Status.ACTIVE
            );
            for (User admin : admins) {
                notifications.add(
                        Notification.returnRequestReceived(
                                admin,
                                returnRequest.getId(),
                                true
                        )
                );
            }
            notificationRepository.saveAll(notifications);
        }

        // 10. Trả DTO với góc nhìn người bán.
        return buildResponse(returnRequest, false, true);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private List<ReturnEvidenceTicket> validateOptionalTickets(
            List<CreateReturnRequest.EvidenceImage> images,
            Long userId,
            Long orderId,
            boolean checkStorage
    ) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        if (images.size() > 5) {
            throw new BusinessException(ErrorCode.INVALID_RETURN_EVIDENCE);
        }

        List<ReturnEvidenceTicket> tickets = new ArrayList<>(images.size());
        for (CreateReturnRequest.EvidenceImage image : images) {
            if (image == null
                    || image.uploadToken() == null
                    || image.uploadToken().isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_RETURN_EVIDENCE);
            }
            tickets.add(
                    mediaService.validateReturnEvidenceTicket(
                            image.uploadToken(),
                            userId,
                            orderId,
                            checkStorage
                    )
            );
        }

        List<String> keys = tickets.stream()
                .map(ReturnEvidenceTicket::destinationKey)
                .toList();
        if (new HashSet<>(keys).size() != keys.size()) {
            throw new BusinessException(ErrorCode.INVALID_RETURN_EVIDENCE);
        }

        return tickets;
    }


    private ReturnRequestResponse buildResponse(
            ReturnRequest returnRequest
    ) {
        // D01 luôn trả response cho người mua.
        return buildResponse(returnRequest, false, false, null);
    }

    private ReturnRequestResponse buildResponse(
            ReturnRequest returnRequest,
            boolean isAdmin,
            boolean isSeller
    ) {
        return buildResponse(returnRequest, isAdmin, isSeller, null);
    }

    private ReturnRequestResponse buildResponse(
            ReturnRequest returnRequest,
            boolean isAdmin,
            boolean isSeller,
            Long shipperViewerId
    ) {
        // Chỉ tạo URL ảnh sau khi đã kiểm tra quyền; phòng thủ null-check danh sách bằng chứng.
        List<String> rawEvidenceImages = returnRequest.getEvidenceImages();
        List<String> imageUrls = rawEvidenceImages == null
                ? List.of()
                : rawEvidenceImages
                        .stream()
                        .map(mediaService::presignReturnEvidenceUrl)
                        .filter(Objects::nonNull)
                        .toList();

        List<String> rawSellerEvidenceImages = returnRequest.getSellerEvidenceImages();
        List<String> sellerImageUrls = rawSellerEvidenceImages == null || rawSellerEvidenceImages.isEmpty()
                ? List.of()
                : rawSellerEvidenceImages
                        .stream()
                        .map(mediaService::presignReturnEvidenceUrl)
                        .filter(Objects::nonNull)
                        .toList();

        ReturnStatus status = returnRequest.getStatus();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        boolean sellerWindowOpen =
                status == ReturnStatus.PENDING_SELLER_RESPONSE
                        && returnRequest.getSellerRespondedAt() == null
                        && returnRequest.getSellerResponseDeadline() != null
                        && !now.isAfter(returnRequest.getSellerResponseDeadline());

        boolean sellerWindowExpired =
                status == ReturnStatus.PENDING_SELLER_RESPONSE
                        && returnRequest.getSellerResponseDeadline() != null
                        && now.isAfter(returnRequest.getSellerResponseDeadline());

        boolean canSellerRespond = isSeller && sellerWindowOpen;

        // Cờ duyệt/từ chối dành cho ADMIN; cờ nhận hàng trả & trả về shop dành riêng cho SHIPPER.
        boolean canApprove =
                isAdmin && (status == ReturnStatus.PENDING || sellerWindowExpired);

        boolean canReject =
                isAdmin && (status == ReturnStatus.PENDING || sellerWindowExpired);

        Long returnShipperId = returnRequest.getReturnShipper() == null
                ? null
                : returnRequest.getReturnShipper().getId();

        boolean isShipperViewer = shipperViewerId != null;

        boolean canRecordHandover =
                isShipperViewer
                        && status == ReturnStatus.AWAITING_HANDOVER
                        && returnShipperId == null
                        && returnRequest.getReturnDeadline() != null
                        && !now.isAfter(returnRequest.getReturnDeadline());

        boolean canRecordReceipt =
                isShipperViewer
                        && status == ReturnStatus.RETURNING
                        && Objects.equals(returnShipperId, shipperViewerId);

        // ID ADMIN xử lý chỉ trả cho ADMIN.
        Long processedBy =
                isAdmin && returnRequest.getProcessedBy() != null
                        ? returnRequest.getProcessedBy().getId()
                        : null;

        String evidenceVideoUrl = mediaService.presignReturnEvidenceVideoUrl(
                returnRequest.getEvidenceVideoUrl()
        );
        String sellerEvidenceVideoUrl = mediaService.presignReturnEvidenceVideoUrl(
                returnRequest.getSellerEvidenceVideoUrl()
        );

        return new ReturnRequestResponse(
                returnRequest.getId(),
                returnRequest.getOrder().getId(),
                returnRequest.getBuyer().getId(),
                returnRequest.getReason(),
                imageUrls,
                evidenceVideoUrl,
                status,
                utc(returnRequest.getCreatedAt()),
                processedBy,
                returnShipperId,
                utc(returnRequest.getProcessedAt()),
                returnRequest.getAdminReason(),
                utc(returnRequest.getReturnDeadline()),
                utc(returnRequest.getHandedOverAt()),
                utc(returnRequest.getReturnedAt()),
                returnRequest.getSellerResponseAction(),
                returnRequest.getSellerResponse(),
                sellerImageUrls,
                sellerEvidenceVideoUrl,
                utc(returnRequest.getSellerRespondedAt()),
                utc(returnRequest.getSellerResponseDeadline()),
                canSellerRespond,
                canApprove,
                canReject,
                canRecordHandover,
                canRecordReceipt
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
            // Trả mã lỗi chuẩn bên dưới.
        }

        throw new BusinessException(
                ErrorCode.INVALID_ORDER_ID
        );
    }

    private static OffsetDateTime utc(
            LocalDateTime value
    ) {
        return value == null
                ? null
                : value.atOffset(ZoneOffset.UTC);
    }


    @Transactional(readOnly = true)
    public ReturnRequestLookupResponse getForOrder(
            Long currentUserId,
            String rawOrderId
    ) {
        // 1. Kiểm tra mã đơn.
        Long orderId = parseOrderId(rawOrderId);

        // 2. Tìm đơn hàng.
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        // 3. Kiểm tra tài khoản đang đăng nhập.
        User currentUser = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        // 4. ADMIN và SHIPPER phải đang ACTIVE.
        boolean isAdmin =
                currentUser.getRole() == User.Role.ADMIN
                        && currentUser.getStatus() == User.Status.ACTIVE;

        boolean isShipper =
                currentUser.getRole() == User.Role.SHIPPER
                        && currentUser.getStatus() == User.Status.ACTIVE;

        // 5. Kiểm tra người mua hoặc người bán.
        // USER bị RESTRICTED vẫn được xem đơn cũ.
        boolean isParticipant =
                currentUser.getRole() == User.Role.USER
                        && (
                        order.getBuyer().getId()
                                .equals(currentUserId)
                                || order.getSeller().getId()
                                .equals(currentUserId)
                );

        // 6. Người không có quyền nhận 404.
        if (!isAdmin && !isParticipant && !isShipper) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_FOUND
            );
        }

        // 7. Tìm yêu cầu trả hàng.
        ReturnRequest returnRequest =
                returnRepository.findByOrder_Id(orderId)
                        .orElse(null);

        if (isShipper) {
            boolean visibleToShipper = returnRequest != null
                    && ((returnRequest.getStatus() == ReturnStatus.AWAITING_HANDOVER
                            && returnRequest.getReturnShipper() == null)
                        || (returnRequest.getReturnShipper() != null
                            && returnRequest.getReturnShipper().getId().equals(currentUserId)));
            if (!visibleToShipper) {
                throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
            }
            return new ReturnRequestLookupResponse(
                    buildResponse(returnRequest, false, false, currentUserId)
            );
        }

        // 8. Đơn chưa có yêu cầu trả hàng.
        if (returnRequest == null) {
            return new ReturnRequestLookupResponse(null);
        }

        // 9. Có yêu cầu: trả đầy đủ dữ liệu theo quyền (kèm cờ canSellerRespond cho seller).
        boolean isSeller = !isAdmin && order.getSeller().getId().equals(currentUserId);
        return new ReturnRequestLookupResponse(
                buildResponse(returnRequest, isAdmin, isSeller, null)
        );
    }

    ReturnRequestResponse toAdminResponse(
            ReturnRequest returnRequest
    ) {
        return buildResponse(returnRequest, true, false, null);
    }

    ReturnRequestResponse toShipperResponse(
            ReturnRequest returnRequest,
            Long shipperId
    ) {
        return buildResponse(returnRequest, false, false, shipperId);
    }

    @Transactional
    public ReturnRequestResponse approveReturn(
            Long adminId,
            String rawReturnId,
            ApproveReturnRequest request
    ) {
        // 1. Kiểm tra returnId.
        Long returnId = parseReturnId(rawReturnId);

        // 2. Kiểm tra ADMIN theo dữ liệu mới nhất.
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

        // 3. Chuẩn hóa ghi chú.
        String note = request == null ? null : request.note();

        if (note != null) {
            note = note.trim();

            if (note.isEmpty()) {
                note = null;
            }
        }

        // 4. Tìm orderId của yêu cầu.
        Long orderId = returnRepository
                .findOrderIdByReturnId(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND
                ));

        // 5. Khóa Order trước để đồng bộ với D01
        // và các thao tác thay đổi đơn hàng/COD.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND
                ));

        // 6. Khóa yêu cầu trả hàng sau Order.
        ReturnRequest returnRequest = returnRepository
                .findByIdForUpdate(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND
                ));

        // 7. Kiểm tra gửi lại cùng yêu cầu phê duyệt của ADMIN (tránh nhầm với trường hợp seller AGREE).
        if (returnRequest.getStatus()
                == ReturnStatus.AWAITING_HANDOVER) {

            if (returnRequest.getProcessedAt() != null
                    && Objects.equals(
                    returnRequest.getAdminReason(),
                    note
            )) {
                // Retry: giữ nguyên thời điểm và deadline.
                // Không ghi lịch sử hoặc thông báo mới.
                return toAdminResponse(returnRequest);
            }

            throw new BusinessException(
                    ErrorCode.RETURN_NOT_PENDING
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 7b. Xử lý khi yêu cầu đang chờ người bán phản hồi (chặn trong hạn 24h, lazy-escalate nếu đã quá hạn).
        if (returnRequest.getStatus() == ReturnStatus.PENDING_SELLER_RESPONSE) {
            LocalDateTime sellerDeadline = returnRequest.getSellerResponseDeadline();
            if (sellerDeadline != null && !now.isAfter(sellerDeadline)) {
                throw new BusinessException(ErrorCode.RETURN_AWAITING_SELLER_RESPONSE);
            }
            if (sellerDeadline != null && now.isAfter(sellerDeadline)) {
                returnRequest.escalateToAdmin(now);
                int escalated = orderRepository.appendReturnSellerResponseExpiredEvent(
                        orderId,
                        returnId,
                        now.atOffset(ZoneOffset.UTC).toString(),
                        sellerDeadline.atOffset(ZoneOffset.UTC).toString(),
                        now
                );
                if (escalated != 1) {
                    throw new IllegalStateException(
                            "Cannot append RETURN_SELLER_RESPONSE_EXPIRED event"
                    );
                }
            }
        }

        // 8. Chỉ được duyệt yêu cầu PENDING.
        if (returnRequest.getStatus()
                != ReturnStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.RETURN_NOT_PENDING
            );
        }

        // 9. Kiểm tra đơn hàng và COD.
        boolean validOrderStatus =
                order.getStatus() == OrderStatus.DELIVERED
                        || order.getStatus() == OrderStatus.COMPLETED;

        if (!validOrderStatus
                || order.getCodStatus() != CodStatus.HELD
                || order.getDeliveredAt() == null) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN
            );
        }

        // Không kiểm tra now <= deliveredAt + 48h.
        // Thời hạn đó đã được kiểm tra khi tạo D01.

        // 10. Cập nhật ReturnRequest bằng thời điểm phê duyệt tại backend.
        returnRequest.approve(
                admin,
                note,
                now,
                timeoutConfig.getReturnHandoverMinutes()
        );

        returnRepository.saveAndFlush(returnRequest);

        // 12. Ghi lịch sử phê duyệt.
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendReturnApprovedEvent(
                orderId,
                returnId,
                adminId,
                isoAt,
                note,
                now
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot append RETURN_APPROVED event"
            );
        }

        // 13. Thông báo cho người mua và người bán.
        String handoverDuration = OrderTimeoutConfig.formatDuration(
                timeoutConfig.getReturnHandoverMinutes()
        );
        notificationRepository.saveAll(
                List.of(
                        Notification.returnApproved(
                                order.getBuyer(),
                                returnId,
                                true,
                                handoverDuration
                        ),
                        Notification.returnApproved(
                                order.getSeller(),
                                returnId,
                                false,
                                handoverDuration
                        )
                )
        );

        // 14. Trả về DTO dành cho ADMIN.
        return toAdminResponse(returnRequest);
    }

    private static Long parseReturnId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        try {
            long id = Long.parseLong(raw);

            if (id > 0) {
                return id;
            }

        } catch (NumberFormatException ignored) {
            // Xử lý theo mã lỗi chung.
        }

        throw new BusinessException(
                ErrorCode.VALIDATION_ERROR
        );
    }

    /** D10: SHIPPER ghi nhận đã nhận hàng trả từ người mua; gán returnShipper cho đơn trả. */
    @Transactional
    public ReturnRequestResponse recordReturnHandover(
            Long shipperId,
            String rawReturnId,
            AdminReturnHandoverRequest request
    ) {
        Long returnId = parseReturnId(rawReturnId);
        if (request == null || request.actualAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        User shipper = userRepository.findById(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (shipper.getRole() != User.Role.SHIPPER
                || shipper.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        LocalDateTime recordedAt = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime actualAt = request.actualAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);
        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_TIME_INVALID);
        }

        Long orderId = returnRepository.findOrderIdByReturnId(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        ReturnRequest returnRequest = returnRepository.findByIdForUpdate(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));

        ReturnStatus status = returnRequest.getStatus();
        // Chống tranh chấp & Idempotency: chỉ shipper đã nhận mới được retry cùng thời điểm.
        if (status == ReturnStatus.RETURNING || status == ReturnStatus.RETURNED) {
            if (returnRequest.getReturnShipper() != null
                    && !Objects.equals(returnRequest.getReturnShipper().getId(), shipperId)) {
                throw new BusinessException(ErrorCode.RETURN_ASSIGNED_TO_OTHER_SHIPPER);
            }
            if (Objects.equals(returnRequest.getHandedOverAt(), actualAt)) {
                return toShipperResponse(returnRequest, shipperId);
            }
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }
        if (status == ReturnStatus.HANDOVER_EXPIRED) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_DEADLINE_EXPIRED);
        }
        if (status != ReturnStatus.AWAITING_HANDOVER) {
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }

        LocalDateTime approvedAt = returnRequest.getApprovalTime();
        LocalDateTime deadline = returnRequest.getReturnDeadline();
        if (approvedAt == null
                || deadline == null
                || !deadline.isAfter(approvedAt)) {
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }
        if (actualAt.isBefore(approvedAt)) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_TIME_INVALID);
        }
        if (actualAt.isAfter(deadline) || recordedAt.isAfter(deadline)) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_DEADLINE_EXPIRED);
        }

        if (order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN);
        }
        if (order.getCodStatus() != CodStatus.HELD) {
            throw new BusinessException(ErrorCode.COD_NOT_HELD);
        }

        String note = request.note();
        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) note = null;
        }

        returnRequest.recordHandover(shipper, actualAt);
        returnRepository.saveAndFlush(returnRequest);
        int updated = orderRepository.appendReturnHandoverEvent(
                orderId, returnId, shipperId,
                actualAt.atOffset(ZoneOffset.UTC).toString(),
                recordedAt.atOffset(ZoneOffset.UTC).toString(),
                note, recordedAt
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append RETURN_HANDOVER event");
        }

        notificationRepository.saveAll(List.of(
                Notification.returnHandoverRecorded(order.getBuyer(), returnId, true),
                Notification.returnHandoverRecorded(order.getSeller(), returnId, false)
        ));
        return toShipperResponse(returnRequest, shipperId);
    }

    /** D10b: SHIPPER ghi nhận thủ công bàn giao hàng trả thất bại ở bước AWAITING_HANDOVER. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnRequestResponse recordReturnHandoverFailed(
            Long shipperId,
            String rawReturnId,
            AdminReturnHandoverFailedRequest request
    ) {
        Long returnId = parseReturnId(rawReturnId);
        if (request == null || request.actualAt() == null || request.reason() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        User shipper = userRepository.findById(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (shipper.getRole() != User.Role.SHIPPER
                || shipper.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        LocalDateTime recordedAt = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime actualAt = request.actualAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);
        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_TIME_INVALID);
        }

        // Khóa Order trước -> ReturnRequest sau để giữ nhất quán toàn hệ thống.
        Long orderId = returnRepository.findOrderIdByReturnId(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        ReturnRequest returnRequest = returnRepository.findByIdForUpdate(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));

        if (!orderId.equals(returnRequest.getOrder().getId())) {
            throw new BusinessException(ErrorCode.RETURN_REQUEST_NOT_FOUND);
        }

        // Idempotency: cùng SHIPPER đã báo bàn giao thất bại với cùng lý do.
        if (returnRequest.getStatus() == ReturnStatus.HANDOVER_EXPIRED) {
            if (returnRequest.getReturnShipper() != null
                    && Objects.equals(returnRequest.getReturnShipper().getId(), shipperId)
                    && Objects.equals(returnRequest.getAdminReason(), reason)) {
                return toShipperResponse(returnRequest, shipperId);
            }
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }

        if (returnRequest.getStatus() != ReturnStatus.AWAITING_HANDOVER) {
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }

        LocalDateTime approvedAt = returnRequest.getApprovalTime();
        LocalDateTime deadline = returnRequest.getReturnDeadline();
        if (approvedAt == null
                || deadline == null
                || !deadline.isAfter(approvedAt)) {
            throw new BusinessException(ErrorCode.RETURN_NOT_AWAITING_HANDOVER);
        }
        if (actualAt.isBefore(approvedAt)) {
            throw new BusinessException(ErrorCode.RETURN_HANDOVER_TIME_INVALID);
        }

        if (order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN);
        }
        if (order.getCodStatus() != CodStatus.HELD) {
            throw new BusinessException(ErrorCode.COD_NOT_HELD);
        }

        returnRequest.failHandover(shipper, reason, recordedAt);
        returnRepository.saveAndFlush(returnRequest);

        int updated = orderRepository.appendReturnHandoverFailedEvent(
                orderId,
                returnId,
                shipperId,
                actualAt.atOffset(ZoneOffset.UTC).toString(),
                recordedAt.atOffset(ZoneOffset.UTC).toString(),
                reason,
                recordedAt
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append RETURN_HANDOVER_FAILED event");
        }

        notificationRepository.saveAll(List.of(
                Notification.returnHandoverFailed(order.getBuyer(), returnId, true),
                Notification.returnHandoverFailed(order.getSeller(), returnId, false)
        ));
        return toShipperResponse(returnRequest, shipperId);
    }

    /** D11: SHIPPER phụ trách xác nhận đã trả hàng về người bán. */
    @Transactional
    public AdminReturnReceiptResponse recordReturnReceipt(
            Long shipperId,
            String rawReturnId,
            AdminReturnReceiptRequest request
    ) {
        Long returnId = parseReturnId(rawReturnId);
        if (request == null || request.actualAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        User shipper = userRepository.findById(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (shipper.getRole() != User.Role.SHIPPER
                || shipper.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        LocalDateTime recordedAt = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime actualAt = request.actualAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);
        if (actualAt.isAfter(recordedAt)) {
            throw new BusinessException(ErrorCode.RETURN_RECEIPT_TIME_INVALID);
        }

        Long orderId = returnRepository.findOrderIdByReturnId(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));
        // Khóa Order trước (các job quyết toán phải dùng cùng khóa này).
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        ReturnRequest returnRequest = returnRepository.findByIdForUpdate(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND));

        // Chỉ shipper đã nhận hàng trả ở bước handover mới được xác nhận trả về người bán.
        if (returnRequest.getReturnShipper() != null) {
            if (!Objects.equals(returnRequest.getReturnShipper().getId(), shipperId)) {
                throw new BusinessException(ErrorCode.RETURN_ASSIGNED_TO_OTHER_SHIPPER);
            }
        } else if (returnRequest.getStatus() == ReturnStatus.RETURNING) {
            throw new BusinessException(ErrorCode.RETURN_ASSIGNED_TO_OTHER_SHIPPER);
        }

        if (returnRequest.getStatus() == ReturnStatus.RETURNED) {
            if (Objects.equals(returnRequest.getReturnedAt(), actualAt)
                    && order.getStatus() == OrderStatus.RETURNED
                    && order.getCodStatus() == CodStatus.REFUNDED
                    && order.getCodRefundedAt() != null) {
                // Retry: không đụng COD, listing hay notification.
                return buildReceiptResponse(returnRequest, order, order.getListing());
            }
            throw new BusinessException(ErrorCode.RETURN_NOT_RETURNING);
        }
        if (returnRequest.getStatus() != ReturnStatus.RETURNING
                || returnRequest.getHandedOverAt() == null
                || returnRequest.getReturnedAt() != null) {
            throw new BusinessException(ErrorCode.RETURN_NOT_RETURNING);
        }
        if (actualAt.isBefore(returnRequest.getHandedOverAt())) {
            throw new BusinessException(ErrorCode.RETURN_RECEIPT_TIME_INVALID);
        }
        if ((order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.COMPLETED)
                || order.getDeliveredAt() == null) {
            throw new BusinessException(ErrorCode.ORDER_NOT_ELIGIBLE_FOR_RETURN);
        }
        if (order.getCodStatus() == CodStatus.SETTLED
                || order.getCodSettledAt() != null) {
            // Trạng thái mâu thuẫn: chặn trực tiếp, tuyệt đối không hoàn lần hai.
            throw new BusinessException(ErrorCode.COD_ALREADY_SETTLED);
        }
        if (order.getCodStatus() != CodStatus.HELD
                || order.getCodCollectedAt() == null
                || order.getCodRefundedAt() != null) {
            throw new BusinessException(ErrorCode.COD_NOT_HELD);
        }

        ProductListing listing = listingRepository
                .findByIdForUpdate(order.getListing().getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));
        if (listing.isDeleted()
                || (listing.getStatus() != ListingStatus.IN_TRANSACTION
                && listing.getStatus() != ListingStatus.SOLD)) {
            throw new BusinessException(ErrorCode.RETURN_LISTING_STATE_INVALID);
        }

        String note = request.note();
        if (note != null) {
            note = note.trim();
            if (note.isEmpty()) note = null;
        }

        returnRequest.completeReturn(actualAt);
        order.finishReturnAndRefund(recordedAt);
        listing.hideAfterSuccessfulReturn();
        returnRepository.saveAndFlush(returnRequest);
        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        int updated = orderRepository.appendReturnReceiptEvents(
                orderId, returnId, shipperId,
                actualAt.atOffset(ZoneOffset.UTC).toString(),
                recordedAt.atOffset(ZoneOffset.UTC).toString(),
                order.getCodAmount(), note, recordedAt
        );
        if (updated != 1) {
            throw new IllegalStateException("Cannot append return receipt events");
        }
        // Chỉ thông báo hoàn COD cho người mua.
        notificationRepository.save(Notification.codRefunded(order.getBuyer(), orderId));
        return buildReceiptResponse(returnRequest, order, listing);
    }

    private AdminReturnReceiptResponse buildReceiptResponse(
            ReturnRequest returnRequest,
            Order order,
            ProductListing listing
    ) {
        return new AdminReturnReceiptResponse(
                new AdminReturnReceiptResponse.ReturnInfo(
                        returnRequest.getId(),
                        order.getId(),
                        returnRequest.getStatus(),
                        utc(returnRequest.getReturnedAt())
                ),

                new AdminReturnReceiptResponse.OrderInfo(
                        order.getId(),
                        order.getStatus(),
                        order.getCodStatus(),
                        utc(order.getCodRefundedAt()),
                        order.getCodAmount()
                ),

                new AdminReturnReceiptResponse.ListingInfo(
                        listing.getId(),
                        listing.getStatus(),
                        listing.getHiddenReasonType()
                )
        );
    }

    @Transactional
    public ReturnRequestResponse rejectReturn(
            Long adminId,
            String rawReturnId,
            RejectReturnRequest request
    ) {
        // 1. Kiểm tra returnId và request.
        Long returnId = parseReturnId(rawReturnId);

        if (request == null || request.reason() == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        String reason = request.reason().trim();

        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        // 2. Kiểm tra ADMIN đang ACTIVE.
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

        // 3. Lấy Order ID liên kết với ReturnRequest.
        Long orderId = returnRepository
                .findOrderIdByReturnId(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND
                ));

        // 4. Khóa Order trước.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        // 5. Khóa ReturnRequest sau Order.
        ReturnRequest returnRequest = returnRepository
                .findByIdForUpdate(returnId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RETURN_REQUEST_NOT_FOUND
                ));

        if (!orderId.equals(returnRequest.getOrder().getId())) {
            throw new BusinessException(
                    ErrorCode.RETURN_REQUEST_NOT_FOUND
            );
        }

        // 6. Retry: yêu cầu đã bị từ chối.
        if (returnRequest.getStatus()
                == ReturnStatus.REJECTED) {

            if (Objects.equals(
                    returnRequest.getAdminReason(),
                    reason
            )) {
                // Giữ nguyên kết quả đã lưu.
                // Không ghi thêm lịch sử hay thông báo.
                return toAdminResponse(returnRequest);
            }

            // Không cho ADMIN thay đổi lý do đã từ chối.
            throw new BusinessException(
                    ErrorCode.RETURN_NOT_PENDING
            );
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // 6b. Xử lý khi yêu cầu đang chờ người bán phản hồi (chặn trong hạn 24h, lazy-escalate nếu đã quá hạn).
        if (returnRequest.getStatus() == ReturnStatus.PENDING_SELLER_RESPONSE) {
            LocalDateTime sellerDeadline = returnRequest.getSellerResponseDeadline();
            if (sellerDeadline != null && !now.isAfter(sellerDeadline)) {
                throw new BusinessException(ErrorCode.RETURN_AWAITING_SELLER_RESPONSE);
            }
            if (sellerDeadline != null && now.isAfter(sellerDeadline)) {
                returnRequest.escalateToAdmin(now);
                int escalated = orderRepository.appendReturnSellerResponseExpiredEvent(
                        orderId,
                        returnId,
                        now.atOffset(ZoneOffset.UTC).toString(),
                        sellerDeadline.atOffset(ZoneOffset.UTC).toString(),
                        now
                );
                if (escalated != 1) {
                    throw new IllegalStateException(
                            "Cannot append RETURN_SELLER_RESPONSE_EXPIRED event"
                    );
                }
            }
        }

        // 7. Chỉ từ chối yêu cầu PENDING.
        if (returnRequest.getStatus()
                != ReturnStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.RETURN_NOT_PENDING
            );
        }

        // D09 không kiểm tra lại hạn tạo return.
        // Yêu cầu PENDING đã được tạo hợp lệ tại D01.

        // 8. Cập nhật ReturnRequest bằng thời điểm từ chối do backend tạo.
        returnRequest.reject(
                admin,
                reason,
                now
        );

        returnRepository.saveAndFlush(returnRequest);

        // 10. Ghi lịch sử từ chối vào Order.
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendReturnRejectedEvent(
                orderId,
                returnId,
                adminId,
                isoAt,
                reason,
                now
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot append RETURN_REJECTED event"
            );
        }

        // 11. Thông báo cho người mua và người bán.
        notificationRepository.saveAll(
                List.of(
                        Notification.returnRejected(
                                order.getBuyer(),
                                returnId,
                                true
                        ),
                        Notification.returnRejected(
                                order.getSeller(),
                                returnId,
                                false
                        )
                )
        );

        // 12. Trả về DTO dành cho ADMIN.
        return toAdminResponse(returnRequest);
    }

}
