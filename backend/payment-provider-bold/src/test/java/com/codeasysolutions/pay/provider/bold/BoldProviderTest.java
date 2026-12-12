package com.codeasysolutions.pay.provider.bold;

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
import java.util.Base64;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoldProviderTest {

    @RegisterExtension
    static WireMockExtension bold = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static final String IDENTITY_KEY = "DZSkDqh2iWmpYQg204C2fLigQerhPGXAcm5Wyujx";
    private static final String SECRET_KEY = "bold-webhook-secret-xyz";

    private BoldProvider provider;

    @BeforeEach
    void setUp() {
        BoldConfig config = new BoldConfig();
        config.setIdentityKey(IDENTITY_KEY);
        config.setSecretKey(SECRET_KEY);
        config.setBaseUrl(bold.baseUrl());

        // Force HTTP/1.1 so WireMock (Jetty) doesn't trip on the JDK client's HTTP/2 default.
        provider = new BoldProvider(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()),
                config,
                "https://my-tunnel.ngrok.io",
                new ObjectMapper());
    }

    @Test
    void createPaymentSendsLinkRequestAndParsesResponse() {
        bold.stubFor(post(urlEqualTo("/online/link/v1"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "payload": {
                                        "payment_link": "LNK_H7S4abc123",
                                        "url": "https://checkout.bold.co/LNK_H7S4abc123"
                                    },
                                    "errors": []
                                }
                                """)));

        Order order = new Order(
                UUID.fromString("11111111-2222-3333-4444-555555555555"),
                "ORD-001",
                new BigDecimal("50000"),
                "COP",
                OrderStatus.PENDING,
                "Test purchase");

        UUID attemptId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

        PaymentInit init = provider.createPayment(order, attemptId);

        assertThat(init.providerReferenceId()).isEqualTo("LNK_H7S4abc123");
        assertThat(init.externalPaymentId()).isNull();
        assertThat(init.initUrl()).isEqualTo("https://checkout.bold.co/LNK_H7S4abc123");
        assertThat(init.rawResponse()).containsKey("payload");

        bold.verify(postRequestedFor(urlEqualTo("/online/link/v1"))
                .withHeader("Authorization", equalTo("x-api-key " + IDENTITY_KEY))
                .withRequestBody(matchingJsonPath("$.amount_type", equalTo("CLOSE")))
                .withRequestBody(matchingJsonPath("$.amount.currency", equalTo("COP")))
                .withRequestBody(matchingJsonPath("$.amount.total_amount", equalTo("50000")))
                .withRequestBody(matchingJsonPath("$.reference",
                        equalTo("11111111-2222-3333-4444-555555555555")))
                .withRequestBody(matchingJsonPath("$.description", equalTo("Test purchase")))
                .withRequestBody(matchingJsonPath("$.callback_url",
                        equalTo("https://my-tunnel.ngrok.io/payment/return"))));
    }

    @Test
    void createPaymentFallsBackToExternalReferenceWhenDescriptionBlank() {
        bold.stubFor(post(urlEqualTo("/online/link/v1"))
                .willReturn(okJson("""
                        {"payload":{"payment_link":"LNKX","url":"https://checkout.bold.co/LNKX"}}
                        """)));

        Order order = new Order(
                UUID.randomUUID(), "ORD-FALLBACK", new BigDecimal("1000"),
                "COP", OrderStatus.PENDING, null);

        provider.createPayment(order, UUID.randomUUID());

        bold.verify(postRequestedFor(urlEqualTo("/online/link/v1"))
                .withRequestBody(matchingJsonPath("$.description", equalTo("Order ORD-FALLBACK"))));
    }

    @Test
    void fetchDetailsMapsPaidStatusAndReturnsReference() {
        bold.stubFor(get(urlEqualTo("/online/link/v1/LNK_H7S4abc123"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": "LNK_H7S4abc123",
                                    "status": "PAID",
                                    "transaction_id": "TX-987",
                                    "reference": "11111111-2222-3333-4444-555555555555",
                                    "total": 50000
                                }
                                """)));

        ProviderPaymentDetails details = provider.fetchDetails("LNK_H7S4abc123");

        assertThat(details.externalPaymentId()).isEqualTo("TX-987");
        assertThat(details.externalReference()).isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(details.status()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void fetchDetailsMapsActiveStatusToPending() {
        bold.stubFor(get(urlEqualTo("/online/link/v1/LNK_ACTIVE"))
                .willReturn(okJson("""
                        {"id":"LNK_ACTIVE","status":"ACTIVE","transaction_id":null,"reference":"x"}
                        """)));

        assertThat(provider.fetchDetails("LNK_ACTIVE").status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void fetchDetailsPropagates404() {
        bold.stubFor(get(urlEqualTo("/online/link/v1/missing"))
                .willReturn(aResponse().withStatus(404).withBody("{\"error\":\"not_found\"}")));

        assertThatThrownBy(() -> provider.fetchDetails("missing"))
                .isInstanceOf(RestClientResponseException.class);
    }

    @Test
    void parseWebhookReturnsValidSignatureAndExtractsStatusAndReference() {
        String body = """
                {
                    "id": "n-abc-123",
                    "type": "SALE_APPROVED",
                    "subject": "TX-987",
                    "data": {
                        "payment_id": "pay-1",
                        "metadata": {"reference": "11111111-2222-3333-4444-555555555555"}
                    }
                }""";

        HttpHeaders headers = new HttpHeaders();
        headers.add("x-bold-signature", sign(SECRET_KEY, body));

        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        assertThat(event.signatureValid()).isTrue();
        assertThat(event.eventId()).isEqualTo("n-abc-123");
        assertThat(event.eventType()).isEqualTo("SALE_APPROVED");
        assertThat(event.externalPaymentId()).isEqualTo("TX-987");
        assertThat(event.externalReference())
                .isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(event.status()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void parseWebhookRejectsTamperedBody() {
        String original = """
                {"id":"n-1","type":"SALE_APPROVED","subject":"TX-1",
                 "data":{"metadata":{"reference":"r-1"}}}""";
        String tampered = original.replace("SALE_APPROVED", "SALE_REJECTED");

        HttpHeaders headers = new HttpHeaders();
        headers.add("x-bold-signature", sign(SECRET_KEY, original));

        ProviderWebhookEvent event = provider.parseWebhook(headers, tampered);

        assertThat(event.signatureValid()).isFalse();
        // The payload fields still parse from the tampered body:
        assertThat(event.eventType()).isEqualTo("SALE_REJECTED");
    }

    @Test
    void parseWebhookRejectsMissingSignatureHeader() {
        String body = """
                {"id":"n-1","type":"SALE_APPROVED","subject":"TX-1","data":{}}""";

        ProviderWebhookEvent event = provider.parseWebhook(new HttpHeaders(), body);

        assertThat(event.signatureValid()).isFalse();
    }

    @Test
    void parseWebhookMapsVoidRejectedToNullStatus() {
        String body = """
                {"id":"n-void","type":"VOID_REJECTED","subject":"TX-5",
                 "data":{"metadata":{"reference":"r-5"}}}""";

        HttpHeaders headers = new HttpHeaders();
        headers.add("x-bold-signature", sign(SECRET_KEY, body));

        ProviderWebhookEvent event = provider.parseWebhook(headers, body);

        assertThat(event.signatureValid()).isTrue();
        assertThat(event.status()).isNull();
    }

    private static String sign(String secret, String rawBody) {
        try {
            String base64Body = Base64.getEncoder()
                    .encodeToString(rawBody.getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(base64Body.getBytes(StandardCharsets.UTF_8));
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
