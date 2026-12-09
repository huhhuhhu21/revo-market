package com.revo.backend.report.dto;

import java.util.List;

public record CreateReportRequest(
        String type,
        Long reportedUserId,
        Long orderId,
        String content,
        List<String> evidenceUploadTokens
) {}