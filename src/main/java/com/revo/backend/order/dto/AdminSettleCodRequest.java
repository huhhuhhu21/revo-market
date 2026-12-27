package com.revo.backend.order.dto;

import jakarta.validation.constraints.Size;

/**
 * D06b: Payload ghi chú tùy chọn khi ADMIN quyết toán COD thủ công.
 */
public record AdminSettleCodRequest(
        @Size(max = 500) String note
) {}
