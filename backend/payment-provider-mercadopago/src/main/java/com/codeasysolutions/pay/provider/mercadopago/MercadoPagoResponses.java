package com.codeasysolutions.pay.provider.mercadopago;

import java.util.Map;

/**
 * Typed response views over MercadoPago API payloads.
 *
 * <p>Each record exposes the fields we actually consume, plus the full {@code raw} Map
 * for JSONB persistence and debugging. Static {@code fromMap} factories do the casts
 * in one place so the caller stays type-safe.</p>
 */
public final class MercadoPagoResponses {

    private MercadoPagoResponses() { }

    /**
     * Response of {@code POST /v1/orders}. Fields covered are the minimum we need
     * to build a {@code PaymentInit}; the rest lives in {@code raw}.
     */
    public record CreateOrder(
            String id,
            String checkoutUrl,
            String status,
            String externalReference,
            Map<String, Object> raw
    ) {
        public static CreateOrder fromMap(Map<String, Object> m) {
            return new CreateOrder(
                    stringOrNull(m, "id"),
                    stringOrNull(m, "checkout_url"),
                    stringOrNull(m, "status"),
                    stringOrNull(m, "external_reference"),
                    m);
        }
    }

    /**
     * Response of {@code GET /v1/payments/{id}}. {@code id} is normalized to String
     * because MP returns it as a JSON number for payments.
     */
    public record PaymentDetails(
            String id,
            String status,
            String externalReference,
            Map<String, Object> raw
    ) {
        public static PaymentDetails fromMap(Map<String, Object> m) {
            Object rawId = m.get("id");
            return new PaymentDetails(
                    rawId == null ? null : String.valueOf(rawId),
                    stringOrNull(m, "status"),
                    stringOrNull(m, "external_reference"),
                    m);
        }
    }

    private static String stringOrNull(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
