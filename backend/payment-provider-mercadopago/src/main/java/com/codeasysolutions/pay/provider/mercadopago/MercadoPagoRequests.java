package com.codeasysolutions.pay.provider.mercadopago;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;

/**
 * Typed request bodies for the MercadoPago Orders API.
 *
 * <p>Record field names are camelCase (Java convention); {@code @JsonNaming} maps them
 * to snake_case at the wire (MP's convention). {@code @JsonInclude(NON_NULL)} on the
 * top-level request drops optional fields that weren't set.</p>
 */
public final class MercadoPagoRequests {

    private MercadoPagoRequests() { }

    @JsonNaming(SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CreateOrderRequest(
            String type,
            String processingMode,
            String totalAmount,
            String externalReference,
            String description,
            Payer payer,
            List<Item> items,
            Config config
    ) { }

    public record Payer(String email) { }

    @JsonNaming(SnakeCaseStrategy.class)
    public record Item(
            String title,
            int quantity,
            String unitPrice
    ) { }

    public record Config(Online online) { }

    @JsonNaming(SnakeCaseStrategy.class)
    public record Online(
            String successUrl,
            String failureUrl,
            String pendingUrl,
            String autoReturn
    ) { }
}
