package com.revo.backend.statistics.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.statistics.dto.UserStatisticsResponse;
import com.revo.backend.statistics.repository.UserStatisticsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
public class UserStatisticsService {

    private final UserRepository userRepository;
    private final UserStatisticsRepository statisticsRepository;

    public UserStatisticsService(
            UserRepository userRepository,
            UserStatisticsRepository statisticsRepository
    ) {
        this.userRepository = userRepository;
        this.statisticsRepository = statisticsRepository;
    }

    /**
     * U01: Thống kê cá nhân cho USER đã xác minh email (gồm cả ACTIVE và RESTRICTED).
     */
    @Transactional(readOnly = true)
    public UserStatisticsResponse getMyStatistics(Long userId, String rawPeriod) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }

        String period = rawPeriod == null
                ? "ALL"
                : rawPeriod.trim().toUpperCase(Locale.ROOT);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime fromAt = switch (period) {
            case "ALL" -> null;
            case "7D" -> now.minusDays(7);
            case "30D" -> now.minusDays(30);
            case "THIS_MONTH" -> now.withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
            default -> throw new BusinessException(ErrorCode.INVALID_FILTER);
        };

        var listings = statisticsRepository.fetchUserListingCounts(userId);
        var pending = statisticsRepository.fetchPendingRequestCounts(userId, now);
        var orders = statisticsRepository.fetchUserOrderAndFinanceCounts(userId, fromAt);

        long totalListings = listings.available()
                + listings.inTransaction()
                + listings.hidden()
                + listings.sold();

        long sellingTotalOrders = orders.sellingProcessing()
                + orders.sellingCompleted()
                + orders.sellingCanceled()
                + orders.sellingReturned();

        long buyingTotalOrders = orders.buyingProcessing()
                + orders.buyingCompleted()
                + orders.buyingCanceled()
                + orders.buyingReturned();

        return new UserStatisticsResponse(
                period,
                fromAt == null ? null : fromAt.atOffset(ZoneOffset.UTC),
                now.atOffset(ZoneOffset.UTC),
                new UserStatisticsResponse.SellingStats(
                        new UserStatisticsResponse.ListingStats(
                                totalListings,
                                listings.available(),
                                listings.inTransaction(),
                                listings.hidden(),
                                listings.sold()
                        ),
                        pending.pendingReceivedRequests(),
                        new UserStatisticsResponse.OrderGroupStats(
                                sellingTotalOrders,
                                orders.sellingProcessing(),
                                orders.sellingCompleted(),
                                orders.sellingCanceled(),
                                orders.sellingReturned()
                        ),
                        new UserStatisticsResponse.SellingFinanceStats(
                                orders.settledPayoutVnd(),
                                orders.pendingPayoutVnd(),
                                orders.totalPlatformFeeVnd(),
                                orders.completedGmvVnd()
                        )
                ),
                new UserStatisticsResponse.BuyingStats(
                        pending.pendingSentRequests(),
                        new UserStatisticsResponse.OrderGroupStats(
                                buyingTotalOrders,
                                orders.buyingProcessing(),
                                orders.buyingCompleted(),
                                orders.buyingCanceled(),
                                orders.buyingReturned()
                        ),
                        new UserStatisticsResponse.BuyingFinanceStats(
                                orders.completedSpentVnd(),
                                orders.heldAmountVnd(),
                                orders.refundedAmountVnd()
                        )
                )
        );
    }
}
