package com.codeasysolutions.pay.web.dto;

import com.codeasysolutions.pay.domain.Payment;
import com.codeasysolutions.pay.domain.ProviderType;

import java.util.UUID;

public record InitiatePaymentResponse(
        UUID paymentId,
        UUID orderId,
        ProviderType provider,
        String providerReferenceId,
        String externalPaymentId,
        String initUrl,
        String status
) {
    public static InitiatePaymentResponse from(Payment payment) {
        return new InitiatePaymentResponse(
                payment.getId(),
                payment.getOrderId(),
                payment.getProvider(),
                payment.getProviderReferenceId(),
                payment.getExternalPaymentId(),
                payment.getInitUrl(),
                payment.getStatus().name()
        );
    }
}
