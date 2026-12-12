package com.codeasysolutions.pay.provider.bold;

import com.codeasysolutions.pay.domain.PaymentStatus;

/**
 * Maps Bold payment representations to the normalized {@link PaymentStatus}.
 *
 * <p>Bold exposes two overlapping taxonomies:</p>
 * <ul>
 *   <li>Webhook event {@code type}: {@code SALE_APPROVED}, {@code SALE_REJECTED},
 *       {@code VOID_APPROVED}, {@code VOID_REJECTED}.</li>
 *   <li>Payment-link {@code status}: {@code ACTIVE}, {@code PROCESSING}, {@code PAID},
 *       {@code REJECTED}, {@code CANCELLED}, {@code EXPIRED}.</li>
 * </ul>
 */
final class BoldStatusMapper {

    private BoldStatusMapper() { }

    /**
     * Maps a webhook event type. A {@code VOID_REJECTED} is not a state transition
     * (the void attempt failed, prior state stands) → {@code null} tells the caller
     * to skip the local update.
     */
    static PaymentStatus mapEventType(String eventType) {
        if (eventType == null) {
            return null;
        }
        return switch (eventType) {
            case "SALE_APPROVED" -> PaymentStatus.APPROVED;
            case "SALE_REJECTED" -> PaymentStatus.REJECTED;
            case "VOID_APPROVED" -> PaymentStatus.CANCELLED;
            case "VOID_REJECTED" -> null;
            default -> null;
        };
    }

    /** Maps a payment-link status (returned by {@code GET /online/link/v1/{id}}). */
    static PaymentStatus mapLinkStatus(String linkStatus) {
        if (linkStatus == null) {
            return PaymentStatus.PENDING;
        }
        return switch (linkStatus) {
            case "PAID" -> PaymentStatus.APPROVED;
            case "REJECTED" -> PaymentStatus.REJECTED;
            case "CANCELLED", "EXPIRED" -> PaymentStatus.CANCELLED;
            case "ACTIVE", "PROCESSING" -> PaymentStatus.PENDING;
            default -> PaymentStatus.PENDING;
        };
    }
}
