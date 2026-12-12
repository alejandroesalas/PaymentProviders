package com.codeasysolutions.pay.provider.wompi;

import com.codeasysolutions.pay.domain.PaymentStatus;

/**
 * Maps a Wompi transaction {@code status} to the normalized {@link PaymentStatus}.
 *
 * <p>Wompi uses the same taxonomy on both {@code GET /transactions/{id}} and the
 * webhook body ({@code data.transaction.status}):</p>
 *
 * <ul>
 *   <li>{@code APPROVED} — payment captured.</li>
 *   <li>{@code DECLINED} — rejected by issuer or fraud rules.</li>
 *   <li>{@code VOIDED} — authorization voided after the fact (treated as
 *       {@code CANCELLED}; a separate {@code REFUNDED} path exists for post-capture
 *       reversals but Wompi does not expose it in the primary status field).</li>
 *   <li>{@code ERROR} — gateway-side failure; mapped to {@code REJECTED} so the
 *       caller sees a terminal failure, not a retriable pending.</li>
 *   <li>{@code PENDING} — in-flight (PSE redirect, 3DS, Nequi push).</li>
 * </ul>
 */
final class WompiStatusMapper {

    private WompiStatusMapper() { }

    static PaymentStatus map(String wompiStatus) {
        if (wompiStatus == null) {
            return PaymentStatus.PENDING;
        }
        return switch (wompiStatus) {
            case "APPROVED" -> PaymentStatus.APPROVED;
            case "DECLINED", "ERROR" -> PaymentStatus.REJECTED;
            case "VOIDED" -> PaymentStatus.CANCELLED;
            case "PENDING" -> PaymentStatus.PENDING;
            default -> PaymentStatus.PENDING;
        };
    }
}
