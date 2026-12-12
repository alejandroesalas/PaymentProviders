CREATE TABLE webhook_events (
    id                UUID         PRIMARY KEY,
    provider          VARCHAR(20)  NOT NULL,
    event_id          VARCHAR(100) NOT NULL,
    event_type        VARCHAR(50),
    payload           JSONB        NOT NULL,
    signature_valid   BOOLEAN      NOT NULL,
    received_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ,
    processing_error  TEXT,
    CONSTRAINT uk_webhook_events_provider_event UNIQUE (provider, event_id)
);

CREATE INDEX idx_webhook_events_received_at ON webhook_events (received_at);
CREATE INDEX idx_webhook_events_unprocessed ON webhook_events (processed_at)
    WHERE processed_at IS NULL;
