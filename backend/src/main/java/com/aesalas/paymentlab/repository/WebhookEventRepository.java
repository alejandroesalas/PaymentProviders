package com.aesalas.paymentlab.repository;

import com.aesalas.paymentlab.domain.ProviderType;
import com.aesalas.paymentlab.domain.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByProviderAndEventId(ProviderType provider, String eventId);
    boolean existsByProviderAndEventId(ProviderType provider, String eventId);
}
