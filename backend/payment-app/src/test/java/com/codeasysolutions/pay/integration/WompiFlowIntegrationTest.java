package com.codeasysolutions.pay.integration;

import com.codeasysolutions.pay.domain.OrderStatus;
import com.codeasysolutions.pay.domain.Payment;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.repository.OrderRepository;
import com.codeasysolutions.pay.repository.PaymentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class WompiFlowIntegrationTest {

    private static final String PUBLIC_KEY = "pub_test_it";
    private static final String PRIVATE_KEY = "prv_test_it";
    private static final String INTEGRITY_SECRET = "it_integrity_secret";
    private static final String EVENTS_SECRET = "it_events_secret";
    private static final String CHECKOUT_BASE = "https://checkout-it.wompi.local/p/";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("payments")
            .withUsername("payments")
            .withPassword("payments");

    @RegisterExtension
    static WireMockExtension wompi = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void overrides(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("wompi.base-url", wompi::baseUrl);
        registry.add("wompi.checkout-url", () -> CHECKOUT_BASE);
        registry.add("wompi.public-key", () -> PUBLIC_KEY);
        registry.add("wompi.private-key", () -> PRIVATE_KEY);
        registry.add("wompi.integrity-secret", () -> INTEGRITY_SECRET);
        registry.add("wompi.events-secret", () -> EVENTS_SECRET);
        // Sibling providers need non-empty values to initialize cleanly.
        registry.add("mercadopago.access-token", () -> "TEST-dummy");
        registry.add("mercadopago.webhook-secret", () -> "dummy");
        registry.add("bold.identity-key", () -> "dummy");
        registry.add("bold.secret-key", () -> "dummy");
        registry.add("app.public-url", () -> "https://it.example.com");
    }

    @Autowired MockMvc mvc;
    @Autowired OrderRepository orderRepo;
    @Autowired PaymentRepository paymentRepo;

    @Test
    void endToEndWompiWebCheckoutFlow() throws Exception {
        // 1. Create order (COP 50000.00 → amount_in_cents 5_000_000)
        String createResponse = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {
                                    "externalReference": "IT-WOMPI-001",
                                    "amount": 50000,
                                    "currency": "COP",
                                    "description": "Wompi integration test"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andReturn().getResponse().getContentAsString();

        UUID orderId = UUID.fromString(extractJsonField(createResponse, "id"));

        // 2. Initiate payment — NO HTTP call expected to Wompi at this step.
        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"WOMPI\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providerReferenceId", is(orderId.toString())))
                .andExpect(jsonPath("$.initUrl", startsWith(CHECKOUT_BASE + "?public-key=" + PUBLIC_KEY)))
                .andExpect(jsonPath("$.initUrl", containsString("&amount-in-cents=5000000")))
                .andExpect(jsonPath("$.initUrl", containsString("&reference=" + orderId)))
                .andExpect(jsonPath("$.initUrl", containsString("&signature:integrity=")))
                .andExpect(jsonPath("$.status", is("PENDING")));

        wompi.verify(0, anyRequestedFor(anyUrl()));
        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);

        // 3. Send webhook (status + reference travel in the body; no fetchDetails needed)
        String txId = "TX-IT-001";
        Map<String, Object> event = sampleEvent(txId, "APPROVED", 5_000_000L, orderId.toString(),
                1_700_000_000);
        signPayload(event, EVENTS_SECRET);
        String body = new ObjectMapper().writeValueAsString(event);

        mvc.perform(post("/webhooks/WOMPI")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk());

        // 4. DB state updated to PAID / APPROVED
        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.PAID);

        List<Payment> payments = paymentRepo.findByOrderId(orderId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payments.get(0).getExternalPaymentId()).isEqualTo(txId);
        assertThat(payments.get(0).getProviderReferenceId()).isEqualTo(orderId.toString());
        assertThat(payments.get(0).getProvider()).isEqualTo(ProviderType.WOMPI);

        // GET /transactions/{id} MUST NOT have been called.
        wompi.verify(0, getRequestedFor(urlPathMatching("/transactions/.*")));
    }

    @Test
    void webhookWithInvalidSignatureReturns401AndDoesNotUpdateOrder() throws Exception {
        String orderJson = mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("""
                                {"externalReference":"IT-WOMPI-BAD-SIG","amount":1000,"currency":"COP"}
                                """))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(extractJsonField(orderJson, "id"));

        mvc.perform(post("/api/orders/{id}/payments", orderId)
                        .contentType("application/json")
                        .content("{\"provider\": \"WOMPI\"}"))
                .andExpect(status().isOk());

        Map<String, Object> event = sampleEvent("TX-BAD", "APPROVED", 100_000L,
                orderId.toString(), 1_700_000_100);
        // Sign with a WRONG secret so the checksum embedded in the body is invalid.
        signPayload(event, "wrong-secret");
        String body = new ObjectMapper().writeValueAsString(event);

        mvc.perform(post("/webhooks/WOMPI")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isUnauthorized());

        assertThat(orderRepo.findById(orderId)).get()
                .extracting("status").isEqualTo(OrderStatus.AWAITING_PAYMENT);
    }

    private static Map<String, Object> sampleEvent(String txId, String status, long amountCents,
                                                   String reference, int timestamp) {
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

    @SuppressWarnings("unchecked")
    private static void signPayload(Map<String, Object> payload, String secret) {
        Map<String, Object> signature = (Map<String, Object>) payload.get("signature");
        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        List<String> properties = (List<String>) signature.get("properties");

        StringBuilder concat = new StringBuilder();
        for (String path : properties) {
            concat.append(resolvePath(data, path));
        }
        concat.append(payload.get("timestamp")).append(secret);

        signature.put("checksum", sha256Hex(concat.toString()));
    }

    @SuppressWarnings("unchecked")
    private static Object resolvePath(Map<String, Object> root, String path) {
        Object cur = root;
        for (String s : path.split("\\.")) {
            cur = ((Map<String, Object>) cur).get(s);
        }
        return cur;
    }

    private static String sha256Hex(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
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
