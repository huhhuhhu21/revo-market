package com.revo.backend.statistics.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.statistics.dto.AdminStatisticsResponse;
import com.revo.backend.statistics.repository.AdminStatisticsRepository;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminStatisticsService {

    private final UserRepository userRepository;
    private final AdminStatisticsRepository statisticsRepository;

    public AdminStatisticsService(
            UserRepository userRepository,
            AdminStatisticsRepository statisticsRepository
    ) {
        this.userRepository = userRepository;
        this.statisticsRepository = statisticsRepository;
    }

    /**
     * G04: Thống kê tổng hợp toàn thời gian trong một transaction read-only
     * để bảo đảm snapshot nhất quán giữa các bảng users, product_listings và orders.
     */
    @Transactional(readOnly = true)
    public AdminStatisticsResponse getStatistics(
            Long adminId,
            Map<String, ?> queryParams
    ) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        // Từ chối mọi tham số lọc (ví dụ fromDate, toDate, period) để tránh hiểu nhầm có hỗ trợ lọc ngày
        if (queryParams != null && !queryParams.isEmpty()) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_STATISTICS_FILTER);
        }

        var users = statisticsRepository.fetchUserCounts();
        var listings = statisticsRepository.fetchListingCounts();
        var orders = statisticsRepository.fetchOrderAndCodCounts();

        long totalListings = listings.available()
                + listings.inTransaction()
                + listings.hidden()
                + listings.sold();

        long totalOrders = orders.processing()
                + orders.completed()
                + orders.canceled()
                + orders.returned();

        return new AdminStatisticsResponse(
                new AdminStatisticsResponse.UsersStats(
                        users.total(),
                        users.restricted()
                ),
                new AdminStatisticsResponse.ListingsStats(
                        totalListings,
                        new AdminStatisticsResponse.ListingByStatus(
                                listings.available(),
                                listings.inTransaction(),
                                listings.hidden(),
                                listings.sold()
                        ),
                        listings.deletedCount()
                ),
                new AdminStatisticsResponse.OrdersStats(
                        totalOrders,
                        new AdminStatisticsResponse.OrderByGroup(
                                orders.processing(),
                                orders.completed(),
                                orders.canceled(),
                                orders.returned()
                        )
                ),
                new AdminStatisticsResponse.CodStats(
                        new AdminStatisticsResponse.CodMetric(
                                orders.codHeldCount(),
                                orders.codHeldAmount()
                        ),
                        new AdminStatisticsResponse.CodMetric(
                                orders.codSettledCount(),
                                orders.codSettledAmount()
                        ),
                        new AdminStatisticsResponse.CodMetric(
                                orders.codRefundedCount(),
                                orders.codRefundedAmount()
                        )
                ),
                new AdminStatisticsResponse.RevenueStats(
                        new AdminStatisticsResponse.RecognizedRevenue(
                                orders.codSettledCount(),
                                orders.settledGmvVnd(),
                                orders.settledPlatformFeeVnd(),
                                orders.settledShippingFeeVnd(),
                                orders.settledSellerPayoutVnd()
                        ),
                        new AdminStatisticsResponse.PendingSettlementRevenue(
                                orders.codHeldCount(),
                                orders.heldGmvVnd(),
                                orders.heldPlatformFeeVnd(),
                                orders.heldShippingFeeVnd(),
                                orders.heldSellerPayoutVnd()
                        ),
                        new AdminStatisticsResponse.RefundedRevenue(
                                orders.codRefundedCount(),
                                orders.codRefundedAmount()
                        )
                )
        );
    }
}