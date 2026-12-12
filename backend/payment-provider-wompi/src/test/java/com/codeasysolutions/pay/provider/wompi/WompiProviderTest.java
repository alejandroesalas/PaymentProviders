package com.codeasysolutions.pay.provider.wompi;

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

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WompiProviderTest {

    @RegisterExtension
    static WireMockExtension wompi = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static final String PUBLIC_KEY = "pub_test_abc123";
    private static final String PRIVATE_KEY = "prv_test_def456";
    private static final String INTEGRITY_SECRET = "integrity_test_secret";
    private static final String EVENTS_SECRET = "events_test_secret";
    private static final String TEST_CHECKOUT_BASE = "https://checkout-test.wompi.local/p/";

    private WompiProvider provider;

    @BeforeEach
    void setUp() {
        WompiConfig config = new WompiConfig();
        config.setPublicKey(PUBLIC_KEY);
        config.setPrivateKey(PRIVATE_KEY);
        config.setIntegritySecret(INTEGRITY_SECRET);
        config.setEventsSecret(EVENTS_SECRET);
        config.setBaseUrl(wompi.baseUrl());
        config.setCheckoutUrl(TEST_CHECKOUT_BASE);

        // Force HTTP/1.1 so WireMock (Jetty) doesn't trip on the JDK client's HTTP/2 default.
        provider = new WompiProvider(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()),
                config,
                "https://my-tunnel.ngrok.io",
                new ObjectMapper());
    }

    @Test
    void createPaymentBuildsSignedCheckoutUrlWithoutHttpCall() {
        UUID orderId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        Order order = new Order(orderId, "ORD-001", new BigDecimal("50000.00"),
                "COP", OrderStatus.PENDING, "Wompi test");

        PaymentInit init = provider.createPayment(order, UUID.randomUUID());

        // amount in cents = 50000 × 100 = 5_000_000
        String expectedSig = WompiProvider.integritySignature(
                orderId.toString(), 5_000_000L, "COP", INTEGRITY_SECRET);

        assertThat(init.providerReferenceId()).isEqualTo(orderId.toString());
        assertThat(init.externalPaymentId()).isNull();
        assertThat(init.initUrl())
                .startsWith(TEST_CHECKOUT_BASE + "?public-key=" + PUBLIC_KEY)
                .contains("&currency=COP")
                .contains("&amount-in-cents=5000000")
                .contains("&reference=" + orderId)
                .contains("&redirect-url=" + URLEncoder.encode(
                        "https://my-tunnel.ngrok.io/payment/return", StandardCharsets.UTF_8))
                .endsWith("&signature:integrity=" + expectedSig);
        assertThat(init.rawResponse())
                .containsEntry("integritySignature", expectedSig)
                .containsEntry("amountInCents", 5_000_000L);

        // No HTTP call at init — any WireMock stub to the base URL must stay un-hit.
        wompi.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void createPaymentHandlesFractionlessBigDecimalAmounts() {
        Order order = new Order(UUID.randomUUID(), "ORD-NOFRAC",
                new BigDecimal("1000"), "COP", OrderStatus.PENDING, null);

        PaymentInit init = provider.createPayment(order, UUID.randomUUID());

        assertThat(init.initUrl()).contains("&amount-in-cents=100000");
    }

    @Test
    void fetchDetailsMapsApprovedTransactionAndReturnsReference() {
        wompi.stubFor(get(urlEqualTo("/transactions/TX-987"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "data": {
                                        "id": "TX-987",
                                        "status": "APPROVED",
                                        "reference": "11111111-2222-3333-4444-555555555555",
                                        "amount_in_cents": 5000000,
                                        "currency": "COP"
                                    }
                                }
                                """)));

        ProviderPaymentDetails details = provider.fetchDetails("TX-987");

        assertThat(details.externalPaymentId()).isEqualTo("TX-987");
        assertThat(details.externalReference())
                .isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(details.status()).isEqualTo(PaymentStatus.APPROVED);

        wompi.verify(getRequestedFor(urlEqualTo("/transactions/TX-987"))
                .withHeader("Authorization", equalTo("Bearer " + PRIVATE_KEY)));
    }

    @Test
    void fetchDetailsMapsPendingStatus() {
        wompi.stubFor(get(urlEqualTo("/transactions/TX-PENDING"))
                .willReturn(okJson("""
                        {"data":{"id":"TX-PENDING","status":"PENDING","reference":"r"}}
                        """)));

        assertThat(provider.fetchDetails("TX-PENDING").status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void fetchDetailsPropagates404() {
        wompi.stubFor(get(urlEqualTo("/transactions/missing"))
                .willReturn(aResponse().withStatus(404).withBody("{\"error\":\"not_found\"}")));

        assertThatThrownBy(() -> provider.fetchDetails("missing"))
                .isInstanceOf(RestClientResponseException.class);
    }

    @Test
    void parseWebhookReturnsValidSignatureAndExtractsFields() throws Exception {
        Map<String, Object> payload = sampleEvent("TX-APP", "APPROVED", 5000000L,
                "11111111-2222-3333-4444-555555555555", 1530291411);
        WompiSignatureValidatorTest.signPayload(payload, EVENTS_SECRET);
        String body = new ObjectMapper().writeValueAsString(payload);

        ProviderWebhookEvent event = provider.parseWebhook(new HttpHeaders(), body);

        assertThat(event.signatureValid()).isTrue();
        assertThat(event.eventType()).isEqualTo("transaction.updated");
        assertThat(event.externalPaymentId()).isEqualTo("TX-APP");
        assertThat(event.externalReference())
                .isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(event.status()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(event.eventId()).isEqualTo("TX-APP_APPROVED_1530291411");
    }

    @Test
    void parseWebhookRejectsTamperedBody() throws Exception {
        Map<String, Object> payload = sampleEvent("TX-TAMP", "APPROVED", 1000L, "ref", 100);
        WompiSignatureValidatorTest.signPayload(payload, EVENTS_SECRET);
        String signedBody = new ObjectMapper().writeValueAsString(payload);

        // Flip status in the serialized JSON after signing.
        String tampered = signedBody.replace("APPROVED", "DECLINED");

        ProviderWebhookEvent event = provider.parseWebhook(new HttpHeaders(), tampered);

        assertThat(event.signatureValid()).isFalse();
        // The fields still parse from the tampered body:
        assertThat(event.status()).isEqualTo(PaymentStatus.REJECTED);
    }

    @Test
    void parseWebhookMapsDeclinedToRejected() throws Exception {
        Map<String, Object> payload = sampleEvent("TX-DEC", "DECLINED", 1000L, "ref", 200);
        WompiSignatureValidatorTest.signPayload(payload, EVENTS_SECRET);
        String body = new ObjectMapper().writeValueAsString(payload);

        ProviderWebhookEvent event = provider.parseWebhook(new HttpHeaders(), body);

        assertThat(event.signatureValid()).isTrue();
        assertThat(event.status()).isEqualTo(PaymentStatus.REJECTED);
    }

    @Test
    void parseWebhookRejectsMissingSignatureBlock() {
        String body = """
                {"event":"transaction.updated",
                 "data":{"transaction":{"id":"TX-X","status":"APPROVED","reference":"r"}},
                 "timestamp": 1}
                """;

        ProviderWebhookEvent event = provider.parseWebhook(new HttpHeaders(), body);

        assertThat(event.signatureValid()).isFalse();
        // Still parses fields so the service can log what came in.
        assertThat(event.externalPaymentId()).isEqualTo("TX-X");
    }

    private static Map<String, Object> sampleEvent(String txId, String status,
                                                   long amountCents, String reference,
                                                   int timestamp) {
        Map<String, Object> tx = new LinkedHashMap<>();
        tx.put("id", txId);
        tx.put("status", status);
        tx.put("amount_in_cents", amountCents);
        tx.put("reference", reference);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("transaction", tx);

        Map<String, Object> signature = new LinkedHashMap<>();
        signature.put("properties", List.of(
                "transaction.id", "transaction.status", "transaction.amount_in_cents"));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", "transaction.updated");
        payload.put("data", data);
        payload.put("signature", signature);
        payload.put("timestamp", timestamp);
        return payload;
    }
}
