package com.codeasysolutions.pay.provider.wompi;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;

/**
 * Validates the Wompi event signature.
 *
 * <p>Unlike Bold/MP, Wompi carries the signature <em>inside the body</em>, not in a
 * header. The event JSON ships two fields that cooperate:</p>
 *
 * <pre>
 * {
 *   ...,
 *   "timestamp": 1530291411,
 *   "signature": {
 *     "properties": ["transaction.id", "transaction.status", "transaction.amount_in_cents"],
 *     "checksum":   "3476DDA50F64CD7CEB03C194F7..."
 *   }
 * }
 * </pre>
 *
 * <p>The checksum is computed as:</p>
 *
 * <pre>
 *   checksum = hex( SHA256( concat(values of properties, in order) + timestamp + eventsSecret ) )
 * </pre>
 *
 * <p>Property paths are dotted and resolve into {@code data} (so
 * {@code "transaction.id"} reads {@code data.transaction.id}). Wompi documents the
 * checksum as uppercase hex, but we compare case-insensitively to tolerate
 * dashboard-generated test payloads that sometimes lowercase it.</p>
 */
final class WompiSignatureValidator {

    private WompiSignatureValidator() { }

    @SuppressWarnings("unchecked")
    static boolean isValid(Map<String, Object> payload, String eventsSecret) {
        if (payload == null || eventsSecret == null || eventsSecret.isEmpty()) {
            return false;
        }

        Map<String, Object> signature = (Map<String, Object>) payload.get("signature");
        Object timestamp = payload.get("timestamp");
        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        if (signature == null || timestamp == null || data == null) {
            return false;
        }

        List<String> properties = (List<String>) signature.get("properties");
        String checksum = (String) signature.get("checksum");
        if (properties == null || properties.isEmpty() || checksum == null) {
            return false;
        }

        StringBuilder concat = new StringBuilder();
        for (String path : properties) {
            Object value = resolvePath(data, path);
            if (value == null) {
                return false;
            }
            concat.append(value);
        }
        concat.append(timestamp).append(eventsSecret);

        String computed = sha256Hex(concat.toString());

        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                checksum.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Object resolvePath(Map<String, Object> root, String dottedPath) {
        Object current = root;
        for (String segment : dottedPath.split("\\.")) {
            if (!(current instanceof Map<?, ?> m)) {
                return null;
            }
            current = ((Map<String, Object>) m).get(segment);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private static String sha256Hex(String data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
