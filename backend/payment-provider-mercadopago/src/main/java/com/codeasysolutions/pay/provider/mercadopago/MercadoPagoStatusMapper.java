package com.codeasysolutions.pay.provider.mercadopago;

import com.codeasysolutions.pay.domain.PaymentStatus;

/**
 * Maps MercadoPago payment status strings (as documented in the v1/payments API)
 * to the normalized {@link PaymentStatus}.
 */
final class MercadoPagoStatusMapper {

    private MercadoPagoStatusMapper() { }

    static PaymentStatus map(String mpStatus) {
        if (mpStatus == null) {
            return PaymentStatus.PENDING;
        }
        return switch (mpStatus) {
            case "approved" -> PaymentStatus.APPROVED;
            case "pending", "in_process", "in_mediation", "authorized" -> PaymentStatus.PENDING;
            case "rejected" -> PaymentStatus.REJECTED;
            case "cancelled" -> PaymentStatus.CANCELLED;
            case "refunded", "charged_back" -> PaymentStatus.REFUNDED;
            default -> PaymentStatus.PENDING;
        };
    }
}
