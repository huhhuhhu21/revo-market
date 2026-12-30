package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.dto.AdminReturnHandoverFailedRequest;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminReturnHandoverFailedTest {

    private OrderRepository orderRepository;
    private ReturnRequestRepository returnRepository;
    private UserRepository userRepository;
    private NotificationRepository notificationRepository;
    private ReturnRequestService service;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        returnRepository = mock(ReturnRequestRepository.class);
        userRepository = mock(UserRepository.class);
        notificationRepository = mock(NotificationRepository.class);
        MediaService mediaService = mock(MediaService.class);
        ListingRepository listingRepository = mock(ListingRepository.class);
        OrderTimeoutConfig timeoutConfig = new OrderTimeoutConfig(
                2880, 2880, 1440, 2880, 2880, 4320, 15, 15
        );
        service = new ReturnRequestService(
                orderRepository,
                returnRepository,
                userRepository,
                notificationRepository,
                mediaService,
                listingRepository,
                timeoutConfig
        );
    }

    @Test
    void shouldMarkReturnHandoverFailedLockOrderFirstAndNotifyBothParties() {
        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        Order order = makeOrder(100L, buyer, seller, OrderStatus.DELIVERED, CodStatus.HELD);

        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(3);
        LocalDateTime approvedAt = LocalDateTime.now(ZoneOffset.UTC).minusHours(1);
        ReturnRequest returnRequest = ReturnRequest.create(order, buyer, "Hàng lỗi", List.of("k1"), createdAt, 1440);
        ReflectionTestUtils.setField(returnRequest, "id", 50L);
        returnRequest.sellerAgree("Đồng ý", approvedAt, 2880);

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(returnRepository.findOrderIdByReturnId(50L)).thenReturn(Optional.of(100L));
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(returnRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(returnRequest));
        when(orderRepository.appendReturnHandoverFailedEvent(
                eq(100L), eq(50L), eq(1L), anyString(), anyString(), eq("Người mua không bàn giao hàng trả"), any()
        )).thenReturn(1);

        OffsetDateTime actualAt = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5);
        ReturnRequestResponse response = service.recordReturnHandoverFailed(
                1L,
                "50",
                new AdminReturnHandoverFailedRequest(actualAt, "  Người mua không bàn giao hàng trả  ")
        );

        assertEquals(ReturnStatus.HANDOVER_EXPIRED, response.status());
        assertEquals("Người mua không bàn giao hàng trả", response.adminReason());
        assertEquals(1L, response.returnShipperId());
        assertFalse(response.canRecordHandover());

        InOrder inOrder = inOrder(orderRepository, returnRepository);
        inOrder.verify(orderRepository).findByIdForUpdate(100L);
        inOrder.verify(returnRepository).findByIdForUpdate(50L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> notifCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationRepository).saveAll(notifCaptor.capture());
        assertEquals(2, notifCaptor.getValue().size());
        assertTrue(notifCaptor.getValue().stream().allMatch(n -> "RETURN_HANDOVER_FAILED".equals(n.getType())));

        // Idempotent retry by same shipper with same reason -> 200 OK without duplicate events/notifications
        ReturnRequestResponse retry = service.recordReturnHandoverFailed(
                1L,
                "50",
                new AdminReturnHandoverFailedRequest(actualAt, "Người mua không bàn giao hàng trả")
        );
        assertEquals(ReturnStatus.HANDOVER_EXPIRED, retry.status());
        verify(orderRepository, times(1)).appendReturnHandoverFailedEvent(
                anyLong(), anyLong(), anyLong(), anyString(), anyString(), anyString(), any()
        );
        verify(notificationRepository, times(1)).saveAll(anyList());
    }

    @Test
    void shouldRejectBlankReasonAdminActorAndNonAwaitingHandoverStatus() {
        BusinessException blankReasonEx = assertThrows(
                BusinessException.class,
                () -> service.recordReturnHandoverFailed(
                        1L,
                        "50",
                        new AdminReturnHandoverFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "   ")
                )
        );
        assertEquals(ErrorCode.VALIDATION_ERROR, blankReasonEx.getErrorCode());

        User admin = makeUser(99L, User.Role.ADMIN, User.Status.ACTIVE);
        when(userRepository.findById(99L)).thenReturn(Optional.of(admin));
        BusinessException adminForbiddenEx = assertThrows(
                BusinessException.class,
                () -> service.recordReturnHandoverFailed(
                        99L,
                        "51",
                        new AdminReturnHandoverFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "Không liên lạc được")
                )
        );
        assertEquals(ErrorCode.FORBIDDEN, adminForbiddenEx.getErrorCode());

        User shipper = makeUser(1L, User.Role.SHIPPER, User.Status.ACTIVE);
        User buyer = makeUser(2L, User.Role.USER, User.Status.ACTIVE);
        User seller = makeUser(3L, User.Role.USER, User.Status.ACTIVE);
        Order order = makeOrder(100L, buyer, seller, OrderStatus.DELIVERED, CodStatus.HELD);
        ReturnRequest pendingReturn = ReturnRequest.create(
                order, buyer, "Hàng lỗi", List.of("k1"), LocalDateTime.now(ZoneOffset.UTC).minusHours(1), 1440
        );
        ReflectionTestUtils.setField(pendingReturn, "id", 51L);

        when(userRepository.findById(1L)).thenReturn(Optional.of(shipper));
        when(returnRepository.findOrderIdByReturnId(51L)).thenReturn(Optional.of(100L));
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(returnRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(pendingReturn));

        BusinessException notAwaitingEx = assertThrows(
                BusinessException.class,
                () -> service.recordReturnHandoverFailed(
                        1L,
                        "51",
                        new AdminReturnHandoverFailedRequest(OffsetDateTime.now(ZoneOffset.UTC), "Không liên lạc được")
                )
        );
        assertEquals(ErrorCode.RETURN_NOT_AWAITING_HANDOVER, notAwaitingEx.getErrorCode());
    }

    private static User makeUser(Long id, User.Role role, User.Status status) {
        try {
            Constructor<User> ctor = User.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            User user = ctor.newInstance();
            ReflectionTestUtils.setField(user, "id", id);
            ReflectionTestUtils.setField(user, "role", role);
            ReflectionTestUtils.setField(user, "status", status);
            return user;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static Order makeOrder(Long id, User buyer, User seller, OrderStatus status, CodStatus codStatus) {
        try {
            Constructor<Order> ctor = Order.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Order order = ctor.newInstance();
            ReflectionTestUtils.setField(order, "id", id);
            ReflectionTestUtils.setField(order, "buyer", buyer);
            ReflectionTestUtils.setField(order, "seller", seller);
            ReflectionTestUtils.setField(order, "status", status);
            ReflectionTestUtils.setField(order, "codStatus", codStatus);
            return order;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
