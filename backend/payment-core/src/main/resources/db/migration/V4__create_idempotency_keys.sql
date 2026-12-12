CREATE TABLE idempotency_keys (
    key            VARCHAR(100) PRIMARY KEY,
    order_id       UUID         NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    response_body  JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at     TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_idempotency_keys_expires_at ON idempotency_keys (expires_at);
