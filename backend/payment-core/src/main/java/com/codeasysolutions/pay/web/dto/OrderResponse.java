package com.codeasysolutions.pay.web.dto;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        String externalReference,
        BigDecimal amount,
        String currency,
        OrderStatus status,
        String description,
        OffsetDateTime createdAt
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getExternalReference(),
                order.getAmount(),
                order.getCurrency(),
                order.getStatus(),
                order.getDescription(),
                order.getCreatedAt()
        );
    }
}
