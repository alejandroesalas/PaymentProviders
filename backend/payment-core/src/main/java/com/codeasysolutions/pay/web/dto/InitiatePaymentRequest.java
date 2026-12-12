package com.codeasysolutions.pay.web.dto;

import com.codeasysolutions.pay.domain.ProviderType;
import jakarta.validation.constraints.NotNull;

public record InitiatePaymentRequest(
        @NotNull ProviderType provider
) { }
