CREATE TABLE payment_transactions (
    id                 UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID           NOT NULL,
    type               VARCHAR(10)    NOT NULL CHECK (type IN ('TOPUP','WITHDRAWAL')),
    amount             NUMERIC(15,2)  NOT NULL CHECK (amount > 0),
    status             VARCHAR(10)    NOT NULL CHECK (status IN ('COMPLETED','FAILED')),
    bank_reference_id  VARCHAR(255),
    failure_reason     VARCHAR(255),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_payment_transactions_user_id ON payment_transactions(user_id);
CREATE INDEX idx_payment_transactions_user_time ON payment_transactions(user_id, created_at DESC);

CREATE TABLE idempotency_keys (
    idempotency_key VARCHAR(255) PRIMARY KEY,
    response_body   TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ  NOT NULL DEFAULT now() + INTERVAL '24 hours'
);

CREATE TABLE outbox_events (
    id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    topic        VARCHAR(255) NOT NULL,
    payload      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published    BOOLEAN      NOT NULL DEFAULT false,
    published_at TIMESTAMPTZ
);
