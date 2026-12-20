package com.revo.backend.order.entity;

/**
 * Mã phân loại lý do hủy đơn chuẩn hóa lưu tại orders.cancel_code.
 */
public enum OrderCancelCode {
    BUYER_CANCEL_BEFORE_PICKUP,
    SELLER_CANCEL_BEFORE_PICKUP,
    BUYER_CANCEL_IN_TRANSIT,
    PAYMENT_EXPIRED,
    PICKUP_EXPIRED,
    PICKUP_FAILED,
    DELIVERY_FAILED,
    ADMIN_HIDE,
    USER_RESTRICTED
}
