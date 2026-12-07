package com.aesalas.paymentlab.provider;

import java.util.Map;

public record PaymentInit(
        String externalPaymentId,
        String initUrl,
        Map<String, Object> rawResponse
) { }
