package com.aesalas.paymentlab.provider;

import com.aesalas.paymentlab.domain.PaymentStatus;

import java.util.Map;

/**
 * Normalized webhook notification.
 *
 * <p>{@code status} is nullable because some gateways (e.g. MercadoPago) notify "something
 * changed for payment X" without including the new state — the service must call
 * {@link PaymentProvider#fetchDetails} to resolve it. Other gateways (e.g. Stripe
 * {@code payment_intent.succeeded}) include the status in the event itself.</p>
 */
public record ProviderWebhookEvent(
        String eventId,
        String eventType,
        String externalPaymentId,
        PaymentStatus status,
        boolean signatureValid,
        Map<String, Object> payload
) { }
