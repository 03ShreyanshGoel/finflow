CREATE TABLE wallets (
    id          UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID           NOT NULL UNIQUE,
    currency    VARCHAR(3)     NOT NULL DEFAULT 'INR',
    created_at  TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE ledger_entries (
    id              UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    wallet_id       UUID           NOT NULL REFERENCES wallets(id),
    transaction_id  UUID           NOT NULL,
    entry_type      VARCHAR(10)    NOT NULL CHECK (entry_type IN ('DEBIT','CREDIT')),
    amount          NUMERIC(15,2)  NOT NULL CHECK (amount > 0),
    description     VARCHAR(255),
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_wallet_id  ON ledger_entries(wallet_id);
CREATE INDEX idx_ledger_txn_id     ON ledger_entries(transaction_id);
CREATE INDEX idx_ledger_wallet_time ON ledger_entries(wallet_id, created_at DESC);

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
