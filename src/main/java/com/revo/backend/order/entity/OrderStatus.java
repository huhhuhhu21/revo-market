package com.revo.backend.order.entity;

public enum OrderStatus {
    PENDING_PAYMENT,
    PENDING_PICKUP,
    IN_TRANSIT,
    DELIVERED,
    COMPLETED,
    CANCELED,
    RETURNED
}