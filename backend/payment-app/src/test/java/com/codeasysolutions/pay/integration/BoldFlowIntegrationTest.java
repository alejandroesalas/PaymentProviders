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
import java.util.Base64;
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
class BoldFlowIntegrationTest {

    private static final String SECRET_KEY = "it-bold-webhook-secret";
    private static final String IDENTITY_KEY = "it-bold-identity-key";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("payments")
            .withUsername("payments")
            .withPassword("payments");

    @RegisterExtension
    static WireMockExtension bold = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void overrides(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("bold.base-url", bold::baseUrl);
        registry.add("bold.identity-key", () -> IDENTITY_KEY);
        registry.add("bold.secret-key", () -> SECRET_KEY);
        // MercadoPago provider is also wired at startup — give it dummy values so it initializes cleanly.
        registry.add("mercadopago.access-token", () -> "TEST-dummy");
        registry.add("mercadopago.webhook-secret", () -> "dummy");
        registry.add("app.public-url", () -> "https://it.example.com");
    }

    @Autowired MockMvc mvc;
    @Autowired OrderRepository orderRepo;
    @Autowired PaymentRepository paymentRepo;

    @Test
    void endToEndBoldPaymentLinkFlow() throws Exception {
        // 1. Create order
        String createOrderResponse = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {
                                    "externalReference": "IT-BOLD-001",
                                    "amount": 50000,
                                    "currency": "COP",
                                    "description": "Bold integration test"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andReturn().getResponse().getContentAsString();

        UUID orderId = UUID.fromString(extractJsonField(createOrderResponse, "id"));

        // 2. Stub Bold link creation
        bold.stubFor(WireMock.post(urlEqualTo("/online/link/v1"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                    "payload": {
                                        "payment_link": "LNK_IT_001",
                                        "url": "https://checkout.bold.co/LNK_IT_001"
                                    },
                                    "errors": []
                                }
                                """)));

        // 3. Initiate payment
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"BOLD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providerReferenceId", is("LNK_IT_001")))
                .andExpect(jsonPath("$.initUrl", is("https://checkout.bold.co/LNK_IT_001")))
                .andExpect(jsonPath("$.status", is("PENDING")));

        bold.verify(postRequestedFor(urlEqualTo("/online/link/v1"))
                .withHeader("Authorization", equalTo("x-api-key " + IDENTITY_KEY))
                .withRequestBody(matchingJsonPath("$.amount_type", equalTo("CLOSE")))
                .withRequestBody(matchingJsonPath("$.amount.currency", equalTo("COP")))
                .withRequestBody(matchingJsonPath("$.amount.total_amount", equalTo("50000")))
                .withRequestBody(matchingJsonPath("$.reference", equalTo(orderId.toString()))));

        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);

        // 4. Send webhook (Bold includes status in the event — no fetchDetails needed)
        String txId = "TX-IT-001";
        String body = """
                {
                    "id": "n-it-001",
                    "type": "SALE_APPROVED",
                    "subject": "%s",
                    "data": {
                        "payment_id": "pay-1",
                        "metadata": {"reference": "%s"}
                    }
                }""".formatted(txId, orderId);

        mvc.perform(post("/webhooks/BOLD")
                        .contentType("application/json")
                        .header("x-bold-signature", sign(SECRET_KEY, body))
                        .content(body))
                .andExpect(status().isOk());

        // 5. Assert DB state
        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.PAID);

        List<Payment> payments = paymentRepo.findByOrderId(orderId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payments.get(0).getExternalPaymentId()).isEqualTo(txId);
        assertThat(payments.get(0).getProviderReferenceId()).isEqualTo("LNK_IT_001");
        assertThat(payments.get(0).getProvider()).isEqualTo(ProviderType.BOLD);

        // Bold's /GET link endpoint should NOT have been hit — status came from the webhook.
        bold.verify(0, getRequestedFor(urlPathMatching("/online/link/v1/.*")));
    }

    @Test
    void webhookWithInvalidSignatureReturns401AndDoesNotUpdateOrder() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-BOLD-BAD-SIG","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        bold.stubFor(WireMock.post(urlEqualTo("/online/link/v1"))
                .willReturn(okJson("""
                        {"payload":{"payment_link":"LNK_BAD","url":"https://checkout.bold.co/LNK_BAD"}}
                        """)));

        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"BOLD\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/webhooks/BOLD")
                        .contentType("application/json")
                        .header("x-bold-signature",
                                "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")
                        .content("""
                                {"id":"n-bad","type":"SALE_APPROVED","subject":"TX","data":{"metadata":{"reference":"%s"}}}
                                """.formatted(orderId)))
                .andExpect(status().isUnauthorized());

        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);
    }

    @Test
    void duplicateWebhookIsIdempotent() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-BOLD-DUP","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        bold.stubFor(WireMock.post(urlEqualTo("/online/link/v1"))
                .willReturn(okJson("""
                        {"payload":{"payment_link":"LNK_DUP","url":"https://checkout.bold.co/LNK_DUP"}}
                        """)));
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"BOLD\"}"))
                .andExpect(status().isOk());

        String body = """
                {"id":"n-dup","type":"SALE_APPROVED","subject":"TX-DUP",
                 "data":{"metadata":{"reference":"%s"}}}""".formatted(orderId);
        String signature = sign(SECRET_KEY, body);

        // First delivery
        mvc.perform(post("/webhooks/BOLD")
                        .contentType("application/json")
                        .header("x-bold-signature", signature)
                        .content(body))
                .andExpect(status().isOk());

        // Duplicate — same event id (n-dup); must still return 200
        mvc.perform(post("/webhooks/BOLD")
                        .contentType("application/json")
                        .header("x-bold-signature", signature)
                        .content(body))
                .andExpect(status().isOk());

        // Only one Payment, still APPROVED.
        List<Payment> payments = paymentRepo.findByOrderId(orderId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    private static String sign(String secret, String rawBody) {
        try {
            String base64Body = Base64.getEncoder()
                    .encodeToString(rawBody.getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(base64Body.getBytes(StandardCharsets.UTF_8));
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
