package com.codeasysolutions.pay.provider.bold;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "bold")
public class BoldConfig {

    /** Public identity key (sent as {@code Authorization: x-api-key <identity>}). */
    private String identityKey;

    /** Secret key used to validate the {@code x-bold-signature} header on webhooks. */
    private String secretKey;

    /** Overrideable for tests (WireMock); defaults to Bold's production host. */
    private String baseUrl = "https://integrations.api.bold.co";

    public String getIdentityKey() { return identityKey; }
    public void setIdentityKey(String identityKey) { this.identityKey = identityKey; }

    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
}
