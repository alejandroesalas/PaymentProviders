package com.codeasysolutions.pay.provider.mercadopago;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.provider.PaymentInit;
import com.codeasysolutions.pay.provider.PaymentProvider;
import com.codeasysolutions.pay.provider.ProviderPaymentDetails;
import com.codeasysolutions.pay.provider.ProviderWebhookEvent;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoRequests.Config;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoRequests.CreateOrderRequest;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoRequests.Item;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoRequests.Online;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoRequests.Payer;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoResponses.CreateOrder;
import com.codeasysolutions.pay.provider.mercadopago.MercadoPagoResponses.PaymentDetails;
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
import java.util.UUID;

/**
 * MercadoPago Checkout Pro integration via the new Orders API ({@code POST /v1/orders}).
 *
 * <p>Note on webhooks: with the Orders API the {@code notification_url} is NOT part
 * of the request body. The webhook destination is configured globally for the
 * MercadoPago application at
 * https://www.mercadopago.com.co/developers/panel/app/{app}/webhooks</p>
 */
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
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public ProviderType type() {
        return ProviderType.MERCADOPAGO;
    }

    @Override
    public PaymentInit createPayment(Order order, UUID attemptId) {
        String totalAmount = order.getAmount().toPlainString();

        String itemTitle = order.getDescription() != null && !order.getDescription().isBlank()
                ? order.getDescription()
                : "Order " + order.getExternalReference();

        CreateOrderRequest request = new CreateOrderRequest(
                "online",
                "manual",
                totalAmount,
                order.getId().toString(),
                itemTitle,
                new Payer(config.getDefaultPayerEmail()),
                List.of(new Item(itemTitle, 1, totalAmount)),
                new Config(new Online(
                        publicUrl + "/payment/success",
                        publicUrl + "/payment/failure",
                        publicUrl + "/payment/pending",
                        "approved"
                ))
        );

        Map<String, Object> raw = restClient.post()
                .uri("/v1/orders")
                .header("X-Idempotency-Key", attemptId.toString())
                .body(request)
                .retrieve()
                .body(JSON_MAP);

        if (raw == null) {
            throw new IllegalStateException("MercadoPago returned empty response for order creation");
        }

        CreateOrder response = CreateOrder.fromMap(raw);

        log.info("MercadoPago order created id={} localOrder={}", response.id(), order.getId());

        return new PaymentInit(response.id(), null, response.checkoutUrl(), response.raw());
    }

    @Override
    public ProviderPaymentDetails fetchDetails(String externalPaymentId) {
        // TODO(orders-webhook): once the Orders webhook format is confirmed, this may need
        // to switch to GET /v1/orders/{id} for order-level events. For now payments still
        // work via GET /v1/payments/{id} (the Payments API wasn't removed).
        Map<String, Object> raw = restClient.get()
                .uri("/v1/payments/{id}", externalPaymentId)
                .retrieve()
                .body(JSON_MAP);

        if (raw == null) {
            throw new IllegalStateException(
                    "MercadoPago returned empty response for payment " + externalPaymentId);
        }

        PaymentDetails details = PaymentDetails.fromMap(raw);

        return new ProviderPaymentDetails(
                externalPaymentId,
                details.externalReference(),
                MercadoPagoStatusMapper.map(details.status()),
                details.raw());
    }

    @Override
    public ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body) {
        // TODO(orders-webhook): verify event format once docs are confirmed. The Preferences
        // webhook format was {id, type:"payment", data:{id:paymentId}}. Orders may introduce
        // "order.*" event types with data.id = orderId instead of paymentId.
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

        return new ProviderWebhookEvent(eventId, eventType, dataId, null, null, valid, parsed);
    }
}
