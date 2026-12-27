package com.revo.backend.statistics.controller;

import com.revo.backend.statistics.dto.UserStatisticsResponse;
import com.revo.backend.statistics.service.UserStatisticsService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/statistics")
public class UserStatisticsController {

    private final UserStatisticsService userStatisticsService;

    public UserStatisticsController(UserStatisticsService userStatisticsService) {
        this.userStatisticsService = userStatisticsService;
    }

    /**
     * U01: Xem thống kê bán hàng và mua hàng cá nhân của tài khoản USER hiện tại.
     */
    @GetMapping
    public UserStatisticsResponse getMyStatistics(
            @RequestParam(defaultValue = "ALL") String period,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return userStatisticsService.getMyStatistics(userId, period);
    }
}
