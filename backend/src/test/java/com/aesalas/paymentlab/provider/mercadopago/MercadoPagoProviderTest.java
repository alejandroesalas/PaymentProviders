package com.aesalas.paymentlab.provider.mercadopago;

import com.aesalas.paymentlab.domain.Order;
import com.aesalas.paymentlab.domain.OrderStatus;
import com.aesalas.paymentlab.domain.PaymentStatus;
import com.aesalas.paymentlab.provider.PaymentInit;
import com.aesalas.paymentlab.provider.ProviderPaymentDetails;
import com.aesalas.paymentlab.provider.ProviderWebhookEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpHeaders;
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
        config.setSandbox(true);

        provider = new MercadoPagoProvider(
                RestClient.builder(),
                config,
                "https://my-tunnel.ngrok.io",
                new ObjectMapper());
    }

    @Test
    void createPaymentSendsExpectedRequestAndParsesResponse() {
        mp.stubFor(post(urlEqualTo("/checkout/preferences"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": "pref_1234567890",
                                    "init_point": "https://www.mercadopago.com/checkout/v1/redirect?pref=1234567890",
                                    "sandbox_init_point": "https://sandbox.mercadopago.com/checkout/v1/redirect?pref=1234567890"
                                }
                                """)));

        Order order = new Order(
                UUID.fromString("11111111-2222-3333-4444-555555555555"),
                "ORD-001",
                new BigDecimal("50000.00"),
                "COP",
                OrderStatus.PENDING,
                "Test purchase");

        PaymentInit init = provider.createPayment(order);

        assertThat(init.providerReferenceId()).isEqualTo("pref_1234567890");
        assertThat(init.externalPaymentId()).isNull();
        assertThat(init.initUrl()).contains("sandbox.mercadopago.com");
        assertThat(init.rawResponse()).containsKey("init_point");

        mp.verify(postRequestedFor(urlEqualTo("/checkout/preferences"))
                .withHeader("Authorization", equalTo("Bearer TEST-access-token"))
                .withRequestBody(matchingJsonPath("$.external_reference",
                        equalTo("11111111-2222-3333-4444-555555555555")))
                .withRequestBody(matchingJsonPath("$.notification_url",
                        equalTo("https://my-tunnel.ngrok.io/webhooks/MERCADOPAGO")))
                .withRequestBody(matchingJsonPath("$.items[0].currency_id", equalTo("COP")))
                .withRequestBody(matchingJsonPath("$.items[0].unit_price", equalTo("50000.00"))));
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
        HttpHeaders headers = new HttpHeaders(); // no signature headers at all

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
