package com.codeasysolutions.pay.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProviderType provider;

    @Column(name = "provider_reference_id", length = 100)
    private String providerReferenceId;

    @Column(name = "external_payment_id", length = 100)
    private String externalPaymentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "init_url", columnDefinition = "text")
    private String initUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_response", columnDefinition = "jsonb")
    private Map<String, Object> rawResponse;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Payment() { }

    public Payment(UUID id, UUID orderId, ProviderType provider, PaymentStatus status) {
        this.id = id;
        this.orderId = orderId;
        this.provider = provider;
        this.status = status;
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public ProviderType getProvider() { return provider; }
    public String getProviderReferenceId() { return providerReferenceId; }
    public String getExternalPaymentId() { return externalPaymentId; }
    public PaymentStatus getStatus() { return status; }
    public String getInitUrl() { return initUrl; }
    public Map<String, Object> getRawResponse() { return rawResponse; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    public void setProviderReferenceId(String providerReferenceId) { this.providerReferenceId = providerReferenceId; }
    public void setExternalPaymentId(String externalPaymentId) { this.externalPaymentId = externalPaymentId; }
    public void setStatus(PaymentStatus status) { this.status = status; }
    public void setInitUrl(String initUrl) { this.initUrl = initUrl; }
    public void setRawResponse(Map<String, Object> rawResponse) { this.rawResponse = rawResponse; }
}
