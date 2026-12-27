package com.revo.backend.purchase.service;

import com.revo.backend.auth.dto.PublicUserProfileResponse;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.util.ContactMaskingUtils;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.location.entity.ServiceWard;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.location.service.ShippingFeeService;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.service.PlatformFeeService;
import com.revo.backend.purchase.dto.CreatePurchaseRequestRequest;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestPage;
import com.revo.backend.purchase.dto.SentPurchaseRequestPage;
import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import com.revo.backend.purchase.dto.SentPurchaseRequestItem;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.revo.backend.purchase.dto.ReceivedPurchaseRequestItem;

import com.revo.backend.order.entity.Order;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import com.revo.backend.purchase.dto.AcceptPurchaseRequestResponse;

@Service
public class PurchaseRequestService {

    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final PurchaseRequestRepository purchaseRequestRepository;
    private final NotificationRepository notificationRepository;
    private record OrderLink(
            Long orderId,
            String status
    ) {}
    private final OrderRepository orderRepository;
    private final OrderTimeoutConfig timeoutConfig;
    private final LocationService locationService;
    private final ShippingFeeService shippingFeeService;
    private final PlatformFeeService platformFeeService;
    private final ContactLeakFilter contactLeakFilter;
    private final OrderPaymentEmailService orderPaymentEmailService;

    public PurchaseRequestService(
            UserRepository userRepository,
            ListingRepository listingRepository,
            PurchaseRequestRepository purchaseRequestRepository,
            NotificationRepository notificationRepository,
            OrderRepository orderRepository,
            OrderTimeoutConfig orderTimeoutConfig,
            LocationService locationService,
            ShippingFeeService shippingFeeService,
            PlatformFeeService platformFeeService,
            ContactLeakFilter contactLeakFilter,
            OrderPaymentEmailService orderPaymentEmailService
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.purchaseRequestRepository = purchaseRequestRepository;
        this.notificationRepository = notificationRepository;
        this.orderRepository = orderRepository;
        this.timeoutConfig = orderTimeoutConfig;
        this.locationService = locationService;
        this.shippingFeeService = shippingFeeService;
        this.platformFeeService = platformFeeService;
        this.contactLeakFilter = contactLeakFilter;
        this.orderPaymentEmailService = orderPaymentEmailService;
    }

    public record AcceptResult(
            AcceptPurchaseRequestResponse body,
            boolean created
    ) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PurchaseRequestResponse create(Long buyerId, CreatePurchaseRequestRequest input) {
        // 1. Truy vấn scalar sellerId theo listingId không khóa (không nạp entity vào L1 cache)
        //    để luôn khóa User[S] theo thứ tự min(id) -> max(id) TRƯỚC khi khóa Listing[X],
        //    vừa đồng bộ FR-040 với AdminRestrictionService vừa không tạo deadlock.
        Long sellerId = listingRepository.findSellerIdById(input.listingId()).orElse(null);

        User buyer;
        User seller = null;
        if (sellerId == null || buyerId.equals(sellerId)) {
            buyer = userRepository.findByIdForShare(buyerId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
            if (buyerId.equals(sellerId)) {
                seller = buyer;
            }
        } else {
            Long firstUserId = Math.min(buyerId, sellerId);
            Long secondUserId = Math.max(buyerId, sellerId);
            User firstUser = userRepository.findByIdForShare(firstUserId).orElse(null);
            User secondUser = userRepository.findByIdForShare(secondUserId).orElse(null);
            buyer = buyerId.equals(firstUserId) ? firstUser : secondUser;
            seller = sellerId.equals(firstUserId) ? firstUser : secondUser;
            if (buyer == null) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED);
            }
        }

        // Buyer không được lấy từ body. USER RESTRICTED không được tạo yêu cầu mới.
        ensureEligible(buyer);

        if (purchaseRequestRepository.countBuyerWithSavedAddress(buyerId) == 0) {
            throw new BusinessException(ErrorCode.DELIVERY_ADDRESS_REQUIRED);
        }

        String recipientName = requiredText(input.recipientName());
        String recipientPhone = requiredText(input.recipientPhone());
        String addressLine = requiredText(input.deliveryAddressLine());
        String province = requiredText(input.deliveryProvince());
        String ward = requiredText(input.deliveryWard());
        String note = input.note() == null ? null : input.note().trim();
        if (note != null && note.isEmpty()) note = null;
        // Chỉ lọc nội dung ghi chú tự do (không lọc trường địa chỉ/SĐT giao nhận chính thức).
        if (note != null) {
            contactLeakFilter.validate(note);
        }

        // Theo định dạng SĐT Việt Nam thường dùng trong Revo. Không bắt buộc là SĐT tài khoản.
        if (!recipientPhone.matches("(?:0\\d{9}|\\+84\\d{9})")) {
            throw new BusinessException(ErrorCode.INVALID_DELIVERY_CONTACT);
        }
        if (recipientName.isEmpty() || addressLine.isEmpty()
                || province.isEmpty() || ward.isEmpty()) {
            throw new BusinessException(ErrorCode.DELIVERY_ADDRESS_REQUIRED);
        }

