package com.revo.backend.category.dto;

import java.util.List;

public record AdminCategoryPageResponse(
        List<AdminCategoryResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {}