package com.aesalas.paymentlab.web.dto;

import com.aesalas.paymentlab.domain.ProviderType;
import jakarta.validation.constraints.NotNull;

public record InitiatePaymentRequest(
        @NotNull ProviderType provider
) { }
