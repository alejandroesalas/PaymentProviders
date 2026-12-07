package com.aesalas.paymentlab.provider;

import com.aesalas.paymentlab.domain.Order;
import com.aesalas.paymentlab.domain.PaymentStatus;
import com.aesalas.paymentlab.domain.ProviderType;
import org.springframework.http.HttpHeaders;

public interface PaymentProvider {

    ProviderType type();

    PaymentInit createPayment(Order order);

    PaymentStatus fetchStatus(String externalPaymentId);

    ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body);
}
