package com.aesalas.paymentlab.provider.mercadopago;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mercadopago")
public class MercadoPagoConfig {

    /** Sandbox access token (TEST-...). */
    private String accessToken;

    /** Secret used to validate the x-signature header on incoming webhooks. */
    private String webhookSecret;

    /** Overrideable for tests (WireMock); defaults to the real MP endpoint. */
    private String baseUrl = "https://api.mercadopago.com";

    /** When true (sandbox), use sandbox_init_point from the preference response. */
    private boolean sandbox = true;

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }

    public String getWebhookSecret() { return webhookSecret; }
    public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public boolean isSandbox() { return sandbox; }
    public void setSandbox(boolean sandbox) { this.sandbox = sandbox; }
}
