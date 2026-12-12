package com.codeasysolutions.pay.provider.bold;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * Typed request bodies for the Bold Payment Links API.
 *
 * <p>Bold uses {@code snake_case} at the wire; {@code @JsonNaming} maps our camelCase
 * record fields. {@code @JsonInclude(NON_NULL)} drops the optional fields we don't set.</p>
 */
public final class BoldRequests {

    private BoldRequests() { }

    @JsonNaming(SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CreateLinkRequest(
            String amountType,
            Amount amount,
            String reference,
            String description,
            String callbackUrl,
            String payerEmail
    ) { }

    @JsonNaming(SnakeCaseStrategy.class)
    public record Amount(
            String currency,
            long totalAmount
    ) { }
}
