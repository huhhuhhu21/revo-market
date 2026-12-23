
package com.revo.backend.order.entity;

public enum ReturnStatus {
    PENDING_SELLER_RESPONSE,
    PENDING,
    AWAITING_HANDOVER,
    RETURNING,
    RETURNED,
    REJECTED,
    HANDOVER_EXPIRED
}
