package com.revo.backend.report.controller;

import com.revo.backend.report.dto.CreateReportRequest;
import com.revo.backend.report.dto.ReportPageResponse;
import com.revo.backend.report.dto.ReportResponse;
import com.revo.backend.report.service.ReportService;
import java.net.URI;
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
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /**
     * E01: Tạo báo cáo người dùng (USER_REPORT) hoặc khiếu nại đơn hàng (ORDER_COMPLAINT).
     */
    @PostMapping
    public ResponseEntity<ReportResponse> create(
            @RequestBody(required = false) CreateReportRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        ReportResponse response = reportService.createReport(userId, request);
        return ResponseEntity
                .created(URI.create("/api/v1/reports/" + response.id()))
                .body(response);
    }

    /**
     * E02: Danh sách phản ánh của chính người dùng đang đăng nhập.
     */
    @GetMapping("/mine")
    public ReportPageResponse getMyReports(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return reportService.getMyReports(userId, type, status, page, size);
    }

    /**
     * E03: Chi tiết phản ánh (chỉ người gửi hoặc ADMIN).
     */
    @GetMapping("/{reportId}")
    public ReportResponse getDetail(
            @PathVariable String reportId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return reportService.getReportDetail(userId, reportId);
    }
}