package com.codeasysolutions.pay.provider.wompi;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.PaymentStatus;
import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.provider.PaymentInit;
import com.codeasysolutions.pay.provider.PaymentProvider;
import com.codeasysolutions.pay.provider.ProviderPaymentDetails;
import com.codeasysolutions.pay.provider.ProviderWebhookEvent;
import com.codeasysolutions.pay.provider.wompi.WompiResponses.TransactionDetails;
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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wompi Web Checkout integration ({@code https://checkout.wompi.co/p/}).
 *
 * <p>Wompi's redirect flow is asymmetric compared to MP/Bold: the <em>init</em> step
 * is purely client-side URL construction (no HTTP call), while the <em>status fetch</em>
 * uses an authenticated Bearer call. This asymmetry is why {@code createPayment} does
 * not hit the gateway and the {@code RestClient} is only used for {@link #fetchDetails}.</p>
 *
 * <p>Correlation anchor is our {@code order.id} UUID, passed as the {@code reference}
 * query param. Wompi echoes it back in {@code data.transaction.reference} both in the
 * webhook and in {@code GET /transactions/{id}}.</p>
 */
@Component
public class WompiProvider implements PaymentProvider {

    private static final Logger log = LoggerFactory.getLogger(WompiProvider.class);

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_MAP =
            new ParameterizedTypeReference<>() { };

    private final RestClient restClient;
    private final WompiConfig config;
    private final String publicUrl;
    private final ObjectMapper mapper;

    public WompiProvider(RestClient.Builder builder,
                         WompiConfig config,
                         @Value("${app.public-url}") String publicUrl,
                         ObjectMapper mapper) {
        this.config = config;
        this.publicUrl = publicUrl;
        this.mapper = mapper;
        this.restClient = builder
                .baseUrl(config.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.getPrivateKey())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public ProviderType type() {
        return ProviderType.WOMPI;
    }

    @Override
    public PaymentInit createPayment(Order order, UUID attemptId) {
        String reference = order.getId().toString();
        long amountInCents = order.getAmount()
                .multiply(java.math.BigDecimal.valueOf(100))
                .longValueExact();
        String currency = order.getCurrency();
        String redirectUrl = publicUrl + "/payment/return";

        String integritySignature = integritySignature(
                reference, amountInCents, currency, config.getIntegritySecret());

        String checkoutUrl = buildCheckoutUrl(
                config.getCheckoutUrl(),
                config.getPublicKey(),
                currency,
                amountInCents,
                reference,
                redirectUrl,
                integritySignature);

        log.info("Wompi checkout URL built reference={} amountInCents={}", reference, amountInCents);

        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("checkoutUrl", checkoutUrl);
        raw.put("integritySignature", integritySignature);
        raw.put("amountInCents", amountInCents);

        return new PaymentInit(reference, null, checkoutUrl, raw);
    }

    @Override
    public ProviderPaymentDetails fetchDetails(String externalPaymentId) {
        Map<String, Object> raw = restClient.get()
                .uri("/transactions/{id}", externalPaymentId)
                .retrieve()
                .body(JSON_MAP);

        if (raw == null) {
            throw new IllegalStateException(
                    "Wompi returned empty response for transaction " + externalPaymentId);
        }

        TransactionDetails details = TransactionDetails.fromMap(raw);

        return new ProviderPaymentDetails(
                details.id() != null ? details.id() : externalPaymentId,
                details.reference(),
                WompiStatusMapper.map(details.status()),
                details.raw());
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProviderWebhookEvent parseWebhook(HttpHeaders headers, String body) {
        Map<String, Object> parsed;
        try {
            parsed = mapper.readValue(body, new TypeReference<>() { });
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid Wompi webhook body", e);
        }

        String eventType = (String) parsed.get("event");
        Map<String, Object> data = (Map<String, Object>) parsed.get("data");
        Map<String, Object> transaction = data != null
                ? (Map<String, Object>) data.get("transaction")
                : null;

        String externalPaymentId = null;
        String externalReference = null;
        PaymentStatus status = null;
        if (transaction != null) {
            externalPaymentId = stringOrNull(transaction.get("id"));
            externalReference = stringOrNull(transaction.get("reference"));
            status = WompiStatusMapper.map(stringOrNull(transaction.get("status")));
        }

        // Wompi does not ship a top-level event id. Synthesize one that is stable across
        // retries of the SAME logical event (same status snapshot at the same instant).
        String eventId = (externalPaymentId != null ? externalPaymentId : "unknown")
                + "_" + (status != null ? status.name() : "NA")
                + "_" + parsed.get("timestamp");

        boolean valid = WompiSignatureValidator.isValid(parsed, config.getEventsSecret());

        return new ProviderWebhookEvent(
                eventId, eventType, externalPaymentId, externalReference, status, valid, parsed);
    }

    static String integritySignature(String reference, long amountInCents,
                                     String currency, String integritySecret) {
        String concat = reference + amountInCents + currency + integritySecret;
        return sha256Hex(concat);
    }

    static String buildCheckoutUrl(String checkoutBase, String publicKey, String currency,
                                   long amountInCents, String reference, String redirectUrl,
                                   String integritySignature) {
        return checkoutBase
                + "?public-key=" + enc(publicKey)
                + "&currency=" + enc(currency)
                + "&amount-in-cents=" + amountInCents
                + "&reference=" + enc(reference)
                + "&redirect-url=" + enc(redirectUrl)
                + "&signature:integrity=" + enc(integritySignature);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String stringOrNull(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static String sha256Hex(String data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
