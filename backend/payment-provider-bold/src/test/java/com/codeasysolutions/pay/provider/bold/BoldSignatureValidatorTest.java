package com.codeasysolutions.pay.provider.bold;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class BoldSignatureValidatorTest {

    private static final String SECRET = "bold-webhook-secret-abc";
    private static final String BODY = """
            {"id":"n-1","type":"SALE_APPROVED","data":{"payment_id":"pay-1"}}""";

    @Test
    void returnsTrueWhenSignatureMatches() {
        String signature = sign(SECRET, BODY);

        assertThat(BoldSignatureValidator.isValid(signature, BODY, SECRET)).isTrue();
    }

    @Test
    void returnsTrueWhenSignatureHasSurroundingWhitespace() {
        String signature = sign(SECRET, BODY);

        assertThat(BoldSignatureValidator.isValid("  " + signature + "\n", BODY, SECRET)).isTrue();
    }

    @Test
    void returnsFalseWhenSignatureDoesNotMatch() {
        assertThat(BoldSignatureValidator.isValid(
                "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef",
                BODY, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenSecretDiffers() {
        String signature = sign("other-secret", BODY);

        assertThat(BoldSignatureValidator.isValid(signature, BODY, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenBodyDiffers() {
        String signature = sign(SECRET, BODY);

        String tampered = BODY.replace("SALE_APPROVED", "SALE_REJECTED");

        assertThat(BoldSignatureValidator.isValid(signature, tampered, SECRET)).isFalse();
    }

    @Test
    void returnsFalseWhenAnyInputMissing() {
        assertThat(BoldSignatureValidator.isValid(null, BODY, SECRET)).isFalse();
        assertThat(BoldSignatureValidator.isValid("abc", null, SECRET)).isFalse();
        assertThat(BoldSignatureValidator.isValid("abc", BODY, null)).isFalse();
        assertThat(BoldSignatureValidator.isValid("abc", BODY, "")).isFalse();
    }

    /**
     * Mirrors Bold's documented scheme: hex(HMAC-SHA256(secret, base64(rawBody))).
     */
    private static String sign(String secret, String rawBody) {
        try {
            String base64Body = Base64.getEncoder()
                    .encodeToString(rawBody.getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(base64Body.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
