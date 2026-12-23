-- Lumi holds the money (spec 2026-12-10, mục 4 and 5): charges become plain invoices; what came in, what is held per session and
-- what goes back are records of their own, and every movement is written to a ledger that is only added to.

-- The charges as they were, to compare invoice by invoice after the upgrade. Nothing writes to it.
CREATE TABLE charges_legacy AS SELECT * FROM charges;
ALTER TABLE charges_legacy ADD PRIMARY KEY (id);

ALTER TABLE charges ADD COLUMN code varchar(16);
UPDATE charges SET code = 'LUMI' || upper(substr(replace(id::text, '-', ''), 1, 10));
ALTER TABLE charges ALTER COLUMN code SET NOT NULL;
ALTER TABLE charges ADD CONSTRAINT charges_code_key UNIQUE (code);
-- Platform fee at the time the invoice was made; later changes of the fee do not touch it.
ALTER TABLE charges ADD COLUMN fee_percent int NOT NULL DEFAULT 15 CHECK (fee_percent BETWEEN 0 AND 100);

-- Money that came in, once per transaction of the provider. charge_id is empty while nobody knows which invoice it pays.
CREATE TABLE receipts (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    provider       varchar(16) NOT NULL,
    provider_txn   varchar(64) NOT NULL,
    charge_id      uuid REFERENCES charges (id),
    amount         bigint NOT NULL CHECK (amount > 0),
    paid_at        timestamptz NOT NULL,
    content        text NOT NULL DEFAULT '',
    payload        text NOT NULL DEFAULT '',
    status         varchar(16) NOT NULL CHECK (status IN ('ALLOCATED', 'REFUNDING', 'REFUNDED', 'REVIEW')),
    -- Why an admin has to look at it: NO_INVOICE (no or wrong invoice code) or REFUND_FAILED (the partner refused the refund).
    review_reason  varchar(16) CHECK (review_reason IN ('NO_INVOICE', 'REFUND_FAILED')),
    created_at     timestamptz NOT NULL DEFAULT app_now(),
    updated_at     timestamptz NOT NULL DEFAULT app_now(),
    UNIQUE (provider, provider_txn),
    CHECK ((status = 'REVIEW') = (review_reason IS NOT NULL)),
    CHECK (charge_id IS NOT NULL OR status <> 'ALLOCATED')
);
-- One transaction pays an invoice; any other one of the same invoice is refunded.
CREATE UNIQUE INDEX receipts_one_per_charge ON receipts (charge_id) WHERE status = 'ALLOCATED';
CREATE INDEX receipts_charge ON receipts (charge_id);

-- Refund orders. The id is the command id at the partner: the same id however often it is sent, a new row only after FAILED.
CREATE TABLE refunds (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    receipt_id    uuid NOT NULL REFERENCES receipts (id),
    amount        bigint NOT NULL CHECK (amount > 0),
    reason        varchar(16) NOT NULL CHECK (reason IN ('LATE', 'MISMATCH', 'DUPLICATE', 'PLAN_EXPIRED', 'HOLD_FAILED', 'MANUAL')),
    status        varchar(16) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'DONE', 'FAILED')),
    -- Admin who ordered it by hand; empty when the system did.
    requested_by  uuid,
    note          text NOT NULL DEFAULT '',
    sent_at       timestamptz,
    created_at    timestamptz NOT NULL DEFAULT app_now(),
    updated_at    timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX refunds_receipt ON refunds (receipt_id);

-- What Lumi holds for each paid session. A session can have several rows: tuition and, later, top-ups.
CREATE TABLE session_funds (
    receipt_id  uuid NOT NULL REFERENCES receipts (id),
    session_id  uuid NOT NULL,
    charge_id   uuid NOT NULL REFERENCES charges (id),
    amount      bigint NOT NULL CHECK (amount > 0),
    status      varchar(16) NOT NULL CHECK (status IN ('HELD', 'REFUNDING', 'REFUNDED')),
    updated_at  timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (receipt_id, session_id)
);
CREATE INDEX session_funds_charge ON session_funds (charge_id);
CREATE INDEX session_funds_session ON session_funds (session_id);

-- Each row moves an amount from one state to another at a business time, so any past balance can be rebuilt by summing.
CREATE TABLE ledger_entries (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    at          timestamptz NOT NULL DEFAULT app_now(),
    from_state  varchar(16) NOT NULL,
    to_state    varchar(16) NOT NULL,
    amount      bigint NOT NULL CHECK (amount > 0),
    receipt_id  uuid NOT NULL REFERENCES receipts (id),
    session_id  uuid,
    refund_id   uuid REFERENCES refunds (id),
    actor_id    uuid,
    reason      varchar(32) NOT NULL DEFAULT '',
    CHECK (from_state <> to_state)
);
CREATE INDEX ledger_entries_receipt ON ledger_entries (receipt_id);

CREATE FUNCTION ledger_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only';
END $$;
-- Row trigger: the demo reset empties the table with TRUNCATE, which it does not see.
CREATE TRIGGER ledger_append_only BEFORE UPDATE OR DELETE ON ledger_entries FOR EACH ROW EXECUTE FUNCTION ledger_is_append_only();

-- Old charges -----------------------------------------------------------------------------------------------------------------
INSERT INTO receipts (provider, provider_txn, charge_id, amount, paid_at, status, review_reason, created_at, updated_at)
SELECT provider, provider_ref, id, paid_amount, paid_at,
       CASE status WHEN 'REFUNDING' THEN 'REFUNDING' WHEN 'REFUNDED' THEN 'REFUNDED' WHEN 'REFUND_FAILED' THEN 'REVIEW' ELSE 'ALLOCATED' END,
       CASE status WHEN 'REFUND_FAILED' THEN 'REFUND_FAILED' END, paid_at, updated_at
