package com.revo.backend.report.dto;

import java.util.List;

public record ReportPageResponse(
        List<ReportResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {}