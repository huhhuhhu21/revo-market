package com.revo.backend.statistics.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.statistics.dto.AdminStatisticsResponse;
import com.revo.backend.statistics.repository.AdminStatisticsRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminStatisticsServiceTest {

    @Test
    void shouldReturnRevenueStatsSatisfyingAccountingBalanceEquation() {
        UserRepository userRepository = mock(UserRepository.class);
        AdminStatisticsRepository statisticsRepository = mock(AdminStatisticsRepository.class);

        User admin = mock(User.class);
        when(admin.getRole()).thenReturn(User.Role.ADMIN);
        when(admin.getStatus()).thenReturn(User.Status.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(java.util.Optional.of(admin));

        when(statisticsRepository.fetchUserCounts())
                .thenReturn(new AdminStatisticsRepository.UserCounts(50L, 2L));
        when(statisticsRepository.fetchListingCounts())
                .thenReturn(new AdminStatisticsRepository.ListingCounts(20L, 3L, 4L, 10L, 5L));

        // Ví dụ 2 đơn SETTLED:
        // Đơn 1: price=500_000, fee=25_000 (5%), payout=475_000, ship=25_000 -> cod=525_000
        // Đơn 2: price=2_000_000, fee=60_000 (3%), payout=1_940_000, ship=35_000 -> cod=2_035_000
        // Tổng SETTLED: gmv=2_500_000, fee=85_000, ship=60_000, payout=2_415_000, cod=2_560_000
        //
        // Ví dụ 1 đơn HELD:
        // Đơn 3: price=80_000, fee=8_000 (10%), payout=72_000, ship=15_000 -> cod=95_000
        when(statisticsRepository.fetchOrderAndCodCounts())
                .thenReturn(new AdminStatisticsRepository.OrderAndCodCounts(
                        3L, 2L, 1L, 1L,
                        1L, 95_000L,
                        2L, 2_560_000L,
                        1L, 225_000L,
                        2_500_000L, 85_000L, 60_000L, 2_415_000L,
                        80_000L, 8_000L, 15_000L, 72_000L
                ));

        AdminStatisticsService service = new AdminStatisticsService(userRepository, statisticsRepository);
        AdminStatisticsResponse response = service.getStatistics(1L, Map.of());

        AdminStatisticsResponse.RecognizedRevenue recognized = response.revenue().recognized();
        assertEquals(2L, recognized.orderCount());
        assertEquals(2_500_000L, recognized.gmvVnd());
        assertEquals(85_000L, recognized.platformFeeVnd());
        assertEquals(60_000L, recognized.shippingFeeVnd());
        assertEquals(2_415_000L, recognized.sellerPayoutVnd());

        // Phương trình cân bằng kế toán: cod.SETTLED.amountVnd == platformFeeVnd + shippingFeeVnd + sellerPayoutVnd
        assertEquals(
                response.cod().settled().amountVnd(),
                recognized.platformFeeVnd() + recognized.shippingFeeVnd() + recognized.sellerPayoutVnd()
        );
        assertEquals(recognized.gmvVnd(), recognized.platformFeeVnd() + recognized.sellerPayoutVnd());

        AdminStatisticsResponse.PendingSettlementRevenue pending = response.revenue().pendingSettlement();
        assertEquals(1L, pending.orderCount());
        assertEquals(
                response.cod().held().amountVnd(),
                pending.estimatedPlatformFeeVnd() + pending.shippingFeeVnd() + pending.estimatedSellerPayoutVnd()
        );
        assertEquals(pending.gmvVnd(), pending.estimatedPlatformFeeVnd() + pending.estimatedSellerPayoutVnd());

        AdminStatisticsResponse.RefundedRevenue refunded = response.revenue().refunded();
        assertEquals(response.cod().refunded().orderCount(), refunded.orderCount());
        assertEquals(response.cod().refunded().amountVnd(), refunded.refundedAmountVnd());
    }

    @Test
    void shouldRejectUnexpectedQueryParameters() {
        UserRepository userRepository = mock(UserRepository.class);
        AdminStatisticsRepository statisticsRepository = mock(AdminStatisticsRepository.class);

        User admin = mock(User.class);
        when(admin.getRole()).thenReturn(User.Role.ADMIN);
        when(admin.getStatus()).thenReturn(User.Status.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(java.util.Optional.of(admin));

        AdminStatisticsService service = new AdminStatisticsService(userRepository, statisticsRepository);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.getStatistics(1L, Map.of("fromDate", new String[]{"2026-01-01"}))
        );
        assertEquals(ErrorCode.UNSUPPORTED_STATISTICS_FILTER, ex.getErrorCode());
    }
}
