package com.codeasysolutions.pay.provider;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.ProviderType;
import org.springframework.http.HttpHeaders;

import java.util.UUID;

public interface PaymentProvider {

    ProviderType type();

    /**
     * Create a payment attempt at the gateway.
     *
     * @param order the local order being paid
     * @param attemptId stable UUID that identifies this attempt; providers that support
     *                  idempotency (MercadoPago {@code X-Idempotency-Key}, Stripe
     *                  {@code Idempotency-Key}) must use it so retries don't duplicate.
     */
    PaymentInit createPayment(Order order, UUID attemptId);

    ProviderPaymentDetails fetchDetails(String externalPaymentId);

    ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body);
}
