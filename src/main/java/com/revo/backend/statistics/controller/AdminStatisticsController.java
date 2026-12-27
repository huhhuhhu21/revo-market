package com.revo.backend.statistics.controller;

import com.revo.backend.statistics.dto.AdminStatisticsResponse;
import com.revo.backend.statistics.service.AdminStatisticsService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/statistics")
public class AdminStatisticsController {

    private final AdminStatisticsService statisticsService;

    public AdminStatisticsController(AdminStatisticsService statisticsService) {
        this.statisticsService = statisticsService;
    }

    /**
     * G04: Xem thống kê tổng hợp toàn thời gian (không hỗ trợ lọc theo ngày).
     * Dùng HttpServletRequest thay vì @RequestParam Map để Swagger UI không hiển thị ô nhập query giả.
     */
    @GetMapping
    public AdminStatisticsResponse getStatistics(
            HttpServletRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return statisticsService.getStatistics(adminId, request.getParameterMap());
    }
}