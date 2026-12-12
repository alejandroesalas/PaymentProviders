package com.codeasysolutions.pay.provider.mercadopago;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Validates the MercadoPago webhook signature.
 *
 * <p>MP sends two headers:
 * <ul>
 *   <li>{@code x-signature}: {@code ts=<timestamp>,v1=<hmac-sha256-hex>}</li>
 *   <li>{@code x-request-id}: request uuid</li>
 * </ul>
 *
 * <p>The signed template is:
 * {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;}
 * HMAC-SHA256 with the webhook secret must equal the {@code v1} hex value.
 */
final class MercadoPagoSignatureValidator {

    private MercadoPagoSignatureValidator() { }

    static boolean isValid(String signatureHeader, String requestId, String dataId, String secret) {
        if (signatureHeader == null || requestId == null || dataId == null
                || secret == null || secret.isEmpty()) {
            return false;
        }

        String ts = null;
        String v1 = null;
        for (String part : signatureHeader.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) continue;
            switch (kv[0].trim()) {
                case "ts" -> ts = kv[1].trim();
                case "v1" -> v1 = kv[1].trim();
            }
        }
        if (ts == null || v1 == null) {
            return false;
        }

        String template = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
        String computed = hmacSha256Hex(secret, template);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                v1.getBytes(StandardCharsets.UTF_8));
    }

    private static String hmacSha256Hex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", e);
        }
    }
}
