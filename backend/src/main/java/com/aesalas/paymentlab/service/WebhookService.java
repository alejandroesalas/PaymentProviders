package com.aesalas.paymentlab.service;

import com.aesalas.paymentlab.domain.ProviderType;
import com.aesalas.paymentlab.domain.WebhookEvent;
import com.aesalas.paymentlab.provider.PaymentProvider;
import com.aesalas.paymentlab.provider.PaymentProviderRegistry;
import com.aesalas.paymentlab.provider.ProviderWebhookEvent;
import com.aesalas.paymentlab.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final PaymentProviderRegistry providers;
    private final WebhookEventRepository webhookRepo;

    public WebhookService(PaymentProviderRegistry providers, WebhookEventRepository webhookRepo) {
        this.providers = providers;
        this.webhookRepo = webhookRepo;
    }

    @Transactional
    public WebhookOutcome process(ProviderType providerType, HttpHeaders headers, String body) {
        PaymentProvider provider = providers.get(providerType);
        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        if (!event.signatureValid()) {
            log.warn("Invalid webhook signature for provider={} eventId={}", providerType, event.eventId());
            return WebhookOutcome.INVALID_SIGNATURE;
        }

        Optional<WebhookEvent> existing = webhookRepo.findByProviderAndEventId(provider.type(), event.eventId());
        if (existing.isPresent()) {
            log.info("Duplicate webhook ignored provider={} eventId={}", providerType, event.eventId());
            return WebhookOutcome.DUPLICATE;
        }

        WebhookEvent record = new WebhookEvent(
                UUID.randomUUID(),
                provider.type(),
                event.eventId(),
                event.eventType(),
                event.payload(),
                true
        );
        webhookRepo.save(record);

        // TODO: dispatch to payment update handler once providers are implemented
        record.markProcessed();

        return WebhookOutcome.ACCEPTED;
    }

    public enum WebhookOutcome { ACCEPTED, DUPLICATE, INVALID_SIGNATURE }
}
