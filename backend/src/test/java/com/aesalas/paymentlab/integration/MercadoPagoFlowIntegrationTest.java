package com.aesalas.paymentlab.integration;

import com.aesalas.paymentlab.domain.OrderStatus;
import com.aesalas.paymentlab.domain.Payment;
import com.aesalas.paymentlab.domain.PaymentStatus;
import com.aesalas.paymentlab.domain.ProviderType;
import com.aesalas.paymentlab.repository.OrderRepository;
import com.aesalas.paymentlab.repository.PaymentRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
        registry.add("mercadopago.sandbox", () -> "true");
        registry.add("app.public-url", () -> "https://it.example.com");
    }

    @Autowired MockMvc mvc;
    @Autowired OrderRepository orderRepo;
    @Autowired PaymentRepository paymentRepo;

    @Test
    void endToEndCheckoutProFlow() throws Exception {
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

        // 2. Stub MP preference creation
        mp.stubFor(post(urlEqualTo("/checkout/preferences"))
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "id": "pref_IT_1",
                                    "init_point": "https://mp.com/init/IT_1",
                                    "sandbox_init_point": "https://sandbox.mp.com/init/IT_1"
                                }
                                """)));

        // 3. Initiate payment
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"MERCADOPAGO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providerReferenceId", is("pref_IT_1")))
                .andExpect(jsonPath("$.initUrl", is("https://sandbox.mp.com/init/IT_1")))
                .andExpect(jsonPath("$.status", is("PENDING")));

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
        assertThat(payments.get(0).getProviderReferenceId()).isEqualTo("pref_IT_1");
        assertThat(payments.get(0).getProvider()).isEqualTo(ProviderType.MERCADOPAGO);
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

        mp.stubFor(post(urlEqualTo("/checkout/preferences"))
                .willReturn(okJson("""
                        {"id":"pref_X","init_point":"u","sandbox_init_point":"u"}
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

        mp.stubFor(post(urlEqualTo("/checkout/preferences"))
                .willReturn(okJson("""
                        {"id":"pref_DUP","init_point":"u","sandbox_init_point":"u"}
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
