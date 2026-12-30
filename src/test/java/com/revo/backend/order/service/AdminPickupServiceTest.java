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
import com.revo.backend.order.dto.AdminPickupResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderCancelCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminPickupServiceTest {

    private OrderRepository orderRepository;
    private ListingRepository listingRepository;
    private NotificationRepository notificationRepository;
    private UserRepository userRepository;
    private OrderPaymentEmailService orderPaymentEmailService;
    private ShipperPickupService service;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        listingRepository = mock(ListingRepository.class);
        notificationRepository = mock(NotificationRepository.class);
        userRepository = mock(UserRepository.class);
        orderPaymentEmailService = mock(OrderPaymentEmailService.class);

        OrderTimeoutConfig timeoutConfig = new OrderTimeoutConfig(
                2880L, 2880L, 1440L, 2880L, 2880L, 4320L, 15L, 15L
        );
        service = new ShipperPickupService(
                orderRepository,
                listingRepository,
                notificationRepository,
                userRepository,
                timeoutConfig,
                orderPaymentEmailService
        );
    }

    @Test
    void shouldCancelCodOrderAndReleaseListingWhenPickupFailed() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(50L, seller, ListingStatus.IN_TRANSACTION);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Order order = makePendingPickupOrder(
                100L, listing, buyer, seller, PaymentMethod.COD, CodStatus.NOT_COLLECTED, createdAt, null
        );

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(listingRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(listing));
        when(orderRepository.appendShipperPickupFailedEvents(eq(100L), anyString(), anyString(), eq(1L), eq("Người bán không nghe máy 3 lần"), any()))
                .thenReturn(1);
        mockResponseQueries(100L, List.of(
                new Object[]{"PICKUP_FAILED", createdAt.plusHours(1).atOffset(ZoneOffset.UTC).toString(), createdAt.plusHours(1).atOffset(ZoneOffset.UTC).toString(), "SHIPPER"},
                new Object[]{"ORDER_CANCELED", createdAt.plusHours(1).atOffset(ZoneOffset.UTC).toString(), createdAt.plusHours(1).atOffset(ZoneOffset.UTC).toString(), "SHIPPER"}
        ));

        OffsetDateTime actualAt = createdAt.plusHours(1).atOffset(ZoneOffset.UTC);
        AdminPickupResponse response = service.markPickupFailed(
                1L,
                "100",
                new AdminPickupFailedRequest(actualAt, "  Người bán không nghe máy 3 lần  ")
        );

        assertEquals(100L, response.id());
        assertEquals(1L, response.shipperId());
        assertEquals(OrderStatus.CANCELED, response.status());
        assertEquals(CodStatus.NO_COLLECTION, response.codStatus());
        assertEquals(OrderCancelCode.PICKUP_FAILED, order.getCancelCode());
        assertEquals("Người bán không nghe máy 3 lần", order.getCancelReason());
        assertEquals(shipper, order.getCanceledBy());
        assertEquals(shipper, order.getShipper());
        assertNotNull(order.getCanceledAt());
        assertNull(order.getCodRefundedAt());
        assertEquals(ListingStatus.AVAILABLE, listing.getStatus());
        assertEquals(2, response.shippingTimeline().size());

        verify(orderRepository).saveAndFlush(order);
        verify(listingRepository).saveAndFlush(listing);
        verify(orderRepository, never()).appendCodRefundedEvent(anyLong(), anyLong(), anyLong(), anyString(), anyString(), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> notifCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationRepository).saveAll(notifCaptor.capture());
        List<Notification> sent = notifCaptor.getValue();
        assertEquals(2, sent.size());
        assertTrue(sent.stream().allMatch(n -> "ORDER_PICKUP_FAILED".equals(n.getType())));
    }

    @Test
    void shouldRefundHeldOnlineOrderWhenPickupFailed() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(51L, seller, ListingStatus.IN_TRANSACTION);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(3).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime paidAt = createdAt.plusMinutes(5);
        Order order = makePendingPickupOrder(
                101L, listing, buyer, seller, PaymentMethod.ONLINE, CodStatus.HELD, createdAt, paidAt
        );

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(orderRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(order));
        when(listingRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(listing));
        when(orderRepository.appendShipperPickupFailedEvents(eq(101L), anyString(), anyString(), eq(1L), eq("Người bán từ chối bàn giao hàng"), any()))
                .thenReturn(1);
        when(orderRepository.appendCodRefundedEvent(eq(101L), eq(2L), eq(1_025_000L), anyString(), eq("Người bán từ chối bàn giao hàng"), any()))
                .thenReturn(1);
        mockResponseQueries(101L, List.of());

        OffsetDateTime actualAt = paidAt.plusHours(1).atOffset(ZoneOffset.UTC);
        AdminPickupResponse response = service.markPickupFailed(
                1L,
                "101",
                new AdminPickupFailedRequest(actualAt, "Người bán từ chối bàn giao hàng")
        );

        assertEquals(OrderStatus.CANCELED, response.status());
        assertEquals(CodStatus.REFUNDED, response.codStatus());
        assertNotNull(order.getCodRefundedAt());
        assertEquals(OrderCancelCode.PICKUP_FAILED, order.getCancelCode());
        assertEquals(ListingStatus.AVAILABLE, listing.getStatus());

        verify(orderRepository).appendCodRefundedEvent(
                eq(101L), eq(2L), eq(1_025_000L), anyString(), eq("Người bán từ chối bàn giao hàng"), any()
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> notifCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationRepository).saveAll(notifCaptor.capture());
        List<Notification> sent = notifCaptor.getValue();
        assertEquals(3, sent.size());
        assertEquals(2, sent.stream().filter(n -> "ORDER_PICKUP_FAILED".equals(n.getType())).count());
        assertEquals(1, sent.stream().filter(n -> "COD_REFUNDED".equals(n.getType())).count());
        verify(orderPaymentEmailService).scheduleOnlineOrderRefundedEmail(order, "Người bán từ chối bàn giao hàng");
    }

    @Test
    void shouldBeIdempotentForSameShipperAndReason() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(52L, seller, ListingStatus.AVAILABLE);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Order order = makePendingPickupOrder(
                102L, listing, buyer, seller, PaymentMethod.COD, CodStatus.NOT_COLLECTED, createdAt, null
        );
        order.cancelBeforePickup(shipper, OrderCancelCode.PICKUP_FAILED, "Không liên lạc được", createdAt.plusHours(1));

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(orderRepository.findByIdForUpdate(102L)).thenReturn(Optional.of(order));
        mockResponseQueries(102L, List.of());

        AdminPickupResponse response = service.markPickupFailed(
                1L,
                "102",
                new AdminPickupFailedRequest(createdAt.plusHours(1).atOffset(ZoneOffset.UTC), "Không liên lạc được")
        );

        assertEquals(OrderStatus.CANCELED, response.status());
        verify(listingRepository, never()).findByIdForUpdate(anyLong());
        verify(orderRepository, never()).saveAndFlush(any());
        verify(notificationRepository, never()).saveAll(any());
    }

    @Test
    void shouldRejectConflictWhenAlreadyPickupFailedWithDifferentReason() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(53L, seller, ListingStatus.AVAILABLE);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Order order = makePendingPickupOrder(
                103L, listing, buyer, seller, PaymentMethod.COD, CodStatus.NOT_COLLECTED, createdAt, null
        );
        order.cancelBeforePickup(shipper, OrderCancelCode.PICKUP_FAILED, "Lý do cũ", createdAt.plusHours(1));

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(orderRepository.findByIdForUpdate(103L)).thenReturn(Optional.of(order));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L,
                "103",
                new AdminPickupFailedRequest(createdAt.plusHours(1).atOffset(ZoneOffset.UTC), "Lý do khác")
        ));
        assertEquals(ErrorCode.ORDER_NOT_READY_FOR_PICKUP, ex.getErrorCode());
    }

    @Test
    void shouldRejectWhenAlreadyPickedUpInTransit() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User otherShipper = makeUser(8L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(54L, seller, ListingStatus.IN_TRANSACTION);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(3).truncatedTo(ChronoUnit.MILLIS);
        Order order = makePendingPickupOrder(
                104L, listing, buyer, seller, PaymentMethod.COD, CodStatus.NOT_COLLECTED, createdAt, null
        );
        order.recordPickedUp(shipper, createdAt.plusHours(1), createdAt.plusHours(1));

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(userRepository.findById(8L)).thenReturn(Optional.of(otherShipper));
        when(orderRepository.findByIdForUpdate(104L)).thenReturn(Optional.of(order));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L,
                "104",
                new AdminPickupFailedRequest(createdAt.plusHours(2).atOffset(ZoneOffset.UTC), "Hủy lấy hàng")
        ));
        assertEquals(ErrorCode.PICKUP_ALREADY_RECORDED, ex.getErrorCode());

        BusinessException otherEx = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                8L,
                "104",
                new AdminPickupFailedRequest(createdAt.plusHours(2).atOffset(ZoneOffset.UTC), "Hủy lấy hàng")
        ));
        assertEquals(ErrorCode.ORDER_ASSIGNED_TO_OTHER_SHIPPER, otherEx.getErrorCode());
    }

    @Test
    void shouldRejectInvalidActualAtBeforePickupBaseOrInFuture() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        ProductListing listing = makeListing(55L, seller, ListingStatus.IN_TRANSACTION);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        Order order = makePendingPickupOrder(
                105L, listing, buyer, seller, PaymentMethod.COD, CodStatus.NOT_COLLECTED, createdAt, null
        );

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(orderRepository.findByIdForUpdate(105L)).thenReturn(Optional.of(order));

        BusinessException beforeCreated = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L,
                "105",
                new AdminPickupFailedRequest(createdAt.minusMinutes(1).atOffset(ZoneOffset.UTC), "Lý do")
        ));
        assertEquals(ErrorCode.PICKUP_TIME_INVALID, beforeCreated.getErrorCode());

        BusinessException inFuture = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L,
                "105",
                new AdminPickupFailedRequest(OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(10), "Lý do")
        ));
        assertEquals(ErrorCode.PICKUP_TIME_INVALID, inFuture.getErrorCode());
    }

    @Test
    void shouldRejectValidationAndAuthorizationErrors() {
        BusinessException badId = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L, "abc", new AdminPickupFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "Lý do")
        ));
        assertEquals(ErrorCode.INVALID_ORDER_ID, badId.getErrorCode());

        BusinessException blankReason = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                1L, "106", new AdminPickupFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "   ")
        ));
        assertEquals(ErrorCode.VALIDATION_ERROR, blankReason.getErrorCode());

        User regularUser = makeUser(9L, User.Role.USER, User.Status.ACTIVE);
        when(userRepository.findById(9L)).thenReturn(Optional.of(regularUser));
        BusinessException forbidden = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                9L, "106", new AdminPickupFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "Lý do")
        ));
        assertEquals(ErrorCode.FORBIDDEN, forbidden.getErrorCode());

        // ADMIN cũng bị chặn sau khi tách quyền SHIPPER.
        User admin = makeUser(10L, User.Role.ADMIN, User.Status.ACTIVE);
        when(userRepository.findById(10L)).thenReturn(Optional.of(admin));
        BusinessException adminForbidden = assertThrows(BusinessException.class, () -> service.markPickupFailed(
                10L, "106", new AdminPickupFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "Lý do")
        ));
        assertEquals(ErrorCode.FORBIDDEN, adminForbidden.getErrorCode());
    }

    private void mockResponseQueries(Long orderId, List<Object[]> timeline) {
        List<Object[]> conditions = new java.util.ArrayList<>();
        conditions.add(new Object[]{orderId, 0, 0});
        when(orderRepository.findOrderUiConditions(List.of(orderId))).thenReturn(conditions);
        when(orderRepository.findShippingTimeline(orderId)).thenReturn(timeline);
    }

    private static User makeUser(Long id, User.Role role, User.Status status) {
        User user = instantiate(User.class);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "role", role);
        ReflectionTestUtils.setField(user, "status", status);
        ReflectionTestUtils.setField(user, "fullName", "User " + id);
        return user;
    }

    private static ProductListing makeListing(Long id, User seller, ListingStatus status) {
        ProductListing listing = instantiate(ProductListing.class);
        ReflectionTestUtils.setField(listing, "id", id);
        ReflectionTestUtils.setField(listing, "seller", seller);
        ReflectionTestUtils.setField(listing, "status", status);
        ReflectionTestUtils.setField(listing, "title", "Test Listing");
        return listing;
    }

    private static Order makePendingPickupOrder(
            Long id,
            ProductListing listing,
            User buyer,
            User seller,
            PaymentMethod paymentMethod,
            CodStatus codStatus,
            LocalDateTime createdAt,
            LocalDateTime codCollectedAt
    ) {
        Order order = instantiate(Order.class);
        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "listing", listing);
        ReflectionTestUtils.setField(order, "buyer", buyer);
        ReflectionTestUtils.setField(order, "seller", seller);
        ReflectionTestUtils.setField(order, "transactionPrice", 1_000_000L);
        ReflectionTestUtils.setField(order, "shippingFee", 25_000L);
        ReflectionTestUtils.setField(order, "codAmount", 1_025_000L);
        ReflectionTestUtils.setField(order, "paymentMethod", paymentMethod);
        ReflectionTestUtils.setField(order, "status", OrderStatus.PENDING_PICKUP);
        ReflectionTestUtils.setField(order, "codStatus", codStatus);
        ReflectionTestUtils.setField(order, "codCollectedAt", codCollectedAt);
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
