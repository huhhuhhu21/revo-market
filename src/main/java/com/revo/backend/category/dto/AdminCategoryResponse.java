package com.revo.backend.category.dto;

import com.revo.backend.category.entity.CategoryStatus;
import java.time.OffsetDateTime;

public record AdminCategoryResponse(
        Long id,
        String name,
        CategoryStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {}