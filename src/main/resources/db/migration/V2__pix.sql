CREATE TABLE pix_charges (
    txid        VARCHAR(64) PRIMARY KEY,
    account_id  UUID NOT NULL REFERENCES accounts(id),
    amount      NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_pix_charges_account ON pix_charges (account_id);

CREATE TABLE webhook_events (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_type         VARCHAR(30) NOT NULL CHECK (event_type IN ('PAYMENT_RECEIVED','REFUND_RECEIVED')),
    provider_event_id  VARCHAR(100) NOT NULL,
    payload            JSONB NOT NULL,
    status             VARCHAR(20) NOT NULL CHECK (status IN ('RECEIVED','PENDING','PROCESSED','NEEDS_REVIEW','FAILED')),
    last_error         TEXT,
    received_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at       TIMESTAMPTZ,
    CONSTRAINT uq_webhook_events_type_provider_id UNIQUE (event_type, provider_event_id)
);
CREATE INDEX idx_webhook_events_pending
    ON webhook_events (status, id) WHERE status IN ('RECEIVED','PENDING');
