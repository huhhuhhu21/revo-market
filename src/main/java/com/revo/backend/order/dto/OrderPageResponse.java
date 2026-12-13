package com.revo.backend.order.dto;

import java.util.List;

public record OrderPageResponse(
        List<OrderCardResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {}
