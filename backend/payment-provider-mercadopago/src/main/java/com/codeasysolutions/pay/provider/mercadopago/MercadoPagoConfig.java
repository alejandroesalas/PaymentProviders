package com.codeasysolutions.pay.provider.mercadopago;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mercadopago")
public class MercadoPagoConfig {

    /** Access token (sandbox: TEST-..., production: APP_USR-...). */
    private String accessToken;

    /** Secret used to validate the x-signature header on incoming webhooks. */
    private String webhookSecret;

    /** Overrideable for tests (WireMock); defaults to the real MP endpoint. */
    private String baseUrl = "https://api.mercadopago.com";

    /**
     * Default buyer email sent as {@code payer.email} on every order.
     * The Orders API expects a payer; for the lab we use a sandbox placeholder.
     * In production this should come from the authenticated user.
     */
    private String defaultPayerEmail = "test_user@testuser.com";

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }

    public String getWebhookSecret() { return webhookSecret; }
    public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getDefaultPayerEmail() { return defaultPayerEmail; }
    public void setDefaultPayerEmail(String defaultPayerEmail) { this.defaultPayerEmail = defaultPayerEmail; }
}
