package com.aesalas.paymentlab.provider;

import com.aesalas.paymentlab.domain.PaymentStatus;

import java.util.Map;

public record ProviderWebhookEvent(
        String eventId,
        String eventType,
        String externalPaymentId,
        PaymentStatus status,
        boolean signatureValid,
        Map<String, Object> payload
) { }
