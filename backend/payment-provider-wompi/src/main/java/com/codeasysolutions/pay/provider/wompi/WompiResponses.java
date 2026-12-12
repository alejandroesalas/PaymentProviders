package com.codeasysolutions.pay.provider.wompi;

import java.util.Map;

/**
 * Typed views over Wompi API payloads.
 *
 * <p>Wompi wraps every REST response in a {@code {"data": {...}}} envelope.</p>
 */
public final class WompiResponses {

    private WompiResponses() { }

    /** Response of {@code GET /v1/transactions/{id}}. */
    public record TransactionDetails(
            String id,
            String status,
            String reference,
            Map<String, Object> raw
    ) {
        @SuppressWarnings("unchecked")
        public static TransactionDetails fromMap(Map<String, Object> m) {
            Map<String, Object> data = (Map<String, Object>) m.get("data");
            if (data == null) {
                throw new IllegalStateException("Wompi response missing 'data' envelope");
            }
            return new TransactionDetails(
                    stringOrNull(data, "id"),
                    stringOrNull(data, "status"),
                    stringOrNull(data, "reference"),
                    m);
        }
    }

    private static String stringOrNull(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
