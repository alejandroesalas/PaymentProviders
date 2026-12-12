package com.codeasysolutions.pay.service;

import com.codeasysolutions.pay.domain.*;
import com.codeasysolutions.pay.provider.PaymentProvider;
import com.codeasysolutions.pay.provider.PaymentProviderRegistry;
import com.codeasysolutions.pay.provider.ProviderPaymentDetails;
import com.codeasysolutions.pay.provider.ProviderWebhookEvent;
import com.codeasysolutions.pay.repository.OrderRepository;
import com.codeasysolutions.pay.repository.PaymentRepository;
import com.codeasysolutions.pay.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final PaymentProviderRegistry providers;
    private final WebhookEventRepository webhookRepo;
    private final OrderRepository orderRepo;
    private final PaymentRepository paymentRepo;

    public WebhookService(PaymentProviderRegistry providers,
                          WebhookEventRepository webhookRepo,
                          OrderRepository orderRepo,
                          PaymentRepository paymentRepo) {
        this.providers = providers;
        this.webhookRepo = webhookRepo;
        this.orderRepo = orderRepo;
        this.paymentRepo = paymentRepo;
    }

    @Transactional
    public WebhookOutcome process(ProviderType providerType, HttpHeaders headers, String body) {
        PaymentProvider provider = providers.get(providerType);
        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        if (!event.signatureValid()) {
            log.warn("Invalid webhook signature provider={} eventId={}", providerType, event.eventId());
            return WebhookOutcome.INVALID_SIGNATURE;
        }

        if (webhookRepo.existsByProviderAndEventId(provider.type(), event.eventId())) {
            log.info("Duplicate webhook ignored provider={} eventId={}", providerType, event.eventId());
            return WebhookOutcome.DUPLICATE;
        }

        WebhookEvent record = new WebhookEvent(
                UUID.randomUUID(),
                provider.type(),
                event.eventId(),
                event.eventType(),
                event.payload(),
                true);
        webhookRepo.save(record);

        PaymentStatus status = event.status();
        String externalReference = event.externalReference();
        String externalPaymentId = event.externalPaymentId();

        if (status == null || externalReference == null) {
            ProviderPaymentDetails details = provider.fetchDetails(event.externalPaymentId());
            if (status == null) {
                status = details.status();
            }
            if (externalReference == null) {
                externalReference = details.externalReference();
            }
        }

        applyPaymentUpdate(provider.type(), externalPaymentId, externalReference, status);

        record.markProcessed();
        return WebhookOutcome.ACCEPTED;
    }

    private void applyPaymentUpdate(ProviderType providerType, String externalPaymentId,
                                    String externalReference, PaymentStatus status) {
        if (externalReference == null) {
            log.warn("Webhook processed without external_reference; cannot correlate order. " +
                    "provider={} externalPaymentId={}", providerType, externalPaymentId);
            return;
        }

        UUID orderId = UUID.fromString(externalReference);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Order referenced by webhook not found: " + orderId));

        List<Payment> orderPayments = paymentRepo.findByOrderId(orderId);
        Payment payment = orderPayments.stream()
                .filter(p -> p.getProvider() == providerType)
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException(
                        "No payment for order " + orderId + " with provider " + providerType));

        if (externalPaymentId != null) {
            payment.setExternalPaymentId(externalPaymentId);
        }
        payment.setStatus(status);

        switch (status) {
            case APPROVED -> order.setStatus(OrderStatus.PAID);
            case REJECTED, CANCELLED -> order.setStatus(OrderStatus.FAILED);
            case REFUNDED -> order.setStatus(OrderStatus.REFUNDED);
            default -> { /* keep AWAITING_PAYMENT */ }
        }
    }

    public enum WebhookOutcome { ACCEPTED, DUPLICATE, INVALID_SIGNATURE }
}
