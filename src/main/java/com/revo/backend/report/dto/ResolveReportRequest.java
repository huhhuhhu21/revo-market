package com.revo.backend.report.dto;

public record ResolveReportRequest(
        String resolutionAction,
        String resolutionReason,
        Long targetUserId
) {}