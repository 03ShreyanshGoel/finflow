CREATE TABLE notifications (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id    VARCHAR(255) NOT NULL UNIQUE,
    user_id     UUID         NOT NULL,
    type        VARCHAR(20)  NOT NULL CHECK (type IN ('TRANSFER_COMPLETED','PAYMENT_COMPLETED','PAYMENT_FAILED','PAYMENT_REVERSAL')),
    message     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_notifications_user_time ON notifications(user_id, created_at DESC);
