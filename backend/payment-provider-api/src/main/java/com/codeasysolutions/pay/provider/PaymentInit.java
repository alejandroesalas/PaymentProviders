package com.codeasysolutions.pay.provider;

import java.util.Map;

/**
 * Result of {@link PaymentProvider#createPayment}.
 *
 * <p>Two id fields reflect the two-step model common to most gateways:
 * <ul>
 *   <li>{@code providerReferenceId}: the "setup" object the provider returned at init time
 *       (MercadoPago {@code preference_id}, PayPal {@code order_id}, Stripe
 *       {@code PaymentIntent.id}). Always populated.</li>
 *   <li>{@code externalPaymentId}: the actual payment id. Usually {@code null} at init
 *       and filled later from the webhook; some flows (direct capture) return it immediately.</li>
 * </ul>
 */
public record PaymentInit(
        String providerReferenceId,
        String externalPaymentId,
        String initUrl,
        Map<String, Object> rawResponse
) { }
