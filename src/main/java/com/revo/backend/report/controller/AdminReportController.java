package com.revo.backend.report.controller;

import com.revo.backend.report.dto.ReportPageResponse;
import com.revo.backend.report.dto.ResolveReportRequest;
import com.revo.backend.report.dto.ResolveReportResponse;
import com.revo.backend.report.service.ReportService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/reports")
public class AdminReportController {

    private final ReportService reportService;

    public AdminReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /**
     * E04: Hàng đợi và lịch sử xử lý báo cáo/khiếu nại cho ADMIN.
     */
    @GetMapping
    public ReportPageResponse getReports(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String reporterId,
            @RequestParam(required = false) String reportedUserId,
            @RequestParam(required = false) String orderId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return reportService.getAdminReports(
                adminId,
                type,
                status,
                reporterId,
                reportedUserId,
                orderId,
                page,
                size
        );
    }

    /**
     * E05: ADMIN giải quyết phản ánh (IGNORE hoặc RESTRICT_USER).
     */
    @PostMapping("/{reportId}/resolve")
    public ResponseEntity<ResolveReportResponse> resolve(
            @PathVariable String reportId,
            @RequestBody(required = false) ResolveReportRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                reportService.resolveReport(adminId, reportId, request)
        );
    }
}