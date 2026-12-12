package com.codeasysolutions.pay.provider.mercadopago;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.OrderStatus;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.provider.PaymentInit;
import com.codeasysolutions.pay.provider.ProviderPaymentDetails;
import com.codeasysolutions.pay.provider.ProviderWebhookEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MercadoPagoProviderTest {

    @RegisterExtension
    static WireMockExtension mp = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static final String WEBHOOK_SECRET = "webhook-secret-xyz";
    private MercadoPagoProvider provider;

    @BeforeEach
    void setUp() {
        MercadoPagoConfig config = new MercadoPagoConfig();
        config.setAccessToken("TEST-access-token");
        config.setWebhookSecret(WEBHOOK_SECRET);
        config.setBaseUrl(mp.baseUrl());
        config.setDefaultPayerEmail("test_user@testuser.com");

        // Force HTTP/1.1 so WireMock (Jetty) doesn't trip on the JDK client's HTTP/2 default.
        provider = new MercadoPagoProvider(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()),
                config,
                "https://my-tunnel.ngrok.io",
                new ObjectMapper());
    }

    @Test
    void createPaymentSendsOrdersApiRequestAndParsesResponse() {
        mp.stubFor(post(urlEqualTo("/v1/orders"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": "ORDTST01ABC123XYZ",
                                    "type": "online",
                                    "processing_mode": "manual",
                                    "status": "created",
                                    "status_detail": "created",
                                    "external_reference": "11111111-2222-3333-4444-555555555555",
                                    "total_amount": "50000.00",
                                    "total_paid_amount": "0.00",
                                    "checkout_url": "https://www.mercadopago.com.co/checkout/v1/redirect?order_id=ORDTST01ABC123XYZ",
                                    "country_code": "COL",
                                    "currency": "COP"
                                }
                                """)));

        Order order = new Order(
                UUID.fromString("11111111-2222-3333-4444-555555555555"),
                "ORD-001",
                new BigDecimal("50000.00"),
                "COP",
                OrderStatus.PENDING,
                "Test purchase");

        UUID attemptId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

        PaymentInit init = provider.createPayment(order, attemptId);

        assertThat(init.providerReferenceId()).isEqualTo("ORDTST01ABC123XYZ");
        assertThat(init.externalPaymentId()).isNull();
        assertThat(init.initUrl())
                .isEqualTo("https://www.mercadopago.com.co/checkout/v1/redirect?order_id=ORDTST01ABC123XYZ");
        assertThat(init.rawResponse()).containsKey("checkout_url");

        mp.verify(postRequestedFor(urlEqualTo("/v1/orders"))
                .withHeader("Authorization", equalTo("Bearer TEST-access-token"))
                .withHeader("X-Idempotency-Key", equalTo(attemptId.toString()))
                .withRequestBody(matchingJsonPath("$.type", equalTo("online")))
                .withRequestBody(matchingJsonPath("$.processing_mode", equalTo("manual")))
                .withRequestBody(matchingJsonPath("$.total_amount", equalTo("50000.00")))
                .withRequestBody(matchingJsonPath("$.external_reference",
                        equalTo("11111111-2222-3333-4444-555555555555")))
                .withRequestBody(matchingJsonPath("$.payer.email", equalTo("test_user@testuser.com")))
                .withRequestBody(matchingJsonPath("$.items[0].title", equalTo("Test purchase")))
                .withRequestBody(matchingJsonPath("$.items[0].unit_price", equalTo("50000.00")))
                .withRequestBody(matchingJsonPath("$.items[0].quantity", equalTo("1")))
                .withRequestBody(matchingJsonPath("$.config.online.success_url",
                        equalTo("https://my-tunnel.ngrok.io/payment/success")))
                .withRequestBody(matchingJsonPath("$.config.online.auto_return", equalTo("approved"))));
    }

    @Test
    void createPaymentFallsBackToExternalReferenceWhenDescriptionBlank() {
        mp.stubFor(post(urlEqualTo("/v1/orders"))
                .willReturn(okJson("""
                        {"id":"ORDX","checkout_url":"https://mp.com/x","status":"created"}
                        """)));

        Order order = new Order(
                UUID.randomUUID(), "ORD-FALLBACK", new BigDecimal("1000.00"),
                "COP", OrderStatus.PENDING, null);

        provider.createPayment(order, UUID.randomUUID());

        mp.verify(postRequestedFor(urlEqualTo("/v1/orders"))
                .withRequestBody(matchingJsonPath("$.items[0].title", equalTo("Order ORD-FALLBACK"))));
    }

    @Test
    void fetchDetailsMapsApprovedStatusAndReturnsExternalReference() {
        mp.stubFor(get(urlEqualTo("/v1/payments/987654321"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": 987654321,
                                    "status": "approved",
                                    "external_reference": "11111111-2222-3333-4444-555555555555",
                                    "transaction_amount": 50000
                                }
                                """)));

        ProviderPaymentDetails details = provider.fetchDetails("987654321");

        assertThat(details.externalPaymentId()).isEqualTo("987654321");
        assertThat(details.externalReference()).isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(details.status()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void fetchDetailsMapsPendingLikeStatusesToPending() {
        mp.stubFor(get(urlEqualTo("/v1/payments/222"))
                .willReturn(okJson("""
                        {"id": 222, "status": "in_process", "external_reference": "x"}
                        """)));

        assertThat(provider.fetchDetails("222").status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void fetchDetailsPropagates404() {
        mp.stubFor(get(urlEqualTo("/v1/payments/missing"))
                .willReturn(aResponse().withStatus(404).withBody("{\"error\":\"not_found\"}")));

        assertThatThrownBy(() -> provider.fetchDetails("missing"))
                .isInstanceOf(RestClientResponseException.class);
    }

    @Test
    void parseWebhookReturnsValidSignatureWhenHmacMatches() {
        String ts = "1731000000";
        String requestId = "req-abc-123";
        String dataId = "987654321";
        String template = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
        String v1 = hmacSha256Hex(WEBHOOK_SECRET, template);

        HttpHeaders headers = new HttpHeaders();
        headers.add("x-signature", "ts=" + ts + ",v1=" + v1);
        headers.add("x-request-id", requestId);

        String body = """
                {
                    "id": 112233,
                    "type": "payment",
                    "action": "payment.updated",
                    "data": {"id": "%s"}
                }
                """.formatted(dataId);

        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        assertThat(event.signatureValid()).isTrue();
        assertThat(event.eventId()).isEqualTo("112233");
        assertThat(event.eventType()).isEqualTo("payment");
        assertThat(event.externalPaymentId()).isEqualTo(dataId);
        assertThat(event.status()).isNull();
    }

    @Test
    void parseWebhookRejectsTamperedSignature() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("x-signature", "ts=1731000000,v1=deadbeefdeadbeefdeadbeefdeadbeef");
        headers.add("x-request-id", "req-abc-123");

        String body = """
                {"id": 1, "type": "payment", "data": {"id": "999"}}
                """;

        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        assertThat(event.signatureValid()).isFalse();
        assertThat(event.externalPaymentId()).isEqualTo("999");
    }

    @Test
    void parseWebhookRejectsMissingHeaders() {
        HttpHeaders headers = new HttpHeaders();

        String body = """
                {"id": 1, "type": "payment", "data": {"id": "999"}}
                """;

        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        assertThat(event.signatureValid()).isFalse();
    }

    private static String hmacSha256Hex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
