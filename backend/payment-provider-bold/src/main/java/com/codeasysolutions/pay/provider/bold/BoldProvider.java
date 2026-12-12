package com.codeasysolutions.pay.provider.bold;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.provider.PaymentInit;
import com.codeasysolutions.pay.provider.PaymentProvider;
import com.codeasysolutions.pay.provider.ProviderPaymentDetails;
import com.codeasysolutions.pay.provider.ProviderWebhookEvent;
import com.codeasysolutions.pay.provider.bold.BoldRequests.Amount;
import com.codeasysolutions.pay.provider.bold.BoldRequests.CreateLinkRequest;
import com.codeasysolutions.pay.provider.bold.BoldResponses.CreateLink;
import com.codeasysolutions.pay.provider.bold.BoldResponses.LinkDetails;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.UUID;

/**
 * Bold Payment Links integration ({@code POST /online/link/v1}).
 *
 * <p>The webhook URL is NOT part of the request body: it is configured globally in the
 * Bold merchant dashboard (Panel de Comercios → Integraciones → Configurar webhook).
 * The {@code callback_url} sent here is the browser redirect after checkout, not the
 * server-to-server notification destination.</p>
 */
@Component
public class BoldProvider implements PaymentProvider {

    private static final Logger log = LoggerFactory.getLogger(BoldProvider.class);

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_MAP =
            new ParameterizedTypeReference<>() { };

    private final RestClient restClient;
    private final BoldConfig config;
    private final String publicUrl;
    private final ObjectMapper mapper;

    public BoldProvider(RestClient.Builder builder,
                        BoldConfig config,
                        @Value("${app.public-url}") String publicUrl,
                        ObjectMapper mapper) {
        this.config = config;
        this.publicUrl = publicUrl;
        this.mapper = mapper;
        this.restClient = builder
                .baseUrl(config.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "x-api-key " + config.getIdentityKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public ProviderType type() {
        return ProviderType.BOLD;
    }

    @Override
    public PaymentInit createPayment(Order order, UUID attemptId) {
        String description = order.getDescription() != null && !order.getDescription().isBlank()
                ? order.getDescription()
                : "Order " + order.getExternalReference();

        CreateLinkRequest request = new CreateLinkRequest(
                "CLOSE",
                new Amount(order.getCurrency(), order.getAmount().longValueExact()),
                order.getId().toString(),
                description,
                publicUrl + "/payment/return",
                null);

        Map<String, Object> raw = restClient.post()
                .uri("/online/link/v1")
                .body(request)
                .retrieve()
                .body(JSON_MAP);

        if (raw == null) {
            throw new IllegalStateException("Bold returned empty response for link creation");
        }

        CreateLink response = CreateLink.fromMap(raw);

        log.info("Bold link created id={} localOrder={}", response.paymentLink(), order.getId());

        return new PaymentInit(response.paymentLink(), null, response.url(), response.raw());
    }

    @Override
    public ProviderPaymentDetails fetchDetails(String externalPaymentId) {
        Map<String, Object> raw = restClient.get()
                .uri("/online/link/v1/{id}", externalPaymentId)
                .retrieve()
                .body(JSON_MAP);

        if (raw == null) {
            throw new IllegalStateException(
                    "Bold returned empty response for link " + externalPaymentId);
        }

        LinkDetails details = LinkDetails.fromMap(raw);

        return new ProviderPaymentDetails(
                details.transactionId() != null ? details.transactionId() : externalPaymentId,
                details.reference(),
                BoldStatusMapper.mapLinkStatus(details.status()),
                details.raw());
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body) {
        Map<String, Object> parsed;
        try {
            parsed = mapper.readValue(body, new TypeReference<>() { });
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid Bold webhook body", e);
        }

        String eventId = String.valueOf(parsed.get("id"));
        String eventType = (String) parsed.get("type");
        String transactionId = parsed.get("subject") != null
                ? String.valueOf(parsed.get("subject"))
                : null;

        String externalReference = null;
        Map<String, Object> data = (Map<String, Object>) parsed.get("data");
        if (data != null) {
            Map<String, Object> metadata = (Map<String, Object>) data.get("metadata");
            if (metadata != null && metadata.get("reference") != null) {
                externalReference = String.valueOf(metadata.get("reference"));
            }
        }

        PaymentStatus status = BoldStatusMapper.mapEventType(eventType);

        String signature = headers.getFirst("x-bold-signature");
        boolean valid = BoldSignatureValidator.isValid(signature, body, config.getSecretKey());

        return new ProviderWebhookEvent(
                eventId, eventType, transactionId, externalReference, status, valid, parsed);
    }
}
