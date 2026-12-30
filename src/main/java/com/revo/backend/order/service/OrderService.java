package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.util.ContactMaskingUtils;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.location.entity.ServiceWard;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.location.service.ShippingFeeService;
import com.revo.backend.order.dto.CreateOrderRequest;
import com.revo.backend.order.dto.OrderCardResponse;
import com.revo.backend.order.dto.OrderPageResponse;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.revo.backend.order.dto.OrderDetailResponse;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.CancelPendingResponse;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
public class OrderService {

    private static final int MAX_PAGE_SIZE = 50;

    private final OrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final NotificationRepository notificationRepository;
    private final OrderTimeoutConfig timeoutConfig;
    private final PaymentTransactionRepository txRepository;
    private final UserRepository userRepository;
    private final OrderPaymentEmailService orderPaymentEmailService;
    private final LocationService locationService;
    private final ShippingFeeService shippingFeeService;
    private final PlatformFeeService platformFeeService;
    private final ContactLeakFilter contactLeakFilter;

    @PersistenceContext
    private EntityManager entityManager;

    public OrderService(
            OrderRepository orderRepository,
            ListingRepository listingRepository,
            NotificationRepository notificationRepository,
            OrderTimeoutConfig timeoutConfig,
            PaymentTransactionRepository txRepository,
            UserRepository userRepository,
            OrderPaymentEmailService orderPaymentEmailService,
            LocationService locationService,
            ShippingFeeService shippingFeeService,
            PlatformFeeService platformFeeService,
            ContactLeakFilter contactLeakFilter
    ) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.notificationRepository = notificationRepository;
        this.timeoutConfig = timeoutConfig;
        this.txRepository = txRepository;
        this.userRepository = userRepository;
        this.orderPaymentEmailService = orderPaymentEmailService;
        this.locationService = locationService;
        this.shippingFeeService = shippingFeeService;
        this.platformFeeService = platformFeeService;
        this.contactLeakFilter = contactLeakFilter;
    }

    /**
     * Đặt mua trực tiếp đúng giá niêm yết (POST /api/v1/orders).
     * - ONLINE: tạo đơn PENDING_PAYMENT với hạn thanh toán app.timeout.payment-minutes (15 phút).
     * - COD: tạo thẳng đơn PENDING_PICKUP chờ lấy hàng.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderDetailResponse createOrder(Long buyerId, CreateOrderRequest input) {
        // 1. Đọc scalar sellerId không khóa để khóa User[S] theo thứ tự min(id) -> max(id)
        //    TRƯỚC khi khóa Listing[X] nhằm chống deadlock với AdminRestrictionService.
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

        ensureEligibleBuyer(buyer);

        if (orderRepository.countBuyerWithSavedAddress(buyerId) == 0) {
            throw new BusinessException(ErrorCode.DELIVERY_ADDRESS_REQUIRED);
        }

        String recipientName = requiredText(input.recipientName());
        String recipientPhone = requiredText(input.recipientPhone());
        String addressLine = requiredText(input.deliveryAddressLine());
        String province = requiredText(input.deliveryProvince());
        String ward = requiredText(input.deliveryWard());
        String note = input.note() == null ? null : input.note().trim();
        if (note != null && note.isEmpty()) {
            note = null;
        }
        if (note != null) {
            contactLeakFilter.validate(note);
        }

        if (!recipientPhone.matches("(?:0\\d{9}|\\+84\\d{9})")) {
            throw new BusinessException(ErrorCode.INVALID_DELIVERY_CONTACT);
        }
        if (recipientName.isEmpty() || addressLine.isEmpty()
                || province.isEmpty() || ward.isEmpty()) {
            throw new BusinessException(ErrorCode.DELIVERY_ADDRESS_REQUIRED);
        }

        ServiceWard canonicalDeliveryWard = locationService.requireActiveWard(province, ward);
        province = canonicalDeliveryWard.getProvince();
        ward = canonicalDeliveryWard.getName();

        if (sellerId == null) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }

        // 2. Khóa bài đăng để chống 2 người cùng đặt mua 1 sản phẩm độc bản.
        ProductListing listing = listingRepository.findByIdForUpdate(input.listingId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));

        if (listing.isDeleted()) {
            throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        }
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
                || !isEligibleParticipant(seller)
                || listingRepository.countActiveOrders(listing.getId()) > 0) {
            throw new BusinessException(ErrorCode.LISTING_NOT_AVAILABLE);
        }

        PaymentMethod paymentMethod = input.paymentMethod() == null
                ? PaymentMethod.COD
                : input.paymentMethod();

        ServiceWard fromWard = locationService.resolveWardForShipping(
                listing.getProvince(),
                listing.getWard()
        );
        long shippingFee = shippingFeeService.calculateFee(fromWard, canonicalDeliveryWard);

        long listedPrice = listing.getListedPrice();
        try {
            long totalAmount = Math.addExact(listedPrice, shippingFee);
            Math.multiplyExact(totalAmount, 100L);
        } catch (ArithmeticException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        listing.markInTransaction();
        listingRepository.saveAndFlush(listing);

        PlatformFeeService.PlatformFeeBreakdown platformFee =
                platformFeeService.calculate(listedPrice);

        Order newOrder = Order.createDirect(
                listing,
                buyer,
                seller,
                shippingFee,
                platformFee,
                recipientName,
                recipientPhone,
                addressLine,
                province,
                ward,
                note,
                paymentMethod,
                now,
                timeoutConfig.getPaymentMinutes()
        );

        try {
            newOrder = orderRepository.saveAndFlush(newOrder);
        } catch (DataIntegrityViolationException ex) {
            if (isOrderUniqueConflict(ex)) {
                throw new BusinessException(ErrorCode.ORDER_ALREADY_EXISTS);
            }
            throw ex;
        }

        if (paymentMethod == PaymentMethod.ONLINE) {
            String paymentDuration = OrderTimeoutConfig.formatDuration(
                    timeoutConfig.getPaymentMinutes()
            );
            notificationRepository.save(
                    Notification.orderCreatedOnline(seller, newOrder.getId(), paymentDuration)
            );
            orderPaymentEmailService.scheduleOrderAwaitingPaymentEmails(newOrder);
        } else {
            notificationRepository.save(
                    Notification.orderCreatedCod(seller, newOrder.getId())
            );
        }

        return getOrderDetail(buyerId, newOrder.getId().toString());
    }

    private static String requiredText(String value) {
        return value == null ? "" : value.trim();
    }

    private static void ensureEligibleBuyer(User user) {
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

    private static boolean isEligibleParticipant(User user) {
        return user.getRole() == User.Role.USER
                && user.getStatus() == User.Status.ACTIVE
                && user.isEmailVerified()
                && user.hasVerifiedPhone();
    }

    private static boolean isOrderUniqueConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null
                    && sql.getMessage().contains("uq_orders_active_listing")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }


    private record OrderUiConditions(
            boolean activeReturn,
            boolean cancelRequested,
            Long returnRequestId,
            String returnStatus
    ) {}

    @Transactional(readOnly = true)
    public OrderPageResponse getOrders(
            Long currentUserId,
            String role,
            String status,
            int page,
            int size
    ) {
        // 1. Chỉ tài khoản USER được dùng API danh sách đơn cá nhân (chặn ADMIN trả 403).
        User viewer = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (viewer.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        // 2. Kiểm tra phân trang (tối đa 50 phần tử/trang và chống tràn page * size).
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        // 2. Kiểm tra bộ lọc.
        String normalizedRole = normalizeRole(role);
        List<OrderStatus> statuses = resolveStatuses(status);

        // 3. Phân trang đơn của người đang đăng nhập trực tiếp tại DB.
        Page<Order> orderPage = orderRepository.findVisibleOrdersPage(
                currentUserId,
                normalizedRole,
                statuses,
                PageRequest.of(page, size)
        );

        List<Order> orders = orderPage.getContent();
        if (orders.isEmpty()) {
            return new OrderPageResponse(
                    List.of(),
                    orderPage.getNumber(),
                    orderPage.getSize(),
                    orderPage.getTotalElements(),
                    orderPage.hasNext()
            );
        }

        // 4. Kiểm tra các điều kiện thao tác.
        Map<Long, OrderUiConditions> conditions =
                loadUiConditions(orders);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        List<OrderCardResponse> result = new ArrayList<>(orders.size());

        // 5. Chuyển Entity sang DTO.
        for (Order order : orders) {

            boolean isBuyer = order.getBuyer()
                    .getId().equals(currentUserId);

            String roleInOrder = isBuyer
                    ? "BUYER"
                    : "SELLER";

            OrderUiConditions condition = conditions.get(
                    order.getId()
            );

            if (condition == null) {
                throw new IllegalStateException(
                        "Missing UI conditions for order "
                                + order.getId()
                );
            }

            boolean canPay = isBuyer
                    && order.getPaymentMethod() == PaymentMethod.ONLINE
                    && order.getStatus() == OrderStatus.PENDING_PAYMENT
                    && order.getPaymentExpiresAt() != null
                    && now.isBefore(order.getPaymentExpiresAt())
                    && !order.getListing().isAdminHidden()
                    && order.getBuyer().getStatus() == User.Status.ACTIVE
                    && order.getSeller().getStatus() == User.Status.ACTIVE;

            boolean canCancel = false;
            if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
                // Chỉ người mua được hủy đơn đang chờ thanh toán trực tuyến; khóa người bán.
                canCancel = isBuyer
                        && order.getPaymentExpiresAt() != null
                        && !now.isAfter(order.getPaymentExpiresAt());
            } else if (order.getStatus() == OrderStatus.PENDING_PICKUP) {
                canCancel = !now.isAfter(
                        order.getPickupBaseTime().plusMinutes(timeoutConfig.getPickupDeadlineMinutes())
                );
            } else if (order.getStatus() == OrderStatus.IN_TRANSIT) {
                canCancel = isBuyer && !condition.cancelRequested();
            }

            boolean canConfirmCompletion =
                    isBuyer
                            && order.getStatus() == OrderStatus.DELIVERED
                            && order.getDeliveredAt() != null
                            && order.getCodStatus() == CodStatus.HELD
                            && !condition.activeReturn();

            result.add(
                    new OrderCardResponse(
                            order.getId(),
                            buildListingRef(order, isBuyer, false),
                            roleInOrder,
                            order.getTransactionPrice(),
                            order.getShippingFee(),
                            order.getCodAmount(),
                            order.getPlatformFeeRate(),
                            order.getPlatformFeeAmount(),
                            order.getSellerPayoutAmount(),
                            order.getPaymentMethod(),
                            order.getStatus(),
                            order.getCodStatus(),
                            order.getCreatedAt().atOffset(ZoneOffset.UTC),
                            order.getUpdatedAt().atOffset(ZoneOffset.UTC),
                            canPay,
                            canCancel,
                            canConfirmCompletion,
                            condition.returnRequestId(),
                            condition.returnStatus(),
                            condition.cancelRequested()
                    )
            );
        }

        return new OrderPageResponse(
                result,
                orderPage.getNumber(),
                orderPage.getSize(),
                orderPage.getTotalElements(),
                orderPage.hasNext()
        );
    }

    private String normalizeRole(String role) {

        String value = role == null
                ? "ALL"
                : role.trim().toUpperCase(Locale.ROOT);

        if (!value.equals("ALL")
                && !value.equals("BUYER")
                && !value.equals("SELLER")) {

            throw new BusinessException(
                    ErrorCode.INVALID_ROLE_FILTER
            );
        }

        return value;
    }

    private List<OrderStatus> resolveStatuses(String status) {

        String value = status == null
                ? "ALL"
                : status.trim().toUpperCase(Locale.ROOT);

        return switch (value) {

            case "ALL" -> List.of(OrderStatus.values());

            case "PROCESSING" -> List.of(
                    OrderStatus.PENDING_PAYMENT,
                    OrderStatus.PENDING_PICKUP,
                    OrderStatus.IN_TRANSIT,
                    OrderStatus.DELIVERED
            );

            case "COMPLETED" -> List.of(
                    OrderStatus.COMPLETED
            );

            case "CANCELED" -> List.of(
                    OrderStatus.CANCELED
            );

            case "RETURNED" -> List.of(
                    OrderStatus.RETURNED
            );

            default -> throw new BusinessException(
                    ErrorCode.INVALID_STATUS_FILTER
            );
        };
    }

    private Map<Long, OrderUiConditions> loadUiConditions(
            List<Order> orders
    ) {
        Map<Long, OrderUiConditions> result = new HashMap<>();

        List<Long> ids = orders.stream()
                .map(Order::getId)
                .toList();

        // Chia nhóm để tránh câu truy vấn IN quá dài.
        final int batchSize = 500;

        for (int start = 0; start < ids.size(); start += batchSize) {

            int end = Math.min(
                    start + batchSize,
                    ids.size()
            );

            List<Long> batch = ids.subList(start, end);

            List<Object[]> rows =
                    orderRepository.findOrderUiConditions(batch);

            for (Object[] row : rows) {

                Long orderId = ((Number) row[0]).longValue();

                Long returnRequestId = (row.length > 3 && row[3] instanceof Number n)
                        ? n.longValue()
                        : null;
                String returnStatus = (row.length > 4 && row[4] != null)
                        ? String.valueOf(row[4])
                        : null;

                result.put(
                        orderId,
                        new OrderUiConditions(
                                sqlTrue(row[1]),
                                sqlTrue(row[2]),
                                returnRequestId,
                                returnStatus
                        )
                );
            }
        }

        return result;
    }

    private static boolean sqlTrue(Object value) {

        if (value instanceof Boolean bool) {
            return bool;
        }

        if (value instanceof Number number) {
            return number.intValue() != 0;
        }

        return "1".equals(String.valueOf(value));
    }

    /**
     * Đồng bộ chính xác quy tắc detailAccessible theo B03 (ListingService.getDetail):
     * - Chủ bài hoặc ADMIN ACTIVE: xem được nếu bài chưa bị xóa.
     * - Người mua: bài chưa xóa, không bị ADMIN ẩn, và (công khai khi seller ACTIVE + AVAILABLE/SOLD
     *   HOẶC buyer có đơn thuộc nhóm xem được trên bài IN_TRANSACTION/SOLD).
     */
    private OrderDetailResponse.ListingRef buildListingRef(
            Order order,
            boolean isBuyer,
            boolean isPrivilegedViewer
    ) {
        ProductListing listing = order.getListing();

        boolean detailAccessible;

        if (!isBuyer || isPrivilegedViewer) {
            detailAccessible = !listing.isDeleted();
        } else {
            User seller = order.getSeller();

            boolean publiclyAccessible =
                    seller.getStatus() == User.Status.ACTIVE
                            && (
                            listing.getStatus() == ListingStatus.AVAILABLE
                                    || listing.getStatus() == ListingStatus.SOLD
                    );

            boolean viewableOrder =
                    order.getStatus() == OrderStatus.PENDING_PAYMENT
                            || order.getStatus() == OrderStatus.PENDING_PICKUP
                            || order.getStatus() == OrderStatus.IN_TRANSIT
                            || order.getStatus() == OrderStatus.DELIVERED
                            || order.getStatus() == OrderStatus.COMPLETED;

            boolean transactionAccessible =
                    viewableOrder
                            && (
                            listing.getStatus() == ListingStatus.IN_TRANSACTION
                                    || listing.getStatus() == ListingStatus.SOLD
                    );

            detailAccessible =
                    !listing.isDeleted()
                            && !listing.isAdminHidden()
                            && (publiclyAccessible || transactionAccessible);
        }

        return new OrderDetailResponse.ListingRef(
                listing.getId(),
                detailAccessible ? listing.getTitle() : null,
                detailAccessible
        );
    }

    @Transactional(readOnly = true)
    public OrderDetailResponse getOrderDetail(
            Long currentUserId,
            String rawOrderId
    ) {
        // 1. Kiểm tra ID.
        Long orderId = parseOrderId(rawOrderId);

        // 2. Cho phép Buyer, Seller của đơn, ADMIN ACTIVE hoặc SHIPPER ACTIVE (đơn đang chờ lấy/được gán) đọc chi tiết đơn (C09).
        User viewer = userRepository.findById(currentUserId).orElse(null);
        boolean isAdmin = viewer != null
                && viewer.getRole() == User.Role.ADMIN
                && viewer.getStatus() == User.Status.ACTIVE;
        boolean isShipper = viewer != null
                && viewer.getRole() == User.Role.SHIPPER
                && viewer.getStatus() == User.Status.ACTIVE;

        Order order;
        if (isAdmin) {
            order = orderRepository.findOrderDetailById(orderId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        } else if (isShipper) {
            order = orderRepository.findOrderDetailById(orderId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
            boolean availableForPickup = order.getStatus() == OrderStatus.PENDING_PICKUP
                    && order.getShipper() == null;
            boolean assignedToShipper = order.getShipper() != null
                    && order.getShipper().getId().equals(currentUserId);
            boolean visibleViaReturn = !availableForPickup && !assignedToShipper
                    && orderRepository.countShipperVisibleReturnForOrder(orderId, currentUserId) > 0;
            if (!availableForPickup && !assignedToShipper && !visibleViaReturn) {
                throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
            }
        } else {
            order = orderRepository.findVisibleOrderDetail(orderId, currentUserId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        }

        boolean isPrivilegedViewer = isAdmin || isShipper;
        boolean isBuyer = !isPrivilegedViewer && order.getBuyer()
                .getId().equals(currentUserId);
        boolean isSeller = !isPrivilegedViewer && order.getSeller()
                .getId().equals(currentUserId);
        boolean isParticipant = isBuyer || isSeller;

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // 3. Đọc lịch sử vận chuyển.
        List<OrderDetailResponse.ShippingEvent> timeline =
                loadShippingTimeline(orderId);

        // 4. Đọc các điều kiện UI có sẵn từ C08.
        OrderUiConditions conditions =
                loadUiConditions(List.of(order)).get(orderId);

        if (conditions == null) {
            throw new IllegalStateException(
                    "Missing UI conditions for order " + orderId
            );
        }

        // 5. Kiểm tra xem đơn có yêu cầu trả hàng chưa.
        Long returnRequestId = orderRepository
                .findReturnRequestId(orderId)
                .orElse(null);

        // 6. Xác định tình trạng yêu cầu hủy khi vận chuyển.
        boolean cancellationRequested = false;
        boolean returnShippingCompleted = false;
        OffsetDateTime cancellationRequestedAt = null;

        for (OrderDetailResponse.ShippingEvent event : timeline) {

            if ("CANCEL_REQUESTED".equals(event.eventType())) {
                cancellationRequested = true;
                cancellationRequestedAt = event.recordedAt();
            }

            if ("RETURN_SHIPPING_COMPLETED".equals(
                    event.eventType())) {
                returnShippingCompleted = true;
            }
        }

        boolean returnShippingPending =
                order.getStatus() == OrderStatus.IN_TRANSIT
                        && cancellationRequested
                        && !returnShippingCompleted;

        // 7. Quyền thao tác mua/bán (ADMIN luôn có các cờ = false)
        boolean canPay = isBuyer
                && order.getPaymentMethod() == PaymentMethod.ONLINE
                && order.getStatus() == OrderStatus.PENDING_PAYMENT
                && order.getPaymentExpiresAt() != null
                && now.isBefore(order.getPaymentExpiresAt())
                && !order.getListing().isAdminHidden()
                && order.getBuyer().getStatus() == User.Status.ACTIVE
                && order.getSeller().getStatus() == User.Status.ACTIVE;

        boolean canCancel = false;
        if (isParticipant) {
            if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
                // Chỉ người mua được hủy đơn đang chờ thanh toán trực tuyến; khóa người bán.
                canCancel = isBuyer
                        && order.getPaymentExpiresAt() != null
                        && !now.isAfter(order.getPaymentExpiresAt());
            } else if (order.getStatus() == OrderStatus.PENDING_PICKUP) {
                canCancel = !now.isAfter(
                        order.getPickupBaseTime().plusMinutes(timeoutConfig.getPickupDeadlineMinutes())
                );
            } else if (order.getStatus() == OrderStatus.IN_TRANSIT) {
                canCancel = isBuyer && !conditions.cancelRequested();
            }
        }

        // 8. Quyền xác nhận hoàn thành.
        boolean canConfirmCompletion =
                isBuyer
                        && order.getStatus() == OrderStatus.DELIVERED
                        && order.getDeliveredAt() != null
                        && order.getCodStatus() == CodStatus.HELD
                        && !conditions.activeReturn();

        // 9. Quyền yêu cầu trả hàng.
        // Đã COMPLETED sớm vẫn có thể trả trong 48 giờ tính từ mốc hệ thống ghi nhận giao hàng.
        // Buyer bị RESTRICTED nhưng đã xác thực email vẫn được yêu cầu trả hàng cho đơn hợp lệ.
        boolean returnableStatus =
                order.getStatus() == OrderStatus.DELIVERED
                        || order.getStatus() == OrderStatus.COMPLETED;

        LocalDateTime returnWindowBase = order.getReturnWindowBaseTime();
        boolean withinReturnWindow =
                order.getDeliveredAt() != null
                        && returnWindowBase != null
                        && !now.isBefore(order.getDeliveredAt())
                        && !now.isAfter(
                        returnWindowBase.plusMinutes(timeoutConfig.getReturnWindowMinutes())
                );

        boolean canRequestReturn =
                isBuyer
                        && order.getBuyer().isEmailVerified()
                        && order.getBuyer().getStatus() != User.Status.PENDING_VERIFICATION
                        && returnableStatus
                        && withinReturnWindow
                        && order.getCodStatus() == CodStatus.HELD
                        && returnRequestId == null;

        boolean canSettleCod =
                isAdmin
                        && order.getStatus() == OrderStatus.COMPLETED
                        && order.getCodStatus() == CodStatus.HELD
                        && !conditions.activeReturn();

        // 10. Xác định người hủy nếu đã có.
        OrderDetailResponse.CancelActor canceledBy = null;

        if (order.getCanceledBy() != null) {

            Long canceledById = order.getCanceledBy().getId();

            String actorType;

            if (canceledById.equals(order.getBuyer().getId())) {
                actorType = "BUYER";
            } else if (canceledById.equals(order.getSeller().getId())) {
                actorType = "SELLER";
            } else if (order.getCanceledBy().getRole() == User.Role.SHIPPER) {
                actorType = "SHIPPER";
            } else {
                actorType = "ADMIN";
            }

            canceledBy = new OrderDetailResponse.CancelActor(
                    canceledById,
                    actorType
            );
        }

        // 11. Trả chi tiết đơn hàng.
        OffsetDateTime pickupDeadline = (order.getStatus() == OrderStatus.PENDING_PAYMENT
                || (order.getPaymentMethod() == PaymentMethod.ONLINE && order.getCodCollectedAt() == null))
                ? null
                : utc(order.getPickupBaseTime().plusMinutes(timeoutConfig.getPickupDeadlineMinutes()));

        // Phía người bán chỉ nhận SĐT đã che và ẩn địa chỉ chi tiết; BUYER, ADMIN và SHIPPER giữ nguyên đầy đủ.
        boolean isSellerViewer = isSeller;
        OrderDetailResponse.DeliveryContact deliveryContact = isSellerViewer
                ? new OrderDetailResponse.DeliveryContact(
                        order.getRecipientName(),
                        ContactMaskingUtils.maskPhone(order.getRecipientPhone()),
                        null,
                        order.getDeliveryProvince(),
                        order.getDeliveryWard()
                )
                : new OrderDetailResponse.DeliveryContact(
                        order.getRecipientName(),
                        order.getRecipientPhone(),
                        order.getDeliveryAddressLine(),
                        order.getDeliveryProvince(),
                        order.getDeliveryWard()
                );

        // Thông tin điểm lấy hàng trả cho SHIPPER, ADMIN và SELLER (ẩn với BUYER để chống lộ SĐT/địa chỉ riêng của shop).
        OrderDetailResponse.PickupContact pickupContact = (isAdmin || isShipper || isSeller)
                ? new OrderDetailResponse.PickupContact(
                        order.getSeller().getFullName(),
                        order.getSeller().getPhone(),
                        order.getListing().getPickupAddressLine(),
                        order.getListing().getProvince(),
                        order.getListing().getWard()
                )
                : null;

        OrderDetailResponse.Party shipperParty = order.getShipper() == null
                ? null
                : new OrderDetailResponse.Party(
                        order.getShipper().getId(),
                        order.getShipper().getFullName()
                );

        return new OrderDetailResponse(
                order.getId(),
                buildListingRef(order, isBuyer, isPrivilegedViewer),
                new OrderDetailResponse.Party(
                        order.getBuyer().getId(),
                        order.getBuyer().getFullName()
                ),
                new OrderDetailResponse.Party(
                        order.getSeller().getId(),
                        order.getSeller().getFullName()
                ),
                shipperParty,
                order.getTransactionPrice(),
                order.getPaymentMethod(),
                order.getShippingFee(),
                order.getCodAmount(),
                order.getPlatformFeeRate(),
                order.getPlatformFeeAmount(),
                order.getSellerPayoutAmount(),
                order.getNote(),
                order.getStatus(),
                order.getCodStatus(),
                deliveryContact,
                pickupContact,
                pickupDeadline,
                utc(order.getPaymentExpiresAt()),
                utc(order.getPickedUpAt()),
                utc(order.getDeliveredAt()),
                utc(order.getCompletedAt()),
                utc(order.getCanceledAt()),
                order.getCancelCode(),
                order.getCancelReason(),
                canceledBy,
                utc(order.getCodCollectedAt()),
                utc(order.getCodSettledAt()),
                utc(order.getCodRefundedAt()),
                new OrderDetailResponse.Cancellation(
                        returnShippingPending,
                        cancellationRequestedAt
                ),
                timeline,
                returnRequestId,
                utc(order.getCreatedAt()),
                utc(order.getUpdatedAt()),
                canPay,
                canCancel,
                canConfirmCompletion,
                canRequestReturn,
                canSettleCod
        );
    }

    private static Long parseOrderId(String rawOrderId) {

        if (rawOrderId == null
                || !rawOrderId.matches("[0-9]+")) {

            throw new BusinessException(
                    ErrorCode.INVALID_ORDER_ID
            );
        }

        try {
            long orderId = Long.parseLong(rawOrderId);

            if (orderId <= 0) {
                throw new BusinessException(
                        ErrorCode.INVALID_ORDER_ID
                );
            }

            return orderId;

        } catch (NumberFormatException ex) {
            throw new BusinessException(
                    ErrorCode.INVALID_ORDER_ID
            );
        }
    }

    private static OffsetDateTime utc(LocalDateTime value) {

        return value == null
                ? null
                : value.atOffset(ZoneOffset.UTC);
    }

    private List<OrderDetailResponse.ShippingEvent>
    loadShippingTimeline(Long orderId) {

        List<Object[]> rows =
                orderRepository.findShippingTimeline(orderId);

        List<OrderDetailResponse.ShippingEvent> events =
                new ArrayList<>();

        for (Object[] row : rows) {

            String eventType = row[0] == null
                    ? null
                    : row[0].toString();

            OffsetDateTime actualAt =
                    parseTimelineTime(row[1]);

            OffsetDateTime recordedAt =
                    parseTimelineTime(row[2]);

            String actorType = row[3] == null
                    ? null
                    : row[3].toString();

            events.add(
                    new OrderDetailResponse.ShippingEvent(
                            eventType,
                            actualAt,
                            recordedAt,
                            actorType
                    )
            );
        }

        return events;
    }

    private static OffsetDateTime parseTimelineTime(
            Object value
    ) {
        if (value == null) {
            return null;
        }

        try {
            return OffsetDateTime.parse(
                    value.toString()
            ).withOffsetSameInstant(ZoneOffset.UTC);

        } catch (DateTimeParseException ex) {
            throw new IllegalStateException(
                    "Invalid shipping timeline timestamp",
                    ex
            );
        }
    }

    public record CancelResult(
            OrderDetailResponse detail,
            CancelPendingResponse pending
    ) {}


    @Transactional
    public CancelResult cancelOrder(
            Long currentUserId,
            String rawOrderId,
            String rawReason
    ) {
        // 1. Kiểm tra dữ liệu đầu vào.
        Long orderId = parseOrderId(rawOrderId);

        if (rawReason == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        String reason = rawReason.trim();

        if (reason.isEmpty() || reason.length() > 2000) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }


        // 2. Khóa Order trước.
        // Các API thay đổi đơn/COD đều dùng thứ tự này.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));


        // 4. Kiểm tra người tham gia.
        boolean isBuyer = order.getBuyer().getId()
                .equals(currentUserId);

        boolean isSeller = order.getSeller().getId()
                .equals(currentUserId);

        if (!isBuyer && !isSeller) {
            // Tránh tiết lộ đơn hàng của người khác.
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_FOUND
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        String actorType = isBuyer ? "BUYER" : "SELLER";
        User actor = isBuyer
                ? order.getBuyer()
                : order.getSeller();

        // 5. Nhánh A: Chưa bàn giao hàng (gồm PENDING_PAYMENT và PENDING_PICKUP).
        if (order.getStatus() == OrderStatus.PENDING_PAYMENT
                || order.getStatus() == OrderStatus.PENDING_PICKUP) {

            // Khóa người bán hủy đơn khi người mua đang trong thời gian thanh toán trực tuyến.
            if (order.getStatus() == OrderStatus.PENDING_PAYMENT && !isBuyer) {
                throw new BusinessException(ErrorCode.SELLER_CANNOT_CANCEL_PENDING_PAYMENT);
            }

            boolean wasPendingPayment = order.getStatus() == OrderStatus.PENDING_PAYMENT;

            boolean expired = wasPendingPayment
                    ? (order.getPaymentExpiresAt() == null || now.isAfter(order.getPaymentExpiresAt()))
                    : now.isAfter(order.getPickupBaseTime().plusMinutes(timeoutConfig.getPickupDeadlineMinutes()));

            boolean invalidPaymentState = wasPendingPayment
                    ? order.getCodStatus() != CodStatus.NOT_COLLECTED
                    : !order.isValidPreDeliveryPaymentState();

            if (expired || order.getPickedUpAt() != null || invalidPaymentState) {
                throw new BusinessException(ErrorCode.ORDER_NOT_CANCELLABLE);
            }

            ProductListing listing = listingRepository
                    .findByIdForUpdate(order.getListing().getId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_CANCELLABLE));

            if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
                throw new BusinessException(ErrorCode.ORDER_NOT_CANCELLABLE);
            }

            boolean refundedOnline = order.getCodStatus() == CodStatus.HELD;
            OrderCancelCode cancelCode = isBuyer
                    ? OrderCancelCode.BUYER_CANCEL_BEFORE_PICKUP
                    : OrderCancelCode.SELLER_CANCEL_BEFORE_PICKUP;
            order.cancelBeforePickup(actor, cancelCode, reason, now);
            listing.releaseAfterCancellation();

            orderRepository.saveAndFlush(order);
            listingRepository.saveAndFlush(listing);
            if (wasPendingPayment) {
                txRepository.expirePendingByOrderId(orderId);
            }

            appendCancelEvent(orderId, "ORDER_CANCELED", actorType, currentUserId, reason, now);

            List<Notification> cancelNotifications = new ArrayList<>();
            User recipient = isBuyer ? order.getSeller() : order.getBuyer();
            cancelNotifications.add(
                    Notification.orderCancellation(recipient, orderId, false)
            );
            if (refundedOnline) {
                orderRepository.appendCodRefundedEvent(
                        orderId,
                        order.getBuyer().getId(),
                        order.getCodAmount(),
                        now.atOffset(ZoneOffset.UTC).toString(),
                        reason,
                        now
                );
                cancelNotifications.add(
                        Notification.onlineOrderRefunded(order.getBuyer(), orderId)
                );
                orderPaymentEmailService.scheduleOnlineOrderRefundedEmail(order, reason);
            }
            notificationRepository.saveAll(cancelNotifications);

            entityManager.refresh(order);
            return new CancelResult(getOrderDetail(currentUserId, rawOrderId), null);
        }

        // 6. Nhánh B: Hàng đang vận chuyển.
        if (order.getStatus() == OrderStatus.IN_TRANSIT) {

            if (!isBuyer) {
                throw new BusinessException(
                        ErrorCode.SELLER_CANNOT_CANCEL_IN_TRANSIT
                );
            }

            if (order.getPickedUpAt() == null
                    || !order.isValidPreDeliveryPaymentState()) {
                throw new BusinessException(
                        ErrorCode.ORDER_NOT_CANCELLABLE
                );
            }

            // Retry: không tạo thêm CANCEL_REQUESTED.
            List<Object[]> previous =
                    orderRepository.findCancellationRequests(orderId);

            if (!previous.isEmpty()) {
                Object[] event = previous.get(0);

                String previousReason = event[1] == null
                        ? null
                        : event[1].toString();
                String previousActorType = event.length > 2 && event[2] != null
                        ? event[2].toString()
                        : null;

                // Chỉ coi là idempotent retry khi chính BUYER đã gửi cùng lý do trước đó;
                // nếu ADMIN (giao thất bại) hoặc SYSTEM tạo CANCEL_REQUESTED thì ném 409.
                if (!"BUYER".equals(previousActorType)
                        || !Objects.equals(reason, previousReason)) {
                    throw new BusinessException(
                            ErrorCode.CANCELLATION_ALREADY_PENDING
                    );
                }

                OffsetDateTime requestedAt =
                        OffsetDateTime.parse(event[0].toString())
                                .withOffsetSameInstant(ZoneOffset.UTC);

                return new CancelResult(
                        null,
                        pendingResponse(orderId, requestedAt)
                );
            }

            // Ghi nhận yêu cầu, KHÔNG chuyển đơn sang CANCELED.
            OffsetDateTime requestedAt =
                    now.atOffset(ZoneOffset.UTC);

            int updated = orderRepository.appendCancelRequestedEvent(
                    orderId,
                    requestedAt.toString(),
                    "BUYER",
                    currentUserId,
                    reason,
                    OrderCancelCode.BUYER_CANCEL_IN_TRANSIT.name(),
                    now
            );
            if (updated != 1) {
                throw new IllegalStateException(
                        "Could not append cancel request event: " + orderId
                );
            }

            notificationRepository.save(
                    Notification.orderCancellation(
                            order.getSeller(),
                            orderId,
                            true
                    )
            );

            return new CancelResult(
                    null,
                    pendingResponse(orderId, requestedAt)
            );
        }

        // 7. Các trạng thái còn lại không thể hủy bằng C10.
        throw new BusinessException(
                ErrorCode.ORDER_NOT_CANCELLABLE
        );
    }

    // C11 - Người mua xác nhận hoàn thành đơn hàng đã giao.
    @Transactional
    public OrderDetailResponse confirmCompletion(
            Long currentUserId,
            String rawOrderId
    ) {
        Long orderId = parseOrderId(rawOrderId);

        // Khóa Order trước: nhất quán với D01, D08-D11 và job COD.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND
                ));

        boolean buyer = order.getBuyer().getId()
                .equals(currentUserId);
        boolean seller = order.getSeller().getId()
                .equals(currentUserId);

        if (!buyer) {
            // Người ngoài không được suy ra sự tồn tại của đơn.
            throw new BusinessException(seller
                    ? ErrorCode.ONLY_BUYER_CAN_CONFIRM
                    : ErrorCode.ORDER_NOT_FOUND);
        }

        // Kể cả buyer RESTRICTED vẫn được hoàn tất nghĩa vụ cũ.
        // Retry sau khi đã COMPLETED: trả trạng thái hiện tại,
        // không cập nhật completedAt hay thông báo.
        if (order.getStatus() == OrderStatus.COMPLETED) {
            return getOrderDetail(currentUserId, rawOrderId);
        }

        if (order.getStatus() != OrderStatus.DELIVERED
                || order.getDeliveredAt() == null) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_DELIVERED
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        if (now.isBefore(order.getDeliveredAt())
                || order.getCompletedAt() != null
                || order.getCodStatus() != CodStatus.HELD
                || order.getCodCollectedAt() == null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_COMPLETABLE
            );
        }

        // Tránh tranh chấp với D01: D01 cũng khóa hàng Order.
        List<Object[]> rows = orderRepository.findOrderUiConditions(
                List.of(orderId)
        );
        if (rows.size() != 1) {
            throw new IllegalStateException(
                    "Missing UI conditions for order " + orderId
            );
        }
        if (sqlTrue(rows.get(0)[1])) {
            throw new BusinessException(
                    ErrorCode.ORDER_HAS_ACTIVE_RETURN
            );
        }

        ProductListing listing = listingRepository.findByIdForUpdate(
                order.getListing().getId()
        ).orElseThrow(() -> new BusinessException(
                ErrorCode.ORDER_NOT_COMPLETABLE
        ));

        if (listing.getStatus() != ListingStatus.IN_TRANSACTION) {
            throw new BusinessException(
                    ErrorCode.ORDER_NOT_COMPLETABLE
            );
        }

        // Không thay đổi COD: hoàn tất giao dịch khác quyết toán COD.
        order.confirmCompleted(now);
        listing.markSoldAfterOrderCompletion();
        orderRepository.saveAndFlush(order);
        listingRepository.saveAndFlush(listing);

        String isoAt = now.atOffset(ZoneOffset.UTC).toString();
        int changed = orderRepository.appendShippingEvent(
                orderId,
                "ORDER_COMPLETED",
                isoAt,
                "BUYER",
                currentUserId,
                null,
                now
        );
        if (changed != 1) {
            throw new IllegalStateException(
                    "Could not append ORDER_COMPLETED event"
            );
        }

        notificationRepository.save(
                Notification.orderCompleted(order.getSeller(), orderId)
        );

        // Native UPDATE vừa sửa shipping_history, làm mới Order.
        entityManager.refresh(order);
        return getOrderDetail(currentUserId, rawOrderId);
    }

    private void appendCancelEvent(
            Long orderId,
            String eventType,
            String actorType,
            Long actorId,
            String reason,
            LocalDateTime now
    ) {
        String isoAt = now.atOffset(ZoneOffset.UTC)
                .toString();

        int updated = orderRepository.appendShippingEvent(
                orderId,
                eventType,
                isoAt,
                actorType,
                actorId,
                reason,
                now
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Could not append order event: " + orderId
            );
        }
    }

    private CancelPendingResponse pendingResponse(
            Long orderId,
            OffsetDateTime requestedAt
    ) {
        return new CancelPendingResponse(
                orderId,
                OrderStatus.IN_TRANSIT,
                "RETURN_SHIPPING_PENDING",
                requestedAt,
                "Yêu cầu hủy đã được ghi nhận. "
                        + "Đơn chỉ hủy khi hàng được chuyển về người bán."
        );
    }


}