        // Xác thực địa giới nhận hàng thuộc 102 phường/xã TP.HCM đang phục vụ và lưu tên chuẩn.
        ServiceWard canonicalDeliveryWard = locationService.requireActiveWard(province, ward);
        province = canonicalDeliveryWard.getProvince();
        ward = canonicalDeliveryWard.getName();

        if (sellerId == null) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }

        // 2. Sau khi đã giữ User[S], khóa listing để điều phối các request của cùng một bài.
        ProductListing listing = listingRepository.findByIdForUpdate(input.listingId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));

        if (listing.isDeleted()) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }
        // Xác minh lại chủ bài khớp sellerId đã khóa User[S] trước đó.
        if (!listing.getSeller().getId().equals(sellerId)) {
            throw new BusinessException(ErrorCode.LISTING_NOT_AVAILABLE);
        }
        if (buyerId.equals(listing.getSeller().getId())) {
            throw new BusinessException(ErrorCode.CANNOT_BUY_OWN_LISTING);
        }
        if (listing.getStatus() != ListingStatus.AVAILABLE
                || listing.isAdminHidden()
                || listing.getHiddenReasonType() != null) {
            throw new BusinessException(ErrorCode.LISTING_NOT_AVAILABLE);
        }

        if (seller == null
                || !isEligible(seller)
                || listingRepository.countActiveOrders(listing.getId()) > 0) {
            throw new BusinessException(ErrorCode.LISTING_NOT_AVAILABLE);
        }

        // Chặn trả giá cao hơn giá niêm yết cho cả COD lẫn ONLINE.
        if (input.offeredPrice() > listing.getListedPrice()) {
            throw new BusinessException(ErrorCode.OFFERED_PRICE_EXCEEDS_LISTED_PRICE);
        }

        // Nếu bài đăng không cho phép trả giá, yêu cầu mua phải đặt đúng giá niêm yết.
        if (!listing.isAllowNegotiation()
                && !input.offeredPrice().equals(listing.getListedPrice())) {
            throw new BusinessException(ErrorCode.NEGOTIATION_NOT_ALLOWED);
        }

        // SQL DATETIME(3) lưu UTC; đúng mốc expires_at vẫn chưa bị hết hạn.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);
        purchaseRequestRepository.expirePendingForListing(listing.getId(), now);

        PaymentMethod paymentMethod = input.paymentMethod() == null
                ? PaymentMethod.COD
                : input.paymentMethod();

        // Tính phí giao hàng dựa trên địa giới bài đăng (không lọc active cho bài cũ) và địa giới nhận hàng đã xác thực.
        ServiceWard fromWard = locationService.resolveWardForShipping(
                listing.getProvince(),
                listing.getWard()
        );
        long shippingFee = shippingFeeService.calculateFee(fromWard, canonicalDeliveryWard);

        // Chặn tràn số nguyên cho totalAmount và vnp_Amount (totalAmount * 100) trước khi lưu.
        try {
            long totalAmount = Math.addExact(input.offeredPrice(), shippingFee);
            Math.multiplyExact(totalAmount, 100L);
        } catch (ArithmeticException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // Mua ngay trực tuyến: ONLINE & đúng giá niêm yết -> tự động chấp nhận và tạo đơn PENDING_PAYMENT 15 phút.
        boolean instantOnlineBuy = paymentMethod == PaymentMethod.ONLINE
                && input.offeredPrice().equals(listing.getListedPrice());

        if (!instantOnlineBuy) {
            if (purchaseRequestRepository.countPendingForBuyer(listing.getId(), buyerId) > 0) {
                throw new BusinessException(ErrorCode.PURCHASE_REQUEST_ALREADY_PENDING);
            }

            PurchaseRequest request = PurchaseRequest.create(
                    listing,
                    buyer,
                    input.offeredPrice(),
                    shippingFee,
                    recipientName,
                    recipientPhone,
                    addressLine,
                    province,
                    ward,
                    note,
                    now,
                    timeoutConfig.getPurchaseRequestMinutes(),
                    paymentMethod
            );

            try {
                request = purchaseRequestRepository.saveAndFlush(request);
            } catch (DataIntegrityViolationException ex) {
                if (isPendingUniqueConflict(ex)) {
                    throw new BusinessException(ErrorCode.PURCHASE_REQUEST_ALREADY_PENDING);
                }
                throw ex;
            }

            // Notification và yêu cầu mua commit/rollback cùng transaction.
            notificationRepository.save(Notification.purchaseRequestReceived(seller, request.getId()));
            return PurchaseRequestResponse.fromCreated(request);
        }

        // Nếu chính buyer này từng có yêu cầu trả giá PENDING trên bài -> tự rút về ENDED trước khi mua ngay.
        if (purchaseRequestRepository.countPendingForBuyer(listing.getId(), buyerId) > 0) {
            purchaseRequestRepository.endPendingForBuyerOnListing(listing.getId(), buyerId);
        }

        PurchaseRequest request = PurchaseRequest.create(
                listing,
                buyer,
                input.offeredPrice(),
                shippingFee,
                recipientName,
                recipientPhone,
                addressLine,
                province,
                ward,
                note,
                now,
                timeoutConfig.getPurchaseRequestMinutes(),
                paymentMethod
        );
        request.accept(now);
        request = purchaseRequestRepository.saveAndFlush(request);

        listing.markInTransaction();
        listingRepository.saveAndFlush(listing);

        PlatformFeeService.PlatformFeeBreakdown platformFee =
                platformFeeService.calculate(request.getOfferedPrice());
        Order newOrder = Order.fromAcceptedRequest(
                request,
                seller,
                platformFee,
                now,
                timeoutConfig.getInstantBuyPaymentMinutes()
        );
        try {
            newOrder = orderRepository.saveAndFlush(newOrder);
        } catch (DataIntegrityViolationException ex) {
            if (isOrderUniqueConflict(ex)) {
                throw new BusinessException(ErrorCode.ORDER_ALREADY_EXISTS);
            }
            throw ex;
        }

        // KHÔNG gọi rejectOtherPending tại C01 mua ngay: giữ các yêu cầu PENDING của người khác
        // để mở khóa lại nếu người mua này hủy/quá hạn 15p; chỉ REJECT khi VNPay 00/00 thành công.
        String paymentDuration = OrderTimeoutConfig.formatDuration(
                timeoutConfig.getInstantBuyPaymentMinutes()
        );
        notificationRepository.save(
                Notification.instantBuyOrderCreated(seller, newOrder.getId(), paymentDuration)
        );
        orderPaymentEmailService.scheduleOrderAwaitingPaymentEmails(newOrder);

        return PurchaseRequestResponse.fromAutoAccepted(request, newOrder.getId());
    }

    private static String requiredText(String value) {
        return value == null ? "" : value.trim();
    }

    private static void ensureEligible(User user) {
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }
        if (user.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_RESTRICTED);
        }
        if (!user.hasVerifiedPhone()) {
            throw new BusinessException(ErrorCode.CONTACT_PHONE_REQUIRED);
        }
    }

    private static boolean isEligible(User user) {
        return user.getRole() == User.Role.USER
                && user.getStatus() == User.Status.ACTIVE
                && user.isEmailVerified()
                && user.hasVerifiedPhone();
    }

    private static boolean isPendingUniqueConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null
                    && sql.getMessage().contains("uq_request_pending_buyer")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static final int MAX_PAGE_SIZE = 50;

    private void requireUserRole(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public SentPurchaseRequestPage getSentRequests(
            Long buyerId,
            String status,
            int page,
            int size
    ) {
        requireUserRole(buyerId);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        PurchaseRequestStatus filter = parseStatusFilter(status);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        Page<PurchaseRequest> requestPage = purchaseRequestRepository.findSentPage(
                buyerId,
                filter,
                PurchaseRequestStatus.PENDING,
                PurchaseRequestStatus.EXPIRED,
                now,
                PageRequest.of(page, size)
        );

        List<PurchaseRequest> requests = requestPage.getContent();
        Map<Long, OrderLink> orderLinks = loadOrderLinks(requests);

        List<SentPurchaseRequestItem> result = new ArrayList<>(requests.size());

        for (PurchaseRequest request : requests) {
            PurchaseRequestStatus effective = effectiveStatus(request, now);
            OrderLink orderLink = orderLinks.get(request.getId());
            long shippingFee = request.getShippingFee() == null ? 0L : request.getShippingFee();
            long totalAmount = Math.addExact(request.getOfferedPrice(), shippingFee);

            result.add(new SentPurchaseRequestItem(
                    request.getId(),
                    listingRefForBuyer(request, orderLink),
                    request.getOfferedPrice(),
                    shippingFee,
                    totalAmount,
                    request.getPaymentMethod(),
                    effective,
                    request.getCreatedAt().atOffset(ZoneOffset.UTC),
                    request.getExpiresAt().atOffset(ZoneOffset.UTC),
                    orderLink == null ? null : orderLink.orderId(),
                    effective == PurchaseRequestStatus.PENDING
            ));
        }

        return new SentPurchaseRequestPage(
                result,
                requestPage.getNumber(),
                requestPage.getSize(),
                requestPage.getTotalElements(),
                requestPage.hasNext()
        );
    }

    @Transactional(readOnly = true)
    public ReceivedPurchaseRequestPage getReceivedRequests(
            Long sellerId,
            String status,
            int page,
            int size
    ) {
        requireUserRole(sellerId);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        PurchaseRequestStatus filter = parseStatusFilter(status);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        Page<PurchaseRequest> requestPage = purchaseRequestRepository.findReceivedPage(
                sellerId,
                filter,
                PurchaseRequestStatus.PENDING,
                PurchaseRequestStatus.EXPIRED,
                now,
                PageRequest.of(page, size)
        );

        List<PurchaseRequest> requests = requestPage.getContent();
        Map<Long, OrderLink> orderLinks = loadOrderLinks(requests);

        // Nạp uy tín người mua theo lô (1 truy vấn cho cả trang, chống N+1).
        Set<Long> buyerIds = requests.stream()
                .map(r -> r.getBuyer().getId())
                .collect(Collectors.toSet());
        Map<Long, PublicUserProfileResponse.BuyerReputation> buyerReputations =
                orderRepository.findBuyerReputationsByBuyerIds(buyerIds);

        List<ReceivedPurchaseRequestItem> result = new ArrayList<>(requests.size());

        for (PurchaseRequest request : requests) {
            PurchaseRequestStatus effective = effectiveStatus(request, now);

            ProductListing listing = request.getListing();
            User seller = listing.getSeller();
            User buyer = request.getBuyer();

            boolean listingAvailable =
                    listing.getStatus() == ListingStatus.AVAILABLE
                            && !listing.isDeleted()
                            && !listing.isAdminHidden()
                            && listing.getHiddenReasonType() == null;

            boolean sellerEligible = isEligible(seller);
            boolean buyerEligible = isEligible(buyer);

            boolean pending = effective == PurchaseRequestStatus.PENDING;

            boolean canReject =
                    pending
                            && sellerEligible
                            && listingAvailable;

            boolean canAccept =
                    canReject
                            && buyerEligible;

            OrderLink orderLink = orderLinks.get(request.getId());

            boolean detailAccessible = !listing.isDeleted();
            long shippingFee = request.getShippingFee() == null ? 0L : request.getShippingFee();
            long totalAmount = Math.addExact(request.getOfferedPrice(), shippingFee);
            PublicUserProfileResponse.BuyerReputation buyerReputation = buyerReputations.getOrDefault(
                    buyer.getId(),
                    new PublicUserProfileResponse.BuyerReputation(0L, 0L, 0L, null)
            );
            PlatformFeeService.PlatformFeeBreakdown estimatedFee =
                    platformFeeService.calculate(request.getOfferedPrice());

            result.add(new ReceivedPurchaseRequestItem(
                    request.getId(),
                    new PurchaseRequestResponse.ListingRef(
                            listing.getId(),
                            detailAccessible ? listing.getTitle() : null,
                            detailAccessible
                    ),
                    new PurchaseRequestResponse.Party(
                            buyer.getId(),
                            buyer.getFullName()
                    ),
                    request.getOfferedPrice(),
                    shippingFee,
                    totalAmount,
                    request.getPaymentMethod(),
                    effective,
                    request.getCreatedAt().atOffset(ZoneOffset.UTC),
                    request.getExpiresAt().atOffset(ZoneOffset.UTC),
                    orderLink == null ? null : orderLink.orderId(),
                    canAccept,
                    canReject,
                    buyerReputation,
                    estimatedFee.feeAmount(),
                    estimatedFee.sellerPayoutAmount()
            ));
        }

        return new ReceivedPurchaseRequestPage(
                result,
                requestPage.getNumber(),
                requestPage.getSize(),
                requestPage.getTotalElements(),
                requestPage.hasNext()
        );
    }


    private static PurchaseRequestStatus parseStatusFilter(String raw) {

        String normalized = raw == null
                ? "ALL"
                : raw.trim().toUpperCase(Locale.ROOT);

        if ("ALL".equals(normalized)) {
            return null;
        }

        try {
            return PurchaseRequestStatus.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(
                    ErrorCode.INVALID_STATUS_FILTER
            );
        }
    }

    private static PurchaseRequestStatus effectiveStatus(
            PurchaseRequest request,
            LocalDateTime now
    ) {
        if (request.getStatus() == PurchaseRequestStatus.PENDING
                && now.isAfter(request.getExpiresAt())) {

            return PurchaseRequestStatus.EXPIRED;
        }

        return request.getStatus();
    }

    private Map<Long, OrderLink> loadOrderLinks(
            List<PurchaseRequest> requests
    ) {
        Map<Long, OrderLink> links = new HashMap<>();

        if (requests.isEmpty()) {
            return links;
        }

        List<Long> requestIds = requests.stream()
                .map(PurchaseRequest::getId)
                .toList();

        // Chia nhóm để tránh truyền danh sách ID quá lớn vào IN (...).
        final int batchSize = 500;

        for (int start = 0; start < requestIds.size(); start += batchSize) {

            int end = Math.min(start + batchSize, requestIds.size());

            List<Long> batch = requestIds.subList(start, end);

            for (Object[] row :
                    purchaseRequestRepository.findOrderLinks(batch)) {

                Long requestId = ((Number) row[0]).longValue();
                Long orderId = ((Number) row[1]).longValue();
                String orderStatus = row[2].toString();

                links.put(
                        requestId,
                        new OrderLink(orderId, orderStatus)
                );
            }
        }

        return links;
    }

    /**
     * Đồng bộ chính xác quy tắc detailAccessible theo B03 (ListingService.getDetail):
     * - Bài chưa xóa, không bị ADMIN ẩn.
     * - Công khai khi seller ACTIVE và bài ở trạng thái AVAILABLE hoặc SOLD.
     * - Hoặc buyer có đơn thuộc nhóm xem được (kể cả COMPLETED) khi bài IN_TRANSACTION hoặc SOLD.
     */
    private PurchaseRequestResponse.ListingRef listingRefForBuyer(
            PurchaseRequest request,
            OrderLink orderLink
    ) {
        ProductListing listing = request.getListing();
        User seller = listing.getSeller();

        boolean publiclyAccessible =
                seller.getStatus() == User.Status.ACTIVE
                        && (
                        listing.getStatus() == ListingStatus.AVAILABLE
                                || listing.getStatus() == ListingStatus.SOLD
                );

        boolean viewableOrder =
                orderLink != null
                        && (
                        "PENDING_PAYMENT".equals(orderLink.status())
                                || "PENDING_PICKUP".equals(orderLink.status())
                                || "IN_TRANSIT".equals(orderLink.status())
                                || "DELIVERED".equals(orderLink.status())
                                || "COMPLETED".equals(orderLink.status())
                );

        boolean transactionAccessible =
                viewableOrder
                        && (
                        listing.getStatus() == ListingStatus.IN_TRANSACTION
                                || listing.getStatus() == ListingStatus.SOLD
                );

        boolean detailAccessible =
                !listing.isDeleted()
                        && !listing.isAdminHidden()
                        && (publiclyAccessible || transactionAccessible);

        return new PurchaseRequestResponse.ListingRef(
                listing.getId(),
                detailAccessible ? listing.getTitle() : null,
                detailAccessible
        );
    }

    @Transactional(readOnly = true)
    public PurchaseRequestResponse getDetail(
            Long currentUserId,
            String rawRequestId
    ) {
        // 1. Kiểm tra requestId.
        Long requestId = parseRequestId(rawRequestId);

        // 2. Tìm yêu cầu mua.
        PurchaseRequest request = purchaseRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        ProductListing listing = request.getListing();
        User buyer = request.getBuyer();
        User seller = listing.getSeller();

        // 3. Chỉ đúng người mua hoặc người bán
        // được xem thông tin yêu cầu.
        boolean isBuyer =
                buyer.getId().equals(currentUserId)
                        && buyer.getRole() == User.Role.USER;

        boolean isSeller =
                seller.getId().equals(currentUserId)
                        && seller.getRole() == User.Role.USER;

        if (!isBuyer && !isSeller) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_FOUND
            );
        }

        // 4. Xác định trạng thái hiệu lực.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        PurchaseRequestStatus status =
                effectiveStatus(request, now);

        // 5. Lấy đơn liên quan nếu yêu cầu đã được
        // chấp nhận ở C05.
        OrderLink orderLink = loadOrderLinks(
                List.of(request)
        ).get(requestId);

        // 6. Xác định quyền mở bài đăng hiện tại.
        PurchaseRequestResponse.ListingRef listingRef;
        if (isSeller) {
            //chủ bài đăng có thể xem bài đã bị admin ân
            boolean detailAccessible = !listing.isDeleted();
            listingRef = new PurchaseRequestResponse.ListingRef(
                    listing.getId(),
                    detailAccessible ? listing.getTitle() : null,
                    detailAccessible
            );
        }  else {
            // Tái sử dụng cách kiểm tra quyền xem bài
            // đã triển khai cho người mua ở C02.
            listingRef = listingRefForBuyer(
                    request,
                    orderLink
            );
        }

        // 7. Kiểm tra quyền phản hồi.
        boolean pending =
                status == PurchaseRequestStatus.PENDING;

        boolean listingAvailable =
                listing.getStatus() == ListingStatus.AVAILABLE
                        && !listing.isDeleted()
                        && !listing.isAdminHidden()
                        && listing.getHiddenReasonType() == null;

        boolean sellerEligible = isEligible(seller);

        boolean canRespond =
                isSeller
                        && pending
                        && listingAvailable
                        && sellerEligible;

        // Nếu có đơn đang xử lý, không cho phép
        // tiếp tục phản hồi yêu cầu mua.
        if (canRespond
                && listingRepository.countActiveOrders(
                listing.getId()
        ) > 0) {

            canRespond = false;
        }

        boolean canReject = canRespond;

        boolean canAccept =
                canRespond
                        && isEligible(buyer);

        boolean canWithdraw =
                isBuyer && pending;

        // 8. Trả DTO đầy đủ; phía người bán chỉ thấy SĐT đã che và ẩn địa chỉ chi tiết.
        long shippingFee = request.getShippingFee() == null ? 0L : request.getShippingFee();
        long totalAmount = Math.addExact(request.getOfferedPrice(), shippingFee);
        PurchaseRequestResponse.DeliveryContact deliveryContact = isSeller
                ? new PurchaseRequestResponse.DeliveryContact(
                        request.getRecipientName(),
                        ContactMaskingUtils.maskPhone(request.getRecipientPhone()),
                        null,
                        request.getDeliveryProvince(),
                        request.getDeliveryWard()
                )
                : new PurchaseRequestResponse.DeliveryContact(
                        request.getRecipientName(),
                        request.getRecipientPhone(),
                        request.getDeliveryAddressLine(),
                        request.getDeliveryProvince(),
                        request.getDeliveryWard()
                );

        // Chỉ trả uy tín người mua và dự tính phí sàn/thực nhận cho phía người bán ở C04.
        PublicUserProfileResponse.BuyerReputation buyerReputation = null;
        Long estimatedPlatformFeeAmount = null;
        Long estimatedSellerPayoutAmount = null;
        if (isSeller) {
            buyerReputation = orderRepository.findBuyerReputationsByBuyerIds(List.of(buyer.getId()))
                    .getOrDefault(
                            buyer.getId(),
                            new PublicUserProfileResponse.BuyerReputation(0L, 0L, 0L, null)
                    );
            PlatformFeeService.PlatformFeeBreakdown estimatedFee =
                    platformFeeService.calculate(request.getOfferedPrice());
            estimatedPlatformFeeAmount = estimatedFee.feeAmount();
            estimatedSellerPayoutAmount = estimatedFee.sellerPayoutAmount();
        }

        return new PurchaseRequestResponse(
                request.getId(),

                listingRef,

                new PurchaseRequestResponse.Party(
                        buyer.getId(),
                        buyer.getFullName()
                ),

                new PurchaseRequestResponse.Party(
                        seller.getId(),
                        seller.getFullName()
                ),

                request.getOfferedPrice(),
                shippingFee,
                totalAmount,
                request.getPaymentMethod(),
                request.getNote(),
                status,

                deliveryContact,

                request.getCreatedAt().atOffset(
                        ZoneOffset.UTC
                ),

                request.getExpiresAt().atOffset(
                        ZoneOffset.UTC
                ),

                request.getRespondedAt() == null
                        ? null
                        : request.getRespondedAt().atOffset(
                        ZoneOffset.UTC
                ),

                orderLink == null
                        ? null
                        : orderLink.orderId(),

                canAccept,
                canReject,
                canWithdraw,
                buyerReputation,
                estimatedPlatformFeeAmount,
                estimatedSellerPayoutAmount
        );
    }

    private static Long parseRequestId(String rawRequestId) {

        if (rawRequestId == null
                || !rawRequestId.matches("[0-9]+")) {

            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_ID
            );
        }

        try {
            long requestId = Long.parseLong(rawRequestId);

            if (requestId <= 0) {
                throw new BusinessException(
                        ErrorCode.INVALID_REQUEST_ID
                );
            }

            return requestId;

        } catch (NumberFormatException ex) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_ID
            );
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AcceptResult accept(
            Long currentUserId,
            String rawRequestId
    ) {
        // Dùng helper đã bổ sung ở C04.
        Long requestId = parseRequestId(rawRequestId);

        // 1. Đọc listingId trước để thống nhất thứ tự khóa.
        Long listingId = purchaseRequestRepository
                .findListingIdByRequestId(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 2. Khóa bài đăng.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 3. Khóa yêu cầu mua.
        PurchaseRequest request = purchaseRequestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        User seller = listing.getSeller();

        // 4. Người ngoài giao dịch nhận 404; chỉ buyer (đối tác còn lại) mới nhận 403.
        boolean isSeller = seller.getId().equals(currentUserId);
        boolean isBuyer = request.getBuyer().getId().equals(currentUserId);
        if (!isSeller && !isBuyer) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_FOUND
            );
        }
        if (!isSeller || seller.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        // 5. Idempotency: đã chấp nhận thì trả đúng đơn cũ.
        // Không kiểm tra hạn hoặc tạo lại đơn ở nhánh này.
        if (request.getStatus()
                == PurchaseRequestStatus.ACCEPTED) {

            Order existingOrder = orderRepository
                    .findByPurchaseRequest_Id(requestId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Accepted request has no order: " + requestId
                    ));

            return new AcceptResult(
                    toAcceptResponse(request, existingOrder),
                    false
            );
        }

        // 6. Chỉ PENDING mới được chuyển sang ACCEPTED.
        if (request.getStatus()
                != PurchaseRequestStatus.PENDING) {

            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_PENDING
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // Đúng mốc expiresAt vẫn được chấp nhận.
        if (now.isAfter(request.getExpiresAt())) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_EXPIRED
            );
        }

        // 7. Kiểm tra tư cách các bên.
        User buyer = request.getBuyer();

        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (!isEligible(seller) || !isEligible(buyer)) {
            throw new BusinessException(
                    ErrorCode.PARTICIPANT_NOT_ELIGIBLE
            );
        }

        // 8. Kiểm tra tình trạng bài.
        if (listing.getStatus() != ListingStatus.AVAILABLE
                || listing.isDeleted()
                || listing.isAdminHidden()
                || listing.getHiddenReasonType() != null) {

            throw new BusinessException(
                    ErrorCode.LISTING_NOT_AVAILABLE
            );
        }

        if (listingRepository.countActiveOrders(listingId) > 0) {
            throw new BusinessException(
                    ErrorCode.ORDER_ALREADY_EXISTS
            );
        }

        // 9. Không lấy địa chỉ mới từ users hoặc request body.
        // Phải sử dụng snapshot cố định ở purchase_requests.
        if (!hasValidDeliverySnapshot(request)) {
            throw new BusinessException(
                    ErrorCode.PARTICIPANT_NOT_ELIGIBLE
            );
        }

        // 10. Chốt các yêu cầu đã quá hạn về EXPIRED trước, sau đó mới ghi nhận các yêu cầu còn PENDING để thông báo.
        purchaseRequestRepository.expirePendingForListing(listingId, now);
        List<Object[]> otherRecipients =
                purchaseRequestRepository.findOtherPendingRecipients(
                        listingId,
                        requestId,
                        PurchaseRequestStatus.PENDING
                );

        // 11. Đổi trạng thái yêu cầu và bài đăng.
        request.accept(now);
        listing.markInTransaction();

        // 12. Tạo đơn với giá, phí ship và phí sàn cố định tại thời điểm chấp nhận.
        PlatformFeeService.PlatformFeeBreakdown platformFee =
                platformFeeService.calculate(request.getOfferedPrice());
        Order newOrder = Order.fromAcceptedRequest(
                request,
                seller,
                platformFee,
                now,
                timeoutConfig.getPaymentMinutes()
        );

        try {
            newOrder = orderRepository.saveAndFlush(newOrder);
        } catch (DataIntegrityViolationException ex) {

            // Ràng buộc DB vẫn bảo vệ khi có race condition.
            if (isOrderUniqueConflict(ex)) {
                throw new BusinessException(
                        ErrorCode.ORDER_ALREADY_EXISTS
                );
            }

            throw ex;
        }

        // 13. Từ chối toàn bộ yêu cầu PENDING còn lại.
        purchaseRequestRepository.rejectOtherPending(
                listingId,
                requestId
        );

        // 14. Thông báo người mua được chấp nhận.
        notificationRepository.save(
                Notification.purchaseRequestUpdated(
                        buyer,
                        requestId,
                        "Yêu cầu mua của bạn đã được chấp nhận."
                )
        );

        // 15. Thông báo những người mua khác.
        for (Object[] row : otherRecipients) {

            Long otherRequestId = (Long) row[0];
            Long otherBuyerId = (Long) row[1];

            User otherBuyer = userRepository.getReferenceById(
                    otherBuyerId
            );

            notificationRepository.save(
                    Notification.purchaseRequestUpdated(
                            otherBuyer,
                            otherRequestId,
                            "Yêu cầu mua của bạn đã bị từ chối "
                                    + "vì sản phẩm đã có giao dịch."
                    )
            );
        }

        // 16. Gửi email bất đồng bộ sau commit nếu đơn thanh toán trực tuyến (hạn 12 giờ).
        if (newOrder.getPaymentMethod() == PaymentMethod.ONLINE) {
            orderPaymentEmailService.scheduleOrderAwaitingPaymentEmails(newOrder);
        }

        // Toàn bộ các thay đổi được commit cùng transaction.
        return new AcceptResult(
                toAcceptResponse(request, newOrder),
                true
        );
    }
    private static boolean hasValidDeliverySnapshot(
            PurchaseRequest request
    ) {
        String phone = requiredText(request.getRecipientPhone());

        return !requiredText(request.getRecipientName()).isEmpty()
                && !requiredText(
                request.getDeliveryAddressLine()
        ).isEmpty()
                && !requiredText(
                request.getDeliveryProvince()
        ).isEmpty()
                && !requiredText(
                request.getDeliveryWard()
        ).isEmpty()
                && phone.matches("(?:0\\d{9}|\\+84\\d{9})");
    }

    private static boolean isOrderUniqueConflict(
            DataIntegrityViolationException ex
    ) {
        Throwable cause = ex;

        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null) {

                String message = sql.getMessage();

                if (message.contains("uq_orders_request")
                        || message.contains(
                        "uq_orders_active_listing"
                )) {

                    return true;
                }
            }

            cause = cause.getCause();
        }

        return false;
    }

    private AcceptPurchaseRequestResponse toAcceptResponse(
            PurchaseRequest request, Order order
    ) {
        LocalDateTime createdAt = order.getCreatedAt();
        LocalDateTime pickupBase = order.getPickupBaseTime();
        OffsetDateTime pickupDeadline = order.getStatus() == OrderStatus.PENDING_PICKUP && pickupBase != null
                ? pickupBase.plusMinutes(timeoutConfig.getPickupDeadlineMinutes()).atOffset(ZoneOffset.UTC)
                : null;
        OffsetDateTime paymentExpiresAt = order.getPaymentExpiresAt() == null
                ? null
                : order.getPaymentExpiresAt().atOffset(ZoneOffset.UTC);

        return new AcceptPurchaseRequestResponse(
                request.getId(),
                PurchaseRequestStatus.ACCEPTED,
                new AcceptPurchaseRequestResponse.OrderSummary(
                        order.getId(),
                        order.getStatus(),
                        order.getCodStatus(),
                        order.getPaymentMethod(),
                        order.getTransactionPrice(),
                        order.getShippingFee(),
                        order.getCodAmount(),
                        order.getPlatformFeeRate(),
                        order.getPlatformFeeAmount(),
                        order.getSellerPayoutAmount(),
                        createdAt.atOffset(ZoneOffset.UTC),
                        pickupDeadline,
                        paymentExpiresAt
                )
        );
    }

    @Transactional
    public PurchaseRequestResponse reject(
            Long currentUserId,
            String rawRequestId
    ) {
        // 1. Kiểm tra requestId.
        Long requestId = parseRequestId(rawRequestId);

        // 2. Đọc listingId trước để thống nhất thứ tự khóa
        // với C05.
        Long listingId = purchaseRequestRepository
                .findListingIdByRequestId(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 3. Khóa bài đăng trước.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 4. Sau đó khóa yêu cầu mua.
        PurchaseRequest request = purchaseRequestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        User seller = listing.getSeller();

        // 5. Người ngoài giao dịch nhận 404; chỉ buyer (đối tác còn lại) mới nhận 403.
        boolean isSeller = seller.getId().equals(currentUserId);
        boolean isBuyer = request.getBuyer().getId().equals(currentUserId);
        if (!isSeller && !isBuyer) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_FOUND
            );
        }
        if (!isSeller || seller.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.NOT_LISTING_OWNER
            );
        }

        // 6. Kiểm tra trạng thái tài khoản người bán.
        if (seller.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (!isEligible(seller)) {
            throw new BusinessException(
                    ErrorCode.PARTICIPANT_NOT_ELIGIBLE
            );
        }

        // 7. Nếu đã REJECTED, trả kết quả cũ.
        // Không cập nhật respondedAt hay gửi thông báo lại.
        if (request.getStatus()
                == PurchaseRequestStatus.REJECTED) {

            return getDetail(currentUserId, rawRequestId);
        }

        // 8. Các trạng thái khác PENDING không được từ chối.
        if (request.getStatus()
                != PurchaseRequestStatus.PENDING) {

            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_PENDING
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // 9. Kiểm tra thời hạn 48 giờ.
        // Đúng thời điểm expiresAt vẫn hợp lệ.
        if (now.isAfter(request.getExpiresAt())) {

            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_EXPIRED
            );
        }

        // 10. Kiểm tra tình trạng bài đăng.
        if (listing.getStatus() != ListingStatus.AVAILABLE
                || listing.isDeleted()
                || listing.isAdminHidden()
                || listing.getHiddenReasonType() != null) {

            throw new BusinessException(
                    ErrorCode.LISTING_NOT_AVAILABLE
            );
        }

        if (listingRepository.countActiveOrders(listingId) > 0) {
            throw new BusinessException(
                    ErrorCode.LISTING_NOT_AVAILABLE
            );
        }

        // 11. Chuyển PENDING -> REJECTED.
        request.reject(now);

        // 12. Tạo thông báo cho người mua.
        notificationRepository.save(
                Notification.purchaseRequestUpdated(
                        request.getBuyer(),
                        requestId,
                        "Yêu cầu mua của bạn đã bị người bán từ chối."
                )
        );

        // 13. Tái sử dụng C04 để trả DTO đầy đủ.
        return getDetail(currentUserId, rawRequestId);
    }

    @Transactional
    public PurchaseRequestResponse withdraw(
            Long currentUserId,
            String rawRequestId
    ) {
        // 1. Kiểm tra requestId.
        Long requestId = parseRequestId(rawRequestId);

        // 2. Lấy listingId để thống nhất thứ tự khóa.
        Long listingId = purchaseRequestRepository
                .findListingIdByRequestId(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 3. Khóa bài đăng trước, giống C05/C06.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 4. Khóa yêu cầu mua.
        PurchaseRequest request = purchaseRequestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PURCHASE_REQUEST_NOT_FOUND
                ));

        // 5. Người ngoài giao dịch nhận 404; chỉ seller (đối tác còn lại) mới nhận 403.
        User buyer = request.getBuyer();
        boolean isBuyer = buyer.getId().equals(currentUserId);
        boolean isSeller = listing.getSeller().getId().equals(currentUserId);
        if (!isBuyer && !isSeller) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_FOUND
            );
        }
        if (!isBuyer || buyer.getRole() != User.Role.USER) {
            throw new BusinessException(
                    ErrorCode.NOT_REQUEST_BUYER
            );
        }

        // 6. Retry an toàn: ENDED thì giữ nguyên.
        if (request.getStatus() == PurchaseRequestStatus.ENDED) {
            return getDetail(currentUserId, rawRequestId);
        }

        // 7. ACCEPTED phải xử lý bằng hủy đơn C10.
        if (request.getStatus()
                == PurchaseRequestStatus.ACCEPTED) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_ALREADY_ACCEPTED
            );
        }

        // 8. EXPIRED đã được lưu trước đó.
        // Controller sẽ trả lỗi 409.
        if (request.getStatus()
                == PurchaseRequestStatus.EXPIRED) {
            return getDetail(currentUserId, rawRequestId);
        }

        // 9. Các trạng thái khác không được rút.
        if (request.getStatus()
                != PurchaseRequestStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_NOT_PENDING
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // 10. Quá 48 giờ thì chuyển EXPIRED.
        if (now.isAfter(request.getExpiresAt())) {
            request.expire();

            return getDetail(currentUserId, rawRequestId);
        }

        // 11. PENDING còn hạn -> ENDED.
        request.withdraw();

        // 12. Thông báo cho người bán.
        notificationRepository.save(
                Notification.purchaseRequestUpdated(
                        listing.getSeller(),
                        requestId,
                        "Người mua đã rút yêu cầu mua."
                )
        );

        // 13. Trả DTO chi tiết mới nhất.
        return getDetail(currentUserId, rawRequestId);
    }


}
