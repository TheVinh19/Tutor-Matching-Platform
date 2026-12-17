-- Payment by escrow (spec 2026-12-10, mục 4.1): payment-service prices a proposal by the tutor's rank when it was sent (P15),
-- and the plan is confirmed by its PaymentSucceeded event instead of a button. payment_status: PAID_HELD once confirmed that way.
ALTER TABLE plans ADD COLUMN tutor_rank smallint CHECK (tutor_rank BETWEEN 1 AND 3);

-- Events to Kafka in the same transaction as the change (common-core Outbox), and events already applied (consumer dedupe).
CREATE TABLE outbox (
    id          uuid PRIMARY KEY,
    topic       varchar(64) NOT NULL,
    event_key   varchar(64) NOT NULL,
    body        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    sent_at     timestamptz
);
CREATE INDEX outbox_unsent ON outbox (created_at) WHERE sent_at IS NULL;

CREATE TABLE processed_events (
    event_id      uuid PRIMARY KEY,
    processed_at  timestamptz NOT NULL DEFAULT now()
);
