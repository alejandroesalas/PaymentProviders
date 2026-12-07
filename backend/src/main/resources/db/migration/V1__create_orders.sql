CREATE TABLE orders (
    id                  UUID         PRIMARY KEY,
    external_reference  VARCHAR(50)  NOT NULL UNIQUE,
    amount              NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    currency            CHAR(3)       NOT NULL,
    status              VARCHAR(20)   NOT NULL,
    description         TEXT,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_orders_status     ON orders (status);
CREATE INDEX idx_orders_created_at ON orders (created_at);
