package com.aesalas.paymentlab.domain;

public enum OrderStatus {
    PENDING,
    AWAITING_PAYMENT,
    PAID,
    FAILED,
    EXPIRED,
    REFUNDED
}
