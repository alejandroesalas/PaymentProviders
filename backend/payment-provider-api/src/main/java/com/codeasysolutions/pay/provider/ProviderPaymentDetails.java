package com.codeasysolutions.pay.provider;

import com.codeasysolutions.pay.domain.PaymentStatus;

import java.util.Map;

/**
 * Snapshot returned by {@link PaymentProvider#fetchDetails} — used by webhook handling
 * (to resolve the authoritative status from the gateway) and by the reconciliation job.
 *
 * <p>{@code externalReference} is the id we gave to the provider at init time (our
 * {@code order.id} UUID). The webhook service uses it to correlate the incoming payment
 * id back to the right local {@code Order}.</p>
 */
public record ProviderPaymentDetails(
        String externalPaymentId,
        String externalReference,
        PaymentStatus status,
        Map<String, Object> raw
) { }
