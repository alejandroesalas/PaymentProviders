package com.codeasysolutions.pay.provider.mercadopago;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class MercadoPagoSignatureValidatorTest {

    private static final String SECRET = "test-secret-12345";
    private static final String DATA_ID = "9999999999";
    private static final String REQUEST_ID = "f6a0f3fe-6f0c-4f0f-b5a2-7a2f3f1a4b7c";
    private static final String TS = "1731000000";

    @Test
    void returnsTrueWhenSignatureMatches() {
        String template = "id:" + DATA_ID + ";request-id:" + REQUEST_ID + ";ts:" + TS + ";";
        String v1 = hmacSha256Hex(SECRET, template);
        String header = "ts=" + TS + ",v1=" + v1;

        boolean valid = MercadoPagoSignatureValidator.isValid(header, REQUEST_ID, DATA_ID, SECRET);

        assertThat(valid).isTrue();
    }

    @Test
    void returnsFalseWhenSignatureDoesNotMatch() {
        String header = "ts=" + TS + ",v1=deadbeefdeadbeefdeadbeefdeadbeef";

        boolean valid = MercadoPagoSignatureValidator.isValid(header, REQUEST_ID, DATA_ID, SECRET);

        assertThat(valid).isFalse();
    }

    @Test
    void returnsFalseWhenSecretDiffers() {
        String template = "id:" + DATA_ID + ";request-id:" + REQUEST_ID + ";ts:" + TS + ";";
        String v1 = hmacSha256Hex("other-secret", template);
        String header = "ts=" + TS + ",v1=" + v1;

        boolean valid = MercadoPagoSignatureValidator.isValid(header, REQUEST_ID, DATA_ID, SECRET);

        assertThat(valid).isFalse();
    }

    @Test
    void returnsFalseWhenDataIdDiffers() {
        String template = "id:" + DATA_ID + ";request-id:" + REQUEST_ID + ";ts:" + TS + ";";
        String v1 = hmacSha256Hex(SECRET, template);
        String header = "ts=" + TS + ",v1=" + v1;

        boolean valid = MercadoPagoSignatureValidator.isValid(header, REQUEST_ID, "different-id", SECRET);

        assertThat(valid).isFalse();
    }

    @Test
    void returnsFalseWhenHeaderMalformed() {
        boolean valid = MercadoPagoSignatureValidator.isValid(
                "not-a-valid-format", REQUEST_ID, DATA_ID, SECRET);

        assertThat(valid).isFalse();
    }

    @Test
    void returnsFalseWhenAnyInputMissing() {
        assertThat(MercadoPagoSignatureValidator.isValid(null, REQUEST_ID, DATA_ID, SECRET)).isFalse();
        assertThat(MercadoPagoSignatureValidator.isValid("ts=1,v1=aa", null, DATA_ID, SECRET)).isFalse();
        assertThat(MercadoPagoSignatureValidator.isValid("ts=1,v1=aa", REQUEST_ID, null, SECRET)).isFalse();
        assertThat(MercadoPagoSignatureValidator.isValid("ts=1,v1=aa", REQUEST_ID, DATA_ID, null)).isFalse();
        assertThat(MercadoPagoSignatureValidator.isValid("ts=1,v1=aa", REQUEST_ID, DATA_ID, "")).isFalse();
    }

    private static String hmacSha256Hex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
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
