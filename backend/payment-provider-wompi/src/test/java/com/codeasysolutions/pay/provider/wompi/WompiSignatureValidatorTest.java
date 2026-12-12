package com.codeasysolutions.pay.provider.wompi;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WompiSignatureValidatorTest {

    private static final String SECRET = "prod_events_test_secret";

    @Test
    void returnsTrueWhenChecksumMatches() {
        Map<String, Object> payload = sampleEvent("TX-1", "APPROVED", 4490000L, 1530291411);
        signPayload(payload, SECRET);

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isTrue();
    }

    @Test
    void returnsTrueWhenChecksumIsUppercase() {
        Map<String, Object> payload = sampleEvent("TX-2", "APPROVED", 1000L, 1530291500);
        signPayload(payload, SECRET);
        Map<String, Object> signature = cast(payload.get("signature"));
        signature.put("checksum", ((String) signature.get("checksum")).toUpperCase());

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isTrue();
    }

    @Test
    void returnsFalseWhenAnyPropertyValueWasTampered() {
        Map<String, Object> payload = sampleEvent("TX-3", "APPROVED", 1000L, 1530291600);
        signPayload(payload, SECRET);

        // Swap APPROVED → DECLINED after signing. The checksum should no longer match.
        Map<String, Object> data = cast(payload.get("data"));
        Map<String, Object> tx = cast(data.get("transaction"));
        tx.put("status", "DECLINED");

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenEventsSecretDiffers() {
        Map<String, Object> payload = sampleEvent("TX-4", "APPROVED", 1000L, 1530291700);
        signPayload(payload, "other-secret");

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenSignatureBlockIsMissing() {
        Map<String, Object> payload = sampleEvent("TX-5", "APPROVED", 1000L, 1530291800);
        payload.remove("signature");

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenPropertyPathResolvesToNull() {
        Map<String, Object> payload = sampleEvent("TX-6", "APPROVED", 1000L, 1530291900);
        Map<String, Object> signature = cast(payload.get("signature"));
        signature.put("properties", List.of("transaction.nonexistent"));

        assertThat(WompiSignatureValidator.isValid(payload, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenAnyRequiredInputIsMissing() {
        Map<String, Object> payload = sampleEvent("TX-7", "APPROVED", 1000L, 1530292000);
        signPayload(payload, SECRET);

        assertThat(WompiSignatureValidator.isValid(null, SECRET)).isFalse();
        assertThat(WompiSignatureValidator.isValid(payload, null)).isFalse();
        assertThat(WompiSignatureValidator.isValid(payload, "")).isFalse();
    }

    private static Map<String, Object> sampleEvent(String txId, String status, long amountCents,
                                                    int timestamp) {
        Map<String, Object> tx = new LinkedHashMap<>();
        tx.put("id", txId);
        tx.put("status", status);
        tx.put("amount_in_cents", amountCents);
        tx.put("reference", "ORDER-REF");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("transaction", tx);

        Map<String, Object> signature = new LinkedHashMap<>();
        signature.put("properties", List.of(
                "transaction.id", "transaction.status", "transaction.amount_in_cents"));
        // checksum filled in by signPayload()

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", "transaction.updated");
        payload.put("data", data);
        payload.put("signature", signature);
        payload.put("timestamp", timestamp);
        return payload;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object o) {
        return (Map<String, Object>) o;
    }

    static void signPayload(Map<String, Object> payload, String secret) {
        Map<String, Object> signature = cast(payload.get("signature"));
        Map<String, Object> data = cast(payload.get("data"));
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
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
