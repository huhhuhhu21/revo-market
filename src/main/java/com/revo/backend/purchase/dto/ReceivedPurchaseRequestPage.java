package com.revo.backend.purchase.dto;

import java.util.List;

public record ReceivedPurchaseRequestPage(
        List<ReceivedPurchaseRequestItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {}
