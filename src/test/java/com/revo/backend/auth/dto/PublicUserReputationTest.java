package com.revo.backend.auth.dto;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.OtpCodeRepository;
import com.revo.backend.auth.repository.RefreshTokenRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.auth.service.AuthService;
import com.revo.backend.auth.service.EmailOtpSender;
import com.revo.backend.auth.service.SmsOtpSender;
import com.revo.backend.auth.service.TokenService;
import com.revo.backend.chat.ws.ChatWebSocketHandler;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.order.repository.OrderRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PublicUserReputationTest {

    @Test
    void shouldReturnNullRatesForNewAccountWithZeroDenominator() {
        PublicUserProfileResponse.ReputationSummary summary =
                PublicUserProfileResponse.ReputationSummary.fromCounts(0, 0, 0, 0, 0, 0);

        assertEquals(0L, summary.totalCompletedOrders());
        assertEquals(0L, summary.seller().completedSalesCount());
        assertEquals(0L, summary.seller().returnedSalesCount());
        assertEquals(0L, summary.seller().sellerFaultCanceledCount());
        assertNull(summary.seller().fulfillmentRate());

        assertEquals(0L, summary.buyer().completedPurchasesCount());
        assertEquals(0L, summary.buyer().deliveryFailedCount());
        assertEquals(0L, summary.buyer().buyerFaultCanceledCount());
        assertNull(summary.buyer().receiveRate());
    }

    @Test
    void shouldRoundFulfillmentAndReceiveRatesToOneDecimalHalfUp() {
        // Seller: 2 completed, 0 returned, 1 seller-fault canceled -> 200 / 3 = 66.666... -> 66.7
        // Buyer:  5 completed, 1 delivery failed, 1 buyer-fault canceled -> 500 / 6 = 83.333... -> 83.3
        PublicUserProfileResponse.ReputationSummary summary =
                PublicUserProfileResponse.ReputationSummary.fromCounts(2, 0, 1, 5, 1, 1);

        assertEquals(7L, summary.totalCompletedOrders());
        assertEquals(new BigDecimal("66.7"), summary.seller().fulfillmentRate());
        assertEquals(new BigDecimal("83.3"), summary.buyer().receiveRate());

        // Exact midpoint x.x5 -> HALF_UP rounds up: 100 / 16 = 6.25 -> 6.3
        PublicUserProfileResponse.ReputationSummary midpoint =
                PublicUserProfileResponse.ReputationSummary.fromCounts(1, 7, 8, 1, 15, 15);
        assertEquals(new BigDecimal("6.3"), midpoint.seller().fulfillmentRate());
        assertEquals(new BigDecimal("6.3"), midpoint.buyer().receiveRate());
    }

    @Test
    void shouldNotPenalizeWhenOnlyOtherPartyCanceled() {
        // Khi chỉ bên kia hủy (sellerFaultCanceledCount = 0, returnedSalesCount = 0;
        // hoặc buyerFaultCanceledCount = 0), tỷ lệ giữ nguyên 100.0%.
        PublicUserProfileResponse.ReputationSummary summary =
                PublicUserProfileResponse.ReputationSummary.fromCounts(4, 0, 0, 3, 0, 0);

        assertEquals(7L, summary.totalCompletedOrders());
        assertEquals(new BigDecimal("100.0"), summary.seller().fulfillmentRate());
        assertEquals(new BigDecimal("100.0"), summary.buyer().receiveRate());
    }

    @Test
    void shouldReturnZeroPercentWhenAllOrdersFailedOrReturned() {
        PublicUserProfileResponse.ReputationSummary summary =
                PublicUserProfileResponse.ReputationSummary.fromCounts(0, 2, 1, 0, 2, 3);

        assertEquals(0L, summary.totalCompletedOrders());
        assertEquals(new BigDecimal("0.0"), summary.seller().fulfillmentRate());
        assertEquals(new BigDecimal("0.0"), summary.buyer().receiveRate());
    }

    @Test
    void shouldPopulateReputationInAuthServiceGetPublicProfile() {
        UserRepository userRepository = mock(UserRepository.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode("dummy-password-for-missing-user")).thenReturn("dummy-hash");

        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        when(user.getRole()).thenReturn(User.Role.USER);
        when(user.getStatus()).thenReturn(User.Status.ACTIVE);
        when(user.getFullName()).thenReturn("Nguyen Van A");
        when(user.getAvatarUrl()).thenReturn(null);
        when(user.getCreatedAt()).thenReturn(LocalDateTime.of(2026, 1, 1, 0, 0));

        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(orderRepository.findUserReputationCounts(42L))
                .thenReturn(new OrderRepository.UserReputationCounts(3, 1, 0, 2, 0, 0));

        AuthService authService = new AuthService(
                userRepository,
                mock(OtpCodeRepository.class),
                passwordEncoder,
                mock(EmailOtpSender.class),
                mock(SmsOtpSender.class),
                mock(TokenService.class),
                mock(RefreshTokenRepository.class),
                mock(EntityManager.class),
                mock(ChatWebSocketHandler.class),
                mock(LocationService.class),
                orderRepository
        );

        PublicUserProfileResponse response = authService.getPublicProfile(42L);

        assertNotNull(response.reputation());
        assertEquals(5L, response.reputation().totalCompletedOrders());
        assertEquals(new BigDecimal("75.0"), response.reputation().seller().fulfillmentRate());
        assertEquals(new BigDecimal("100.0"), response.reputation().buyer().receiveRate());
    }
}
