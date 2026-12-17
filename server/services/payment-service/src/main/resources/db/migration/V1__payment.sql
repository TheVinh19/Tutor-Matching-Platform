-- Payment for a study period (spec 2026-12-10, mục 4.1 and 5). Money is held by the licensed partner; this is the platform's record.

-- P15 tuition. A planned session is always 120 minutes (P02, CA02), so the per-session price is what a charge uses.
CREATE TABLE rank_prices (
    rank         int NOT NULL CHECK (rank BETWEEN 1 AND 3),
    mode         varchar(16) NOT NULL CHECK (mode IN ('ONLINE', 'OFFLINE')),
    per_hour     bigint NOT NULL CHECK (per_hour > 0),
    per_session  bigint NOT NULL CHECK (per_session > 0),
    PRIMARY KEY (rank, mode)
);
INSERT INTO rank_prices (rank, mode, per_hour, per_session) VALUES
    (1, 'ONLINE', 100000, 200000), (1, 'OFFLINE', 125000, 250000),
    (2, 'ONLINE', 150000, 300000), (2, 'OFFLINE', 180000, 360000),
    (3, 'ONLINE', 220000, 440000), (3, 'OFFLINE', 250000, 500000);

CREATE TABLE charges (
    id                 uuid PRIMARY KEY,
    plan_id            uuid NOT NULL,
    -- Proposal the learner pays for: booking confirms only that exact version.
    plan_version       varchar(40) NOT NULL,
    learner_id         uuid NOT NULL,
    tutor_id           uuid NOT NULL,
    kind               varchar(16) NOT NULL DEFAULT 'PLAN' CHECK (kind IN ('PLAN', 'RENEWAL', 'TOP_UP')),
    amount             bigint NOT NULL CHECK (amount > 0),
    provider           varchar(16) NOT NULL CHECK (provider IN ('PARTNER_MOCK', 'VNPAY_SANDBOX')),
    pay_url            text,
    expires_at         timestamptz NOT NULL,
    status             varchar(24) NOT NULL CHECK (status IN ('PENDING', 'EXPIRED', 'FAILED', 'PAID_AWAITING_HOLD', 'HOLD_UNKNOWN',
                                                              'HELD', 'REFUNDING', 'REFUNDED')),
    -- Set from the provider's report: its transaction ref, what it actually received and when the learner paid.
    provider_ref       varchar(64) UNIQUE,
    paid_amount        bigint,
    paid_at            timestamptz,
    hold_command_id    uuid UNIQUE,
    -- Commands go out after commit (PaymentJobs), never inside a webhook: the partner answers by webhook on the same rows.
    hold_sent_at       timestamptz,
    -- One fixed id per charge: however often the refund is resent, the partner refunds once.
    refund_command_id  uuid UNIQUE,
    refund_sent_at     timestamptz,
    -- DUPLICATE: a second payment for a plan another charge already confirmed (an old QR paid in time, reported late).
    refund_reason      varchar(16) CHECK (refund_reason IN ('LATE', 'MISMATCH', 'HOLD_FAILED', 'PLAN_EXPIRED', 'DUPLICATE')),
    plan_confirmed_at  timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    CHECK ((status IN ('REFUNDING', 'REFUNDED')) = (refund_reason IS NOT NULL))
);
-- Clicking pay twice or reloading must not create a second open request for the same proposal.
CREATE UNIQUE INDEX charges_one_pending ON charges (plan_id, plan_version) WHERE status = 'PENDING';
CREATE INDEX charges_plan ON charges (plan_id, created_at DESC);

-- Amount fixed per session before the gateway is called; refunding one session or a top-up later starts from these numbers.
CREATE TABLE charge_items (
    charge_id   uuid NOT NULL REFERENCES charges (id),
    session_id  uuid NOT NULL,
    start_at    timestamptz NOT NULL,
    rank        int NOT NULL,
    mode        varchar(16) NOT NULL,
    unit_price  bigint NOT NULL,
    amount      bigint NOT NULL CHECK (amount > 0),
    PRIMARY KEY (charge_id, session_id)
);

-- Every webhook once: PAYMENT:<provider_ref> or COMMAND:<command_id>. A repeat is answered OK and changes nothing.
CREATE TABLE webhook_events (
    event_key    varchar(80) PRIMARY KEY,
    payload      text NOT NULL,
    received_at  timestamptz NOT NULL DEFAULT now()
);

-- Events to Kafka, written in the same transaction as the change (common-core Outbox).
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