FROM charges_legacy
WHERE status IN ('PAID_AWAITING_HOLD', 'HOLD_UNKNOWN', 'HELD', 'REFUNDING', 'REFUNDED', 'REFUND_FAILED');

INSERT INTO session_funds (receipt_id, session_id, charge_id, amount, status, updated_at)
SELECT r.id, i.session_id, i.charge_id, i.amount, 'HELD', r.updated_at
FROM receipts r JOIN charge_items i ON i.charge_id = r.charge_id WHERE r.status = 'ALLOCATED';

-- Same id as the old order: one that already reached the partner is looked up or resent, never paid out twice.
INSERT INTO refunds (id, receipt_id, amount, reason, status, sent_at, created_at, updated_at)
SELECT c.refund_command_id, r.id, r.amount, c.refund_reason,
       CASE c.status WHEN 'REFUNDED' THEN 'DONE' WHEN 'REFUND_FAILED' THEN 'FAILED' ELSE CASE WHEN c.refund_sent_at IS NULL THEN 'PENDING' ELSE 'SENT' END END,
       c.refund_sent_at, c.updated_at, c.updated_at
FROM charges_legacy c JOIN receipts r ON r.charge_id = c.id WHERE c.status IN ('REFUNDING', 'REFUNDED', 'REFUND_FAILED');

INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, session_id, reason)
SELECT r.paid_at, 'EXTERNAL', 'HELD', f.amount, r.id, f.session_id, 'UPGRADE' FROM receipts r JOIN session_funds f ON f.receipt_id = r.id;
INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, refund_id, reason)
SELECT r.paid_at, 'EXTERNAL', 'REFUNDING', r.amount, r.id, f.id, 'UPGRADE' FROM receipts r JOIN refunds f ON f.receipt_id = r.id;
INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, refund_id, reason)
SELECT f.updated_at, 'REFUNDING', CASE f.status WHEN 'DONE' THEN 'REFUNDED' ELSE 'REVIEW' END, f.amount, f.receipt_id, f.id, 'UPGRADE'
FROM refunds f WHERE f.status IN ('DONE', 'FAILED');

-- Money was received but booking was never told, because the partner had not confirmed the hold. Holds are gone, so tell it now;
-- booking refuses if the proposal has run out meanwhile and the money goes back.
WITH waiting AS MATERIALIZED (
    SELECT gen_random_uuid() AS event_id, * FROM charges_legacy WHERE status IN ('PAID_AWAITING_HOLD', 'HOLD_UNKNOWN'))
INSERT INTO outbox (id, topic, event_key, body)
SELECT w.event_id, 'payment.events', w.plan_id::text, jsonb_build_object('eventId', w.event_id, 'type', 'PaymentSucceeded', 'occurredAt', app_now(),
       'payload', jsonb_build_object('chargeId', w.id, 'planId', w.plan_id, 'planVersion', w.plan_version, 'kind', w.kind, 'amount', w.paid_amount,
           'sessionIds', (SELECT jsonb_agg(i.session_id ORDER BY i.start_at) FROM charge_items i WHERE i.charge_id = w.id)))::text
FROM waiting w;

ALTER TABLE charges DROP CONSTRAINT charges_status_check;
ALTER TABLE charges DROP CONSTRAINT charges_refund_state_check;
UPDATE charges SET status = CASE
    WHEN status IN ('PAID_AWAITING_HOLD', 'HOLD_UNKNOWN', 'HELD') THEN 'PAID'
    WHEN refund_reason IN ('PLAN_EXPIRED', 'DUPLICATE', 'HOLD_FAILED') THEN 'VOID'
    ELSE 'EXPIRED' END
WHERE status NOT IN ('PENDING', 'EXPIRED', 'FAILED');
-- VOID: paid, but booking could not confirm the schedule, so the money went back.
ALTER TABLE charges ADD CONSTRAINT charges_status_check CHECK (status IN ('PENDING', 'EXPIRED', 'FAILED', 'PAID', 'VOID'));
ALTER TABLE charges DROP COLUMN provider_ref, DROP COLUMN paid_amount, DROP COLUMN paid_at, DROP COLUMN hold_command_id, DROP COLUMN hold_sent_at,
    DROP COLUMN refund_command_id, DROP COLUMN refund_sent_at, DROP COLUMN refund_reason;
-- webhook_events keeps the old reports; receipts and refunds recognise a repeated webhook from now on.

-- Stop the upgrade if any đồng is missing or double.
DO $$
DECLARE
    paid bigint := (SELECT coalesce(sum(paid_amount), 0) FROM charges_legacy WHERE status NOT IN ('PENDING', 'EXPIRED', 'FAILED'));
    received bigint := (SELECT coalesce(sum(amount), 0) FROM receipts);
    held bigint := (SELECT coalesce(sum(amount), 0) FROM session_funds);
    allocated bigint := (SELECT coalesce(sum(amount), 0) FROM receipts WHERE status = 'ALLOCATED');
    returned bigint := (SELECT coalesce(sum(amount), 0) FROM refunds);
    booked bigint := (SELECT coalesce(sum(amount), 0) FROM ledger_entries WHERE from_state = 'EXTERNAL');
BEGIN
    IF paid <> received OR allocated <> held OR received <> held + returned OR booked <> received THEN
        RAISE EXCEPTION 'Upgrade does not balance: paid %, received %, allocated %, held %, returned %, ledger %', paid, received, allocated, held, returned, booked;
    END IF;
END $$;
