package com.codeasysolutions.pay.provider.wompi;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Wompi Web Checkout uses four distinct credentials:
 *
 * <ul>
 *   <li>{@code publicKey} — shipped in the redirect URL ({@code pub_test_*} / {@code pub_prod_*}).</li>
 *   <li>{@code privateKey} — Bearer token for private API calls like {@code GET /transactions/{id}}
 *       ({@code prv_test_*} / {@code prv_prod_*}).</li>
 *   <li>{@code integritySecret} — used to sign the outbound checkout URL
 *       ({@code signature:integrity} query param).</li>
 *   <li>{@code eventsSecret} — used to validate inbound webhook signatures
 *       ({@code signature.checksum} in the event body).</li>
 * </ul>
 *
 * <p>{@code baseUrl} and {@code checkoutUrl} are overridable for tests (WireMock).</p>
 */
@ConfigurationProperties(prefix = "wompi")
public class WompiConfig {

    private String publicKey;
    private String privateKey;
    private String integritySecret;
    private String eventsSecret;

    /** Private API host — defaults to production. */
    private String baseUrl = "https://production.wompi.co/v1";

    /** Checkout redirect host — defaults to production. */
    private String checkoutUrl = "https://checkout.wompi.co/p/";

    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }

    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String privateKey) { this.privateKey = privateKey; }

    public String getIntegritySecret() { return integritySecret; }
    public void setIntegritySecret(String integritySecret) { this.integritySecret = integritySecret; }

    public String getEventsSecret() { return eventsSecret; }
    public void setEventsSecret(String eventsSecret) { this.eventsSecret = eventsSecret; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getCheckoutUrl() { return checkoutUrl; }
    public void setCheckoutUrl(String checkoutUrl) { this.checkoutUrl = checkoutUrl; }
}
