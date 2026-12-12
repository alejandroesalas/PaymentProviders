package com.codeasysolutions.pay.provider.bold;

import java.util.Map;

/**
 * Typed response views over Bold API payloads.
 *
 * <p>Each record exposes the fields we actually consume, plus the full {@code raw} Map
 * for JSONB persistence and debugging. Static {@code fromMap} factories do the casts
 * in one place so the caller stays type-safe.</p>
 */
public final class BoldResponses {

    private BoldResponses() { }

    /**
     * Response of {@code POST /online/link/v1}. The useful fields live inside the
     * {@code payload} envelope; errors come back in a sibling array.
     */
    public record CreateLink(
            String paymentLink,
            String url,
            Map<String, Object> raw
    ) {
        @SuppressWarnings("unchecked")
        public static CreateLink fromMap(Map<String, Object> m) {
            Map<String, Object> payload = (Map<String, Object>) m.get("payload");
            if (payload == null) {
                throw new IllegalStateException("Bold create-link response missing 'payload'");
            }
            return new CreateLink(
                    stringOrNull(payload, "payment_link"),
                    stringOrNull(payload, "url"),
                    m);
        }
    }

    /**
     * Response of {@code GET /online/link/v1/{id}}. {@code status} drives
     * {@link BoldStatusMapper#mapLinkStatus}; {@code reference} carries our order id.
     */
    public record LinkDetails(
            String id,
            String status,
            String transactionId,
            String reference,
            Map<String, Object> raw
    ) {
        public static LinkDetails fromMap(Map<String, Object> m) {
            return new LinkDetails(
                    stringOrNull(m, "id"),
                    stringOrNull(m, "status"),
                    stringOrNull(m, "transaction_id"),
                    stringOrNull(m, "reference"),
                    m);
        }
    }

    private static String stringOrNull(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
