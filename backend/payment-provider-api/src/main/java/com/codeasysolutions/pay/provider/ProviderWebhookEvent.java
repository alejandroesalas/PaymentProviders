package com.codeasysolutions.pay.provider;

import com.codeasysolutions.pay.domain.PaymentStatus;

import java.util.Map;

/**
 * Normalized webhook notification.
 *
 * <p>{@code status} and {@code externalReference} are nullable because some gateways
 * (e.g. MercadoPago) notify "something changed for payment X" without including the
 * new state or the local order id — the service must call
 * {@link PaymentProvider#fetchDetails} to resolve them. Other gateways (e.g. Stripe
 * {@code payment_intent.succeeded}, Bold {@code SALE_APPROVED}) include both in the
 * event body and the extra fetch can be skipped.</p>
 *
 * <p>{@code externalReference} is the id we gave to the provider at init time (our
 * {@code order.id} UUID).</p>
 */
public record ProviderWebhookEvent(
        String eventId,
        String eventType,
        String externalPaymentId,
        String externalReference,
        PaymentStatus status,
        boolean signatureValid,
        Map<String, Object> payload
) { }
