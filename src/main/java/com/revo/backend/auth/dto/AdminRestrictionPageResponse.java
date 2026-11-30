
package com.revo.backend.auth.dto;

import java.util.List;

public record AdminRestrictionPageResponse(
        List<RestrictionResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {}
