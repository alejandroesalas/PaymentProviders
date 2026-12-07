package com.aesalas.paymentlab.provider.mercadopago;

import com.aesalas.paymentlab.domain.Order;
import com.aesalas.paymentlab.domain.PaymentStatus;
import com.aesalas.paymentlab.domain.ProviderType;
import com.aesalas.paymentlab.provider.PaymentInit;
import com.aesalas.paymentlab.provider.PaymentProvider;
import com.aesalas.paymentlab.provider.ProviderPaymentDetails;
import com.aesalas.paymentlab.provider.ProviderWebhookEvent;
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

import java.util.List;
import java.util.Map;

@Component
public class MercadoPagoProvider implements PaymentProvider {

    private static final Logger log = LoggerFactory.getLogger(MercadoPagoProvider.class);

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_MAP =
            new ParameterizedTypeReference<>() { };

    private final RestClient restClient;
    private final MercadoPagoConfig config;
    private final String publicUrl;
    private final ObjectMapper mapper;

    public MercadoPagoProvider(RestClient.Builder builder,
                               MercadoPagoConfig config,
                               @Value("${app.public-url}") String publicUrl,
                               ObjectMapper mapper) {
        this.config = config;
        this.publicUrl = publicUrl;
        this.mapper = mapper;
        this.restClient = builder
                .baseUrl(config.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.getAccessToken())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public ProviderType type() {
        return ProviderType.MERCADOPAGO;
    }

    @Override
    public PaymentInit createPayment(Order order) {
        Map<String, Object> request = Map.of(
                "items", List.of(Map.of(
                        "title", order.getDescription() != null && !order.getDescription().isBlank()
                                ? order.getDescription()
                                : "Order " + order.getExternalReference(),
                        "quantity", 1,
                        "unit_price", order.getAmount(),
                        "currency_id", order.getCurrency()
                )),
                "external_reference", order.getId().toString(),
                "notification_url", publicUrl + "/webhooks/MERCADOPAGO",
                "back_urls", Map.of(
                        "success", publicUrl + "/payment/success",
                        "failure", publicUrl + "/payment/failure",
                        "pending", publicUrl + "/payment/pending"
                ),
                "auto_return", "approved"
        );

        Map<String, Object> response = restClient.post()
                .uri("/checkout/preferences")
                .body(request)
                .retrieve()
                .body(JSON_MAP);

        if (response == null) {
            throw new IllegalStateException("MercadoPago returned empty response for preference creation");
        }

        String preferenceId = String.valueOf(response.get("id"));
        String initUrl = config.isSandbox()
                ? (String) response.getOrDefault("sandbox_init_point", response.get("init_point"))
                : (String) response.get("init_point");

        log.info("MercadoPago preference created id={} order={}", preferenceId, order.getId());

        return new PaymentInit(preferenceId, null, initUrl, response);
    }

    @Override
    public ProviderPaymentDetails fetchDetails(String externalPaymentId) {
        Map<String, Object> response = restClient.get()
                .uri("/v1/payments/{id}", externalPaymentId)
                .retrieve()
                .body(JSON_MAP);

        if (response == null) {
            throw new IllegalStateException(
                    "MercadoPago returned empty response for payment " + externalPaymentId);
        }

        String mpStatus = (String) response.get("status");
        String externalReference = (String) response.get("external_reference");

        return new ProviderPaymentDetails(
                externalPaymentId,
                externalReference,
                MercadoPagoStatusMapper.map(mpStatus),
                response);
    }

    @Override
    public ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body) {
        Map<String, Object> parsed;
        try {
            parsed = mapper.readValue(body, new TypeReference<>() { });
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid MercadoPago webhook body", e);
        }

        String eventId = String.valueOf(parsed.get("id"));
        String eventType = (String) parsed.get("type");

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) parsed.get("data");
        String dataId = data != null && data.get("id") != null
                ? String.valueOf(data.get("id"))
                : null;

        String signatureHeader = headers.getFirst("x-signature");
        String requestId = headers.getFirst("x-request-id");
        boolean valid = MercadoPagoSignatureValidator.isValid(
                signatureHeader, requestId, dataId, config.getWebhookSecret());

        // status is null — MP webhooks don't carry it; WebhookService will call fetchDetails
        return new ProviderWebhookEvent(eventId, eventType, dataId, null, valid, parsed);
    }
}
