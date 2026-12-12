package com.codeasysolutions.pay.integration;

import com.codeasysolutions.pay.domain.OrderStatus;
import com.codeasysolutions.pay.domain.Payment;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.repository.OrderRepository;
import com.codeasysolutions.pay.repository.PaymentRepository;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class MercadoPagoFlowIntegrationTest {

    private static final String WEBHOOK_SECRET = "it-webhook-secret";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("payments")
            .withUsername("payments")
            .withPassword("payments");

    @RegisterExtension
    static WireMockExtension mp = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void overrides(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("mercadopago.base-url", mp::baseUrl);
        registry.add("mercadopago.access-token", () -> "TEST-it-token");
        registry.add("mercadopago.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("app.public-url", () -> "https://it.example.com");
    }

    @Autowired MockMvc mvc;
    @Autowired OrderRepository orderRepo;
    @Autowired PaymentRepository paymentRepo;

    @Test
    void endToEndCheckoutProOrdersFlow() throws Exception {
        // 1. Create order
        String createOrderResponse = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {
                                    "externalReference": "IT-ORDER-001",
                                    "amount": 50000.00,
                                    "currency": "COP",
                                    "description": "Integration test purchase"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andReturn().getResponse().getContentAsString();

        UUID orderId = UUID.fromString(extractJsonField(createOrderResponse, "id"));

        // 2. Stub MP /v1/orders
        mp.stubFor(WireMock.post(urlEqualTo("/v1/orders"))
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": "ORDTST01IT1",
                                    "status": "created",
                                    "checkout_url": "https://sandbox.mp.com/checkout/ORDTST01IT1",
                                    "external_reference": "%s"
                                }
                                """.formatted(orderId))));

        // 3. Initiate payment
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providerReferenceId", is("ORDTST01IT1")))
                .andExpect(jsonPath("$.initUrl", is("https://sandbox.mp.com/checkout/ORDTST01IT1")))
                .andExpect(jsonPath("$.status", is("PENDING")));

        // Verify Orders API was called with the right shape + idempotency key
        mp.verify(postRequestedFor(urlEqualTo("/v1/orders"))
                .withHeader("X-Idempotency-Key", matching("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("online")))
                .withRequestBody(matchingJsonPath("$.processing_mode", equalTo("manual")))
                .withRequestBody(matchingJsonPath("$.total_amount", equalTo("50000.00")))
                .withRequestBody(matchingJsonPath("$.external_reference", equalTo(orderId.toString()))));

        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);

        // 4. Stub MP payment lookup (called by webhook service)
        mp.stubFor(get(urlEqualTo("/v1/payments/999888"))
                .willReturn(okJson("""
                        {
                            "id": 999888,
                            "status": "approved",
                            "external_reference": "%s"
                        }
                        """.formatted(orderId))));

        // 5. Send webhook with valid signature
        String ts = "1731000000";
        String requestId = "it-req-1";
        String dataId = "999888";
        String template = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
        String v1 = hmacSha256Hex(WEBHOOK_SECRET, template);

        mvc.perform(post("/webhooks/MERCADOPAGO")
                        .contentType("application/json")
                        .header("x-signature", "ts=" + ts + ",v1=" + v1)
                        .header("x-request-id", requestId)
                        .content("""
                                {
                                    "id": 7001,
                                    "type": "payment",
                                    "action": "payment.updated",
                                    "data": {"id": "%s"}
                                }
                                """.formatted(dataId)))
                .andExpect(status().isOk());

        // 6. Assert DB state
        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.PAID);

        List<Payment> payments = paymentRepo.findByOrderId(orderId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payments.get(0).getExternalPaymentId()).isEqualTo(dataId);
        assertThat(payments.get(0).getProviderReferenceId()).isEqualTo("ORDTST01IT1");
        assertThat(payments.get(0).getProvider()).isEqualTo(ProviderType.MERCADOPAGO);
    }

    @Test
    void secondPaymentAttemptReusesExistingPendingPayment() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-ORDER-DOUBLE","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        mp.stubFor(WireMock.post(urlEqualTo("/v1/orders"))
                .willReturn(okJson("""
                        {"id":"ORDTST01DBL","status":"created","checkout_url":"https://sandbox.mp.com/dbl"}
                        """)));

        // First attempt — calls MP, creates a Payment
        String first = mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mp.resetRequests();

        // Second attempt — must reuse the first Payment without re-calling MP
        String second = mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(extractJsonField(first, "paymentId"))
                .isEqualTo(extractJsonField(second, "paymentId"));
        assertThat(extractJsonField(first, "providerReferenceId"))
                .isEqualTo(extractJsonField(second, "providerReferenceId"));
        assertThat(extractJsonField(first, "initUrl"))
                .isEqualTo(extractJsonField(second, "initUrl"));

        mp.verify(0, postRequestedFor(urlEqualTo("/v1/orders")));

        List<Payment> payments = paymentRepo.findByOrderId(orderId);
        assertThat(payments).hasSize(1);
    }

    @Test
    void webhookWithInvalidSignatureReturns401AndDoesNotUpdateOrder() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-ORDER-BAD-SIG","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        mp.stubFor(WireMock.post(urlEqualTo("/v1/orders"))
                .willReturn(okJson("""
                        {"id":"ORDTST01BAD","status":"created","checkout_url":"https://sandbox.mp.com/bad"}
                        """)));

        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/webhooks/MERCADOPAGO")
                        .contentType("application/json")
                        .header("x-signature", "ts=1,v1=deadbeef")
                        .header("x-request-id", "req-x")
                        .content("{\"id\":1,\"type\":\"payment\",\"data\":{\"id\":\"1\"}}"))
                .andExpect(status().isUnauthorized());

        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);
    }

    @Test
    void duplicateWebhookIsIdempotent() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-ORDER-DUP","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        mp.stubFor(WireMock.post(urlEqualTo("/v1/orders"))
                .willReturn(okJson("""
                        {"id":"ORDTST01DUP","status":"created","checkout_url":"https://sandbox.mp.com/dup"}
                        """)));
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk());

        mp.stubFor(get(urlEqualTo("/v1/payments/dup-pay"))
                .willReturn(okJson("""
                        {"id":"dup-pay","status":"approved","external_reference":"%s"}
                        """.formatted(orderId))));

        String ts = "1731000000";
        String requestId = "req-dup";
        String dataId = "dup-pay";
        String v1 = hmacSha256Hex(WEBHOOK_SECRET,
                "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";");
        String signature = "ts=" + ts + ",v1=" + v1;
        String body = """
                {"id":8001,"type":"payment","action":"payment.updated","data":{"id":"%s"}}
                """.formatted(dataId);

        // First delivery
        mvc.perform(post("/webhooks/MERCADOPAGO")
                        .contentType("application/json")
                        .header("x-signature", signature)
                        .header("x-request-id", requestId)
                        .content(body))
                .andExpect(status().isOk());

        // Duplicate — same event id (8001); must still return 200 but not re-query MP
        mp.resetRequests();
        mvc.perform(post("/webhooks/MERCADOPAGO")
                        .contentType("application/json")
                        .header("x-signature", signature)
                        .header("x-request-id", requestId)
                        .content(body))
                .andExpect(status().isOk());

        mp.verify(0, getRequestedFor(urlEqualTo("/v1/payments/dup-pay")));
    }

    private static String hmacSha256Hex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String extractJsonField(String json, String field) {
        int idx = json.indexOf("\"" + field + "\"");
        int colon = json.indexOf(':', idx);
        int start = json.indexOf('"', colon) + 1;
        int end = json.indexOf('"', start);
        return json.substring(start, end);
    }
}
