package com.codeasysolutions.pay.domain;

public enum OrderStatus {
    PENDING,
    AWAITING_PAYMENT,
    PAID,
    FAILED,
    EXPIRED,
    REFUNDED
}
