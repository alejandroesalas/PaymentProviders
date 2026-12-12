package com.codeasysolutions.pay.provider.bold;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Validates the Bold webhook signature.
 *
 * <p>Bold sends a single header {@code x-bold-signature} holding a lowercase hex HMAC
 * digest. The signature is produced by a two-step encoding Bold documents as
 * "cifrar el cuerpo en Base64 utilizando la llave secreta con HMAC-SHA256":</p>
 *
 * <ol>
 *   <li>Base64-encode the raw request body</li>
 *   <li>HMAC-SHA256 that Base64 string with the merchant secret</li>
 *   <li>Lowercase hex the digest</li>
 * </ol>
 *
 * <p>In Bold's test/sandbox mode the secret is the empty string.</p>
 */
final class BoldSignatureValidator {

    private BoldSignatureValidator() { }

    static boolean isValid(String signatureHeader, String rawBody, String secret) {
        if (signatureHeader == null || rawBody == null || secret == null || secret.isEmpty()) {
            return false;
        }

        String base64Body = Base64.getEncoder().encodeToString(rawBody.getBytes(StandardCharsets.UTF_8));
        String computed = hmacSha256Hex(secret, base64Body);

        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                signatureHeader.trim().getBytes(StandardCharsets.UTF_8));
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
