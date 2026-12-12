CREATE TABLE payments (
    id                   UUID         PRIMARY KEY,
    order_id             UUID         NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    provider             VARCHAR(20)  NOT NULL,
    external_payment_id  VARCHAR(100),
    status               VARCHAR(20)  NOT NULL,
    init_url             TEXT,
    raw_response         JSONB,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_payments_provider_external UNIQUE (provider, external_payment_id)
);

CREATE INDEX idx_payments_order_id ON payments (order_id);
CREATE INDEX idx_payments_provider ON payments (provider);
CREATE INDEX idx_payments_status   ON payments (status);
