package com.revo.backend.report.dto;

import com.revo.backend.report.entity.ReportResolutionAction;
import com.revo.backend.report.entity.ReportStatus;
import com.revo.backend.report.entity.ReportType;
import java.time.OffsetDateTime;
import java.util.List;

public record ReportResponse(
        Long id,
        ReportType type,
        ReportStatus status,
        Long reporterId,
        Long reportedUserId,
        Long orderId,
        String content,
        List<String> evidenceImages,
        String evidenceVideoUrl,
        ReportResolutionAction resolutionAction,
        String resolutionReason,
        Long resolvedBy,
        OffsetDateTime createdAt,
        OffsetDateTime resolvedAt
) {}