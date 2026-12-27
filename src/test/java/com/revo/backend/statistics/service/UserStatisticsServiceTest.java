package com.revo.backend.statistics.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.statistics.dto.UserStatisticsResponse;
import com.revo.backend.statistics.repository.UserStatisticsRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserStatisticsServiceTest {

    private UserRepository userRepository;
    private UserStatisticsRepository statisticsRepository;
    private UserStatisticsService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        statisticsRepository = mock(UserStatisticsRepository.class);
        service = new UserStatisticsService(userRepository, statisticsRepository);
    }

    @Test
    void allowsActiveAndRestrictedUserAndBlocksAdminAndUnverified() {
        User admin = mockUser(User.Role.ADMIN, User.Status.ACTIVE, true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        BusinessException adminEx = assertThrows(
                BusinessException.class, () -> service.getMyStatistics(1L, "ALL")
        );
        assertEquals(ErrorCode.FORBIDDEN, adminEx.getErrorCode());

        User pending = mockUser(User.Role.USER, User.Status.PENDING_VERIFICATION, false);
        when(userRepository.findById(2L)).thenReturn(Optional.of(pending));
        BusinessException unverifiedEx = assertThrows(
                BusinessException.class, () -> service.getMyStatistics(2L, "ALL")
        );
        assertEquals(ErrorCode.ACCOUNT_NOT_VERIFIED, unverifiedEx.getErrorCode());

        User restricted = mockUser(User.Role.USER, User.Status.RESTRICTED, true);
        when(userRepository.findById(3L)).thenReturn(Optional.of(restricted));
        stubZeroStats(3L);

        UserStatisticsResponse res = service.getMyStatistics(3L, " 7d ");
        assertEquals("7D", res.period());
        assertNotNull(res.fromAt());
        assertNotNull(res.toAt());
        assertEquals(0L, res.selling().listings().total());
        assertEquals(0L, res.buying().orders().total());
    }

    @Test
    void rejectsInvalidPeriodAndComputesThisMonthAtStartOfUtcMonth() {
        User user = mockUser(User.Role.USER, User.Status.ACTIVE, true);
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        stubZeroStats(10L);

        BusinessException badPeriod = assertThrows(
                BusinessException.class, () -> service.getMyStatistics(10L, "90D")
        );
        assertEquals(ErrorCode.INVALID_FILTER, badPeriod.getErrorCode());

        UserStatisticsResponse thisMonth = service.getMyStatistics(10L, "this_month");
        assertEquals("THIS_MONTH", thisMonth.period());
        assertEquals(1, thisMonth.fromAt().getDayOfMonth());
        assertEquals(0, thisMonth.fromAt().getHour());
        assertEquals(0, thisMonth.fromAt().getMinute());
        assertEquals(0, thisMonth.fromAt().getSecond());
        assertEquals(ZoneOffset.UTC, thisMonth.fromAt().getOffset());

        UserStatisticsResponse all = service.getMyStatistics(10L, "ALL");
        assertEquals("ALL", all.period());
        assertNull(all.fromAt());
    }

    private void stubZeroStats(Long userId) {
        when(statisticsRepository.fetchUserListingCounts(userId))
                .thenReturn(new UserStatisticsRepository.UserListingCounts(0, 0, 0, 0));
        when(statisticsRepository.fetchPendingRequestCounts(eq(userId), any(LocalDateTime.class)))
                .thenReturn(new UserStatisticsRepository.PendingRequestCounts(0, 0));
        when(statisticsRepository.fetchUserOrderAndFinanceCounts(eq(userId), any()))
                .thenReturn(new UserStatisticsRepository.UserOrderAndFinanceCounts(
                        0, 0, 0, 0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0, 0, 0
                ));
    }

    private static User mockUser(User.Role role, User.Status status, boolean emailVerified) {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(role);
        when(user.getStatus()).thenReturn(status);
        when(user.isEmailVerified()).thenReturn(emailVerified);
        return user;
    }
}
