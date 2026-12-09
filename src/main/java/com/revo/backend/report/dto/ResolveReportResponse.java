package com.revo.backend.report.dto;

public record ResolveReportResponse(
        ReportResponse report,
        String restrictionEffect,
        Long restrictionId
) {}