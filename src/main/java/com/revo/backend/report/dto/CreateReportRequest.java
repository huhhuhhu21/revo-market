package com.revo.backend.report.dto;

import java.util.List;

public record CreateReportRequest(
        String type,
        Long reportedUserId,
        Long orderId,
        String content,
        List<String> evidenceUploadTokens,
        String evidenceVideoUploadToken
) {
    public CreateReportRequest(
            String type,
            Long reportedUserId,
            Long orderId,
            String content,
            List<String> evidenceUploadTokens
    ) {
        this(type, reportedUserId, orderId, content, evidenceUploadTokens, null);
    }
}