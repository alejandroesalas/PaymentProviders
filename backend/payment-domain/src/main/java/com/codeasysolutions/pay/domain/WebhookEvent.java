package com.codeasysolutions.pay.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "webhook_events",
       uniqueConstraints = @UniqueConstraint(
           name = "uk_webhook_events_provider_event",
           columnNames = {"provider", "event_id"}))
public class WebhookEvent {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProviderType provider;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @Column(name = "event_type", length = 50)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid;

    @CreationTimestamp
    @Column(name = "received_at", nullable = false, updatable = false)
    private OffsetDateTime receivedAt;

    @Column(name = "processed_at")
    private OffsetDateTime processedAt;

    @Column(name = "processing_error", columnDefinition = "text")
    private String processingError;

    protected WebhookEvent() { }

    public WebhookEvent(UUID id, ProviderType provider, String eventId, String eventType,
                        Map<String, Object> payload, boolean signatureValid) {
        this.id = id;
        this.provider = provider;
        this.eventId = eventId;
        this.eventType = eventType;
        this.payload = payload;
        this.signatureValid = signatureValid;
    }

    public UUID getId() { return id; }
    public ProviderType getProvider() { return provider; }
    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public Map<String, Object> getPayload() { return payload; }
    public boolean isSignatureValid() { return signatureValid; }
    public OffsetDateTime getReceivedAt() { return receivedAt; }
    public OffsetDateTime getProcessedAt() { return processedAt; }
    public String getProcessingError() { return processingError; }

    public void markProcessed() { this.processedAt = OffsetDateTime.now(); this.processingError = null; }
    public void markFailed(String error) { this.processedAt = OffsetDateTime.now(); this.processingError = error; }
}
