-- Setup object id returned by the provider at init time (e.g. MercadoPago preference_id,
-- PayPal order_id). The "real" payment id lives in external_payment_id and is populated
-- after the user completes the payment (via webhook).
ALTER TABLE payments
    ADD COLUMN provider_reference_id VARCHAR(100);

CREATE UNIQUE INDEX uk_payments_provider_reference
    ON payments (provider, provider_reference_id)
    WHERE provider_reference_id IS NOT NULL;
