package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.location.service.ShippingFeeService;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.config.PlatformFeeConfig;
import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.job.AutoCompletionJob;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;
import com.revo.backend.purchase.service.PurchaseRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Wave1OrderAndReturnTest {

    private OrderRepository orderRepository;
    private ReturnRequestRepository returnRepository;
    private UserRepository userRepository;
    private NotificationRepository notificationRepository;
    private MediaService mediaService;
    private ListingRepository listingRepository;
    private PaymentTransactionRepository txRepository;
    private PurchaseRequestRepository purchaseRequestRepository;
    private OrderTimeoutConfig timeoutConfig;

    private OrderService orderService;
    private ReturnRequestService returnRequestService;
    private AutoCompletionService autoCompletionService;
    private AutoCompletionJob autoCompletionJob;
    private CodSettlementService codSettlementService;
    private PurchaseRequestService purchaseRequestService;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        returnRepository = mock(ReturnRequestRepository.class);
        userRepository = mock(UserRepository.class);
        notificationRepository = mock(NotificationRepository.class);
        mediaService = mock(MediaService.class);
        listingRepository = mock(ListingRepository.class);
        txRepository = mock(PaymentTransactionRepository.class);
        purchaseRequestRepository = mock(PurchaseRequestRepository.class);
        LocationService locationService = mock(LocationService.class);
        ShippingFeeService shippingFeeService = mock(ShippingFeeService.class);
        PlatformFeeService platformFeeService = new PlatformFeeService(new PlatformFeeConfig(
                100_000L,
                1_000_000L,
                new BigDecimal("10.00"),
                new BigDecimal("5.00"),
                new BigDecimal("3.00"),
                150_000L
        ));

        timeoutConfig = new OrderTimeoutConfig(2880L, 2880L, 2880L, 1440L, 2880L, 2880L, 4320L, 720L, 15L, 15L);
        OrderPaymentEmailService orderPaymentEmailService = mock(OrderPaymentEmailService.class);

        orderService = new OrderService(
                orderRepository,
                listingRepository,
                notificationRepository,
                timeoutConfig,
                txRepository,
                userRepository,
                orderPaymentEmailService
        );
        returnRequestService = new ReturnRequestService(
                orderRepository,
                returnRepository,
                userRepository,
                notificationRepository,
                mediaService,
                listingRepository,
                timeoutConfig
        );
        autoCompletionService = new AutoCompletionService(
                orderRepository,
                returnRepository,
                listingRepository,
                notificationRepository,
                timeoutConfig
        );
        autoCompletionJob = new AutoCompletionJob(
                orderRepository,
                autoCompletionService,
                timeoutConfig
        );
        codSettlementService = new CodSettlementService(
                orderRepository,
                returnRepository,
                notificationRepository,
                timeoutConfig
        );
        purchaseRequestService = new PurchaseRequestService(
                userRepository,
                listingRepository,
                purchaseRequestRepository,
                notificationRepository,
                orderRepository,
                timeoutConfig,
                locationService,
                shippingFeeService,
                platformFeeService,
                new ContactLeakFilter(),
                orderPaymentEmailService
        );
    }

    @Test
    void recordDeliveredSetsRecordedAtAndReturnWindowBaseFallsBackToDeliveredAt() {
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE, true);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE, true);
        ProductListing listing = makeListing(50L, seller, ListingStatus.IN_TRANSACTION);
        PurchaseRequest request = makePurchaseRequest(10L, listing, buyer, "0912345678", "123 Lê Lợi");

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(60).truncatedTo(ChronoUnit.MILLIS);
        Order order = makeOrder(100L, request, listing, buyer, seller, OrderStatus.IN_TRANSIT, CodStatus.NOT_COLLECTED, createdAt);
        ReflectionTestUtils.setField(order, "pickedUpAt", createdAt.plusHours(1));

        LocalDateTime actualAt = createdAt.plusHours(10); // 50h trước hiện tại
        LocalDateTime recordedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        order.recordDelivered(actualAt, recordedAt);

        assertEquals(OrderStatus.DELIVERED, order.getStatus());
        assertEquals(CodStatus.HELD, order.getCodStatus());
        assertEquals(actualAt, order.getDeliveredAt());
        assertEquals(recordedAt, order.getDeliveredRecordedAt());
        assertEquals(recordedAt, order.getReturnWindowBaseTime());

        // Kiểm tra fallback khi dữ liệu cũ chưa có deliveredRecordedAt
        ReflectionTestUtils.setField(order, "deliveredRecordedAt", null);
        assertEquals(actualAt, order.getReturnWindowBaseTime());
    }

    @Test
    void backdatedActualAtDoesNotShrink48hWindowForAutoCompleteReturnOrCodSettle() {
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE, true);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE, true);
        ProductListing listing = makeListing(50L, seller, ListingStatus.IN_TRANSACTION);
        PurchaseRequest request = makePurchaseRequest(10L, listing, buyer, "0912345678", "123 Lê Lợi");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime actualAt = now.minusHours(50);       // Lùi 50 giờ (> 48h)
        LocalDateTime recordedAt = now.minusHours(1);      // Hệ thống mới ghi nhận 1 giờ trước

        Order deliveredOrder = makeOrder(101L, request, listing, buyer, seller, OrderStatus.DELIVERED, CodStatus.HELD, now.minusHours(60));
        ReflectionTestUtils.setField(deliveredOrder, "pickedUpAt", now.minusHours(55));
        ReflectionTestUtils.setField(deliveredOrder, "deliveredAt", actualAt);
        ReflectionTestUtils.setField(deliveredOrder, "deliveredRecordedAt", recordedAt);
        ReflectionTestUtils.setField(deliveredOrder, "codCollectedAt", recordedAt);

        // 1. AutoCompletionJob / AutoCompletionService KHÔNG tự hoàn thành sớm dù deliveredAt đã quá 48h.
        when(orderRepository.findAutoCompletableOrderIds(any(LocalDateTime.class), eq(0L)))
                .thenReturn(List.of(101L));
        when(orderRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(deliveredOrder));

        autoCompletionJob.run();

        assertEquals(OrderStatus.DELIVERED, deliveredOrder.getStatus());
        assertNull(deliveredOrder.getCompletedAt());
        verify(orderRepository, never()).saveAndFlush(any());

        // 2. C09 vẫn báo canRequestReturn = true cho buyer.
        mockOrderDetailQueries(101L, deliveredOrder, buyer, false);
        OrderDetailResponse detail = orderService.getOrderDetail(2L, "101");
        assertTrue(detail.canRequestReturn());

        // 3. D01 vẫn tạo yêu cầu trả hàng thành công trong đủ 48h tính từ recordedAt.
        when(userRepository.findById(2L)).thenReturn(Optional.of(buyer));
        when(returnRepository.findByOrder_Id(101L)).thenReturn(Optional.empty());
        MediaService.ReturnEvidenceTicket ticket = new MediaService.ReturnEvidenceTicket(
                "staging/returns/0123456789abcdef0123456789abcdef.png",
                "returns/101/0123456789abcdef0123456789abcdef.png"
        );
        when(mediaService.validateReturnEvidenceTicket("tok-1", 2L, 101L, true)).thenReturn(ticket);
        when(mediaService.presignReturnEvidenceUrl(ticket.destinationKey())).thenReturn("https://r2.test/returns/101/img.png");
        when(returnRepository.saveAndFlush(any(ReturnRequest.class))).thenAnswer(inv -> {
            ReturnRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 701L);
            return r;
        });
        when(orderRepository.appendReturnRequestedEvent(eq(101L), eq(701L), eq(2L), anyString(), any()))
                .thenReturn(1);
        when(userRepository.findAllByRoleAndStatus(User.Role.ADMIN, User.Status.ACTIVE)).thenReturn(List.of());

        ReturnRequestService.CreateResult result = returnRequestService.create(
                2L,
                "101",
                new CreateReturnRequest("Sản phẩm lỗi màn hình", List.of(new CreateReturnRequest.EvidenceImage("tok-1")))
        );
        assertTrue(result.created());
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, result.response().status());

        // 4. CodSettlementService và Order.settleCod KHÔNG quyết toán COD khi deliveredAt quá 72h nhưng deliveredRecordedAt chưa đủ 72h.
        Order completedOrder = makeOrder(102L, request, listing, buyer, seller, OrderStatus.COMPLETED, CodStatus.HELD, now.minusHours(90));
        ReflectionTestUtils.setField(completedOrder, "pickedUpAt", now.minusHours(85));
        ReflectionTestUtils.setField(completedOrder, "deliveredAt", now.minusHours(80));
        ReflectionTestUtils.setField(completedOrder, "deliveredRecordedAt", now.minusHours(20));
        ReflectionTestUtils.setField(completedOrder, "completedAt", now.minusHours(19));
        ReflectionTestUtils.setField(completedOrder, "codCollectedAt", now.minusHours(20));

        when(orderRepository.findByIdForUpdate(102L)).thenReturn(Optional.of(completedOrder));
        assertFalse(codSettlementService.settleIfEligible(102L));
        assertEquals(CodStatus.HELD, completedOrder.getCodStatus());
        assertThrows(IllegalStateException.class, () -> completedOrder.settleCod(now, 4320L));
    }

    @Test
    void returnRequestExpiredWhenRecordedAtExceeds48Hours() {
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE, true);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE, true);
        ProductListing listing = makeListing(50L, seller, ListingStatus.IN_TRANSACTION);
        PurchaseRequest request = makePurchaseRequest(10L, listing, buyer, "0912345678", "123 Lê Lợi");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Order order = makeOrder(103L, request, listing, buyer, seller, OrderStatus.DELIVERED, CodStatus.HELD, now.minusHours(60));
        ReflectionTestUtils.setField(order, "deliveredAt", now.minusHours(50));
        ReflectionTestUtils.setField(order, "deliveredRecordedAt", now.minusHours(49));
        ReflectionTestUtils.setField(order, "codCollectedAt", now.minusHours(49));

        when(orderRepository.findByIdForUpdate(103L)).thenReturn(Optional.of(order));
        when(userRepository.findById(2L)).thenReturn(Optional.of(buyer));
        when(returnRepository.findByOrder_Id(103L)).thenReturn(Optional.empty());

        BusinessException ex = assertThrows(BusinessException.class, () -> returnRequestService.create(
                2L,
                "103",
                new CreateReturnRequest("Quá hạn 48h", List.of(new CreateReturnRequest.EvidenceImage("tok-1")))
        ));
        assertEquals(ErrorCode.RETURN_REQUEST_WINDOW_EXPIRED, ex.getErrorCode());
    }

    @Test
    void restrictedBuyerCanSeeCanRequestReturnTrueAndCreateReturnRequest() {
        User restrictedBuyer = makeUser(20L, User.Role.USER, User.Status.RESTRICTED, true);
        User seller = makeUser(21L, User.Role.USER, User.Status.ACTIVE, true);
        ProductListing listing = makeListing(51L, seller, ListingStatus.IN_TRANSACTION);
        PurchaseRequest request = makePurchaseRequest(11L, listing, restrictedBuyer, "0912345678", "45 Nguyễn Huệ");

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Order order = makeOrder(200L, request, listing, restrictedBuyer, seller, OrderStatus.DELIVERED, CodStatus.HELD, now.minusHours(5));
        ReflectionTestUtils.setField(order, "deliveredAt", now.minusHours(2));
        ReflectionTestUtils.setField(order, "deliveredRecordedAt", now.minusHours(1));
        ReflectionTestUtils.setField(order, "codCollectedAt", now.minusHours(1));

        // C09 báo canRequestReturn = true cho buyer RESTRICTED đã xác thực email
        mockOrderDetailQueries(200L, order, restrictedBuyer, false);
        OrderDetailResponse detail = orderService.getOrderDetail(20L, "200");
        assertTrue(detail.canRequestReturn());

        // D01 cho phép buyer RESTRICTED tạo yêu cầu trả hàng thành công
        when(orderRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(order));
        when(userRepository.findById(20L)).thenReturn(Optional.of(restrictedBuyer));
        when(returnRepository.findByOrder_Id(200L)).thenReturn(Optional.empty());
        MediaService.ReturnEvidenceTicket ticket = new MediaService.ReturnEvidenceTicket(
                "staging/returns/abcdef0123456789abcdef0123456789.png",
                "returns/200/abcdef0123456789abcdef0123456789.png"
        );
        when(mediaService.validateReturnEvidenceTicket("tok-restricted", 20L, 200L, true)).thenReturn(ticket);
        when(mediaService.presignReturnEvidenceUrl(ticket.destinationKey())).thenReturn("https://r2.test/returns/200/img.png");
        when(returnRepository.saveAndFlush(any(ReturnRequest.class))).thenAnswer(inv -> {
            ReturnRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 702L);
            return r;
        });
        when(orderRepository.appendReturnRequestedEvent(eq(200L), eq(702L), eq(20L), anyString(), any()))
                .thenReturn(1);
        when(userRepository.findAllByRoleAndStatus(User.Role.ADMIN, User.Status.ACTIVE)).thenReturn(List.of());

        ReturnRequestService.CreateResult created = returnRequestService.create(
                20L,
                "200",
                new CreateReturnRequest("Hàng không đúng mô tả", List.of(new CreateReturnRequest.EvidenceImage("tok-restricted")))
        );
        assertTrue(created.created());
        assertEquals(702L, created.response().id());
        assertEquals(ReturnStatus.PENDING_SELLER_RESPONSE, created.response().status());

        // Tài khoản chưa xác thực email vẫn bị chặn ở C09 và D01
        User unverifiedBuyer = makeUser(22L, User.Role.USER, User.Status.PENDING_VERIFICATION, false);
        Order unverifiedOrder = makeOrder(201L, request, listing, unverifiedBuyer, seller, OrderStatus.DELIVERED, CodStatus.HELD, now.minusHours(5));
        ReflectionTestUtils.setField(unverifiedOrder, "deliveredAt", now.minusHours(2));
        ReflectionTestUtils.setField(unverifiedOrder, "deliveredRecordedAt", now.minusHours(1));
        ReflectionTestUtils.setField(unverifiedOrder, "codCollectedAt", now.minusHours(1));

        mockOrderDetailQueries(201L, unverifiedOrder, unverifiedBuyer, false);
        assertFalse(orderService.getOrderDetail(22L, "201").canRequestReturn());

        when(orderRepository.findByIdForUpdate(201L)).thenReturn(Optional.of(unverifiedOrder));
        when(userRepository.findById(22L)).thenReturn(Optional.of(unverifiedBuyer));
        when(returnRepository.findByOrder_Id(201L)).thenReturn(Optional.empty());
        BusinessException unverifiedEx = assertThrows(BusinessException.class, () -> returnRequestService.create(
                22L,
                "201",
                new CreateReturnRequest("Lỗi", List.of(new CreateReturnRequest.EvidenceImage("tok-1")))
        ));
        assertEquals(ErrorCode.ACCOUNT_NOT_VERIFIED, unverifiedEx.getErrorCode());
    }

    @Test
    void c04AndC09MaskPhoneAndHideAddressLineForSellerButNotBuyerOrAdmin() {
        User admin = makeUser(1L, User.Role.ADMIN, User.Status.ACTIVE, true);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE, true);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE, true);
        ProductListing listing = makeListing(60L, seller, ListingStatus.IN_TRANSACTION);
        PurchaseRequest request = makePurchaseRequest(300L, listing, buyer, "0912345678", "123 Lê Lợi, Q1");

        // C04: PurchaseRequestService.getDetail
        when(purchaseRequestRepository.findById(300L)).thenReturn(Optional.of(request));
        when(purchaseRequestRepository.findOrderLinks(List.of(300L))).thenReturn(List.of());

        PurchaseRequestResponse sellerC04 = purchaseRequestService.getDetail(3L, "300");
        assertEquals("Nguyễn Văn Mua", sellerC04.deliveryContact().recipientName());
        assertEquals("09******78", sellerC04.deliveryContact().recipientPhone());
        assertNull(sellerC04.deliveryContact().deliveryAddressLine());
        assertEquals("Thành phố Hồ Chí Minh", sellerC04.deliveryContact().deliveryProvince());
        assertEquals("Phường Bến Thành", sellerC04.deliveryContact().deliveryWard());

        PurchaseRequestResponse buyerC04 = purchaseRequestService.getDetail(2L, "300");
        assertEquals("0912345678", buyerC04.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Q1", buyerC04.deliveryContact().deliveryAddressLine());

        // C04 với SĐT +84
        PurchaseRequest plus84Request = makePurchaseRequest(301L, listing, buyer, "+84912345678", "99 Hai Bà Trưng");
        when(purchaseRequestRepository.findById(301L)).thenReturn(Optional.of(plus84Request));
        when(purchaseRequestRepository.findOrderLinks(List.of(301L))).thenReturn(List.of());
        PurchaseRequestResponse sellerC04Plus84 = purchaseRequestService.getDetail(3L, "301");
        assertEquals("+84******78", sellerC04Plus84.deliveryContact().recipientPhone());
        assertNull(sellerC04Plus84.deliveryContact().deliveryAddressLine());

        // C09: OrderService.getOrderDetail
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Order order = makeOrder(400L, request, listing, buyer, seller, OrderStatus.PENDING_PICKUP, CodStatus.NOT_COLLECTED, now.minusHours(1));

        mockOrderDetailQueries(400L, order, seller, false);
        OrderDetailResponse sellerC09 = orderService.getOrderDetail(3L, "400");
        assertEquals("Nguyễn Văn Mua", sellerC09.deliveryContact().recipientName());
        assertEquals("09******78", sellerC09.deliveryContact().recipientPhone());
        assertNull(sellerC09.deliveryContact().deliveryAddressLine());
        assertEquals("Thành phố Hồ Chí Minh", sellerC09.deliveryContact().deliveryProvince());
        assertEquals("Phường Bến Thành", sellerC09.deliveryContact().deliveryWard());

        mockOrderDetailQueries(400L, order, buyer, false);
        OrderDetailResponse buyerC09 = orderService.getOrderDetail(2L, "400");
        assertEquals("0912345678", buyerC09.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Q1", buyerC09.deliveryContact().deliveryAddressLine());

        mockOrderDetailQueries(400L, order, admin, true);
        OrderDetailResponse adminC09 = orderService.getOrderDetail(1L, "400");
        assertEquals("0912345678", adminC09.deliveryContact().recipientPhone());
        assertEquals("123 Lê Lợi, Q1", adminC09.deliveryContact().deliveryAddressLine());
    }

    private void mockOrderDetailQueries(Long orderId, Order order, User viewer, boolean isAdmin) {
        when(userRepository.findById(viewer.getId())).thenReturn(Optional.of(viewer));
        if (isAdmin) {
            when(orderRepository.findOrderDetailById(orderId)).thenReturn(Optional.of(order));
        } else {
            when(orderRepository.findVisibleOrderDetail(orderId, viewer.getId())).thenReturn(Optional.of(order));
        }
        when(orderRepository.findShippingTimeline(orderId)).thenReturn(List.of());
        List<Object[]> uiRows = new ArrayList<>();
        uiRows.add(new Object[]{orderId, 0, 0});
        when(orderRepository.findOrderUiConditions(List.of(orderId))).thenReturn(uiRows);
        when(orderRepository.findReturnRequestId(orderId)).thenReturn(Optional.empty());
    }

    private static User makeUser(Long id, User.Role role, User.Status status, boolean emailVerified) {
        User user = instantiate(User.class);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "role", role);
        ReflectionTestUtils.setField(user, "status", status);
        ReflectionTestUtils.setField(user, "emailVerified", emailVerified);
        ReflectionTestUtils.setField(user, "fullName", "User " + id);
        ReflectionTestUtils.setField(user, "phone", "090000000" + (id % 10));
        ReflectionTestUtils.setField(user, "phoneVerified", true);
        return user;
    }

    private static ProductListing makeListing(Long id, User seller, ListingStatus status) {
        ProductListing listing = instantiate(ProductListing.class);
        ReflectionTestUtils.setField(listing, "id", id);
        ReflectionTestUtils.setField(listing, "seller", seller);
        ReflectionTestUtils.setField(listing, "status", status);
        ReflectionTestUtils.setField(listing, "title", "Điện thoại cũ");
        return listing;
    }

    private static PurchaseRequest makePurchaseRequest(
            Long id,
            ProductListing listing,
            User buyer,
            String phone,
            String addressLine
    ) {
        PurchaseRequest pr = instantiate(PurchaseRequest.class);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        ReflectionTestUtils.setField(pr, "id", id);
        ReflectionTestUtils.setField(pr, "listing", listing);
        ReflectionTestUtils.setField(pr, "buyer", buyer);
        ReflectionTestUtils.setField(pr, "offeredPrice", 1_000_000L);
        ReflectionTestUtils.setField(pr, "shippingFee", 25_000L);
        ReflectionTestUtils.setField(pr, "recipientName", "Nguyễn Văn Mua");
        ReflectionTestUtils.setField(pr, "recipientPhone", phone);
        ReflectionTestUtils.setField(pr, "deliveryAddressLine", addressLine);
        ReflectionTestUtils.setField(pr, "deliveryProvince", "Thành phố Hồ Chí Minh");
        ReflectionTestUtils.setField(pr, "deliveryWard", "Phường Bến Thành");
        ReflectionTestUtils.setField(pr, "status", PurchaseRequestStatus.PENDING);
        ReflectionTestUtils.setField(pr, "paymentMethod", PaymentMethod.COD);
        ReflectionTestUtils.setField(pr, "createdAt", now.minusHours(1));
        ReflectionTestUtils.setField(pr, "expiresAt", now.plusHours(47));
        return pr;
    }

    private static Order makeOrder(
            Long id,
            PurchaseRequest pr,
            ProductListing listing,
            User buyer,
            User seller,
            OrderStatus status,
            CodStatus codStatus,
            LocalDateTime createdAt
    ) {
        Order order = instantiate(Order.class);
        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "purchaseRequest", pr);
        ReflectionTestUtils.setField(order, "listing", listing);
        ReflectionTestUtils.setField(order, "buyer", buyer);
        ReflectionTestUtils.setField(order, "seller", seller);
        ReflectionTestUtils.setField(order, "transactionPrice", 1_000_000L);
        ReflectionTestUtils.setField(order, "shippingFee", 25_000L);
        ReflectionTestUtils.setField(order, "platformFeeRate", new BigDecimal("5.00"));
        ReflectionTestUtils.setField(order, "platformFeeAmount", 50_000L);
        ReflectionTestUtils.setField(order, "sellerPayoutAmount", 950_000L);
        ReflectionTestUtils.setField(order, "codAmount", 1_025_000L);
        ReflectionTestUtils.setField(order, "recipientName", pr.getRecipientName());
        ReflectionTestUtils.setField(order, "recipientPhone", pr.getRecipientPhone());
        ReflectionTestUtils.setField(order, "deliveryAddressLine", pr.getDeliveryAddressLine());
        ReflectionTestUtils.setField(order, "deliveryProvince", pr.getDeliveryProvince());
        ReflectionTestUtils.setField(order, "deliveryWard", pr.getDeliveryWard());
        ReflectionTestUtils.setField(order, "paymentMethod", PaymentMethod.COD);
        ReflectionTestUtils.setField(order, "status", status);
        ReflectionTestUtils.setField(order, "codStatus", codStatus);
        ReflectionTestUtils.setField(order, "createdAt", createdAt);
        ReflectionTestUtils.setField(order, "updatedAt", createdAt);
        return order;
    }

    private static <T> T instantiate(Class<T> type) {
        try {
            Constructor<T> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
