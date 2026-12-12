package com.codeasysolutions.pay.provider.wompi;

/**
 * Pure value object representing a Wompi Web Checkout URL assembly.
 *
 * <p>Unlike Bold/MP, Wompi's redirect flow does not require an HTTP request at init
 * time: the merchant builds a signed URL and sends the browser there. This record
 * groups the inputs so the URL construction logic stays testable.</p>
 */
public final class WompiRequests {

    private WompiRequests() { }

    public record CheckoutUrlRequest(
            String publicKey,
            String currency,
            long amountInCents,
            String reference,
            String redirectUrl,
            String integritySignature
    ) { }
}
