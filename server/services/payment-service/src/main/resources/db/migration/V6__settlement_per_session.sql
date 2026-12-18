-- Money follows the outcome of each session (spec 2026-12-10, mục 4.2): locked, earned by the tutor, or sent back on its own.

-- The last outcome booking reported for a session, or for the penalty of one cancellation or absence. Older versions are ignored.
CREATE TABLE outcomes (
    subject_id    uuid PRIMARY KEY,
    version       int NOT NULL,
    subject       varchar(16) NOT NULL CHECK (subject IN ('SESSION', 'PENALTY')),
    session_id    uuid NOT NULL,
    plan_id       uuid NOT NULL,
    learner_id    uuid NOT NULL,
    tutor_id      uuid NOT NULL,
    outcome       varchar(24) NOT NULL,
    at            timestamptz NOT NULL,
    service_date  date NOT NULL,
    deadline      timestamptz,
    case_id       uuid
);

ALTER TABLE session_funds
    ADD COLUMN kind varchar(16) NOT NULL DEFAULT 'SESSION' CHECK (kind IN ('SESSION', 'TOP_UP', 'PENALTY')),
    -- Whose outcome decides about this money: the session, or the penalty.
    ADD COLUMN subject_id uuid,
    ADD COLUMN tutor_id uuid,
    ADD COLUMN fee_percent int CHECK (fee_percent BETWEEN 0 AND 100),
    -- Month the money is settled in, and the moment the 72 hours of P11 start. Never merged.
    ADD COLUMN service_date date,
    ADD COLUMN eligible_at timestamptz;
UPDATE session_funds f SET subject_id = f.session_id, tutor_id = c.tutor_id, fee_percent = c.fee_percent FROM charges c WHERE c.id = f.charge_id;
ALTER TABLE session_funds
    ALTER COLUMN kind DROP DEFAULT,
    ALTER COLUMN subject_id SET NOT NULL,
    ALTER COLUMN tutor_id SET NOT NULL,
    ALTER COLUMN fee_percent SET NOT NULL,
    DROP CONSTRAINT session_funds_status_check,
    -- REVIEW: the partner refused to refund this session, an admin has to look.
    ADD CONSTRAINT session_funds_status_check CHECK (status IN ('HELD', 'LOCKED', 'ELIGIBLE', 'REFUNDING', 'REFUNDED', 'REVIEW')),
    ADD CONSTRAINT session_funds_eligible_check CHECK (status <> 'ELIGIBLE' OR service_date IS NOT NULL AND eligible_at IS NOT NULL);
CREATE INDEX session_funds_subject ON session_funds (subject_id);
CREATE INDEX session_funds_tutor ON session_funds (tutor_id);

-- session_id: the order sends back only that session's part of the transaction; empty for the whole transaction.
ALTER TABLE refunds ADD COLUMN session_id uuid;
ALTER TABLE refunds DROP CONSTRAINT refunds_reason_check;
ALTER TABLE refunds ADD CONSTRAINT refunds_reason_check
    CHECK (reason IN ('LATE', 'MISMATCH', 'DUPLICATE', 'PLAN_EXPIRED', 'HOLD_FAILED', 'MANUAL', 'SESSION', 'PENALTY'));

-- A penalty invoice keeps the penalty's id in plan_version: one open request and one payment per penalty, like per proposal.
ALTER TABLE charges DROP CONSTRAINT charges_kind_check;
ALTER TABLE charges ADD CONSTRAINT charges_kind_check CHECK (kind IN ('PLAN', 'RENEWAL', 'TOP_UP', 'PENALTY'));

-- Platform fee on new invoices: the last row. Rows are only added, so they are also the history.
CREATE TABLE fee_settings (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    percent     int NOT NULL CHECK (percent BETWEEN 0 AND 100),
    old_percent int,
    changed_by  uuid,
    changed_at  timestamptz NOT NULL DEFAULT app_now()
);
INSERT INTO fee_settings (percent) VALUES (15);

-- Money an admin settles with the tutor by hand. TO_TUTOR: the tutor won an appeal after the learner got the money back.
CREATE TABLE recoveries (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    receipt_id  uuid NOT NULL,
    session_id  uuid NOT NULL,
    tutor_id    uuid NOT NULL,
    direction   varchar(16) NOT NULL CHECK (direction IN ('TO_TUTOR')),
    amount      bigint NOT NULL CHECK (amount > 0),
    status      varchar(16) NOT NULL DEFAULT 'DUE' CHECK (status IN ('DUE')),
    created_at  timestamptz NOT NULL DEFAULT app_now(),
    updated_at  timestamptz NOT NULL DEFAULT app_now(),
    FOREIGN KEY (receipt_id, session_id) REFERENCES session_funds (receipt_id, session_id),
    UNIQUE (receipt_id, session_id, direction)
);
