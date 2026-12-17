-- Monthly closing and payouts (spec 2026-12-10, mục 4.3): closed at 23:59 on the 8th, paid on the 10th, Vietnamese time.

-- Where a tutor is paid: only accounts the partner verified are kept. Views show the last four digits.
CREATE TABLE tutor_payout_accounts (
    tutor_id    uuid PRIMARY KEY,
    bank_code   varchar(16) NOT NULL,
    account_no  varchar(19) NOT NULL,
    holder      varchar(100) NOT NULL,
    updated_at  timestamptz NOT NULL DEFAULT app_now()
);

-- One closing per month, however late it runs. month: the month of the 8th and the 10th, not the month taught in.
CREATE TABLE payout_batches (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    month       date NOT NULL UNIQUE CHECK (extract(day FROM month) = 1),
    cutoff      timestamptz NOT NULL,
    pay_at      timestamptz NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT app_now(),
    -- When the payout orders were made; empty until payday.
    paid_at     timestamptz
);

-- id is the command id at the partner: the same however often it is sent. A refused order is followed by a new row.
CREATE TABLE payouts (
    id            uuid PRIMARY KEY,
    batch_id      uuid NOT NULL REFERENCES payout_batches (id),
    tutor_id      uuid NOT NULL,
    amount        bigint NOT NULL CHECK (amount > 0),
    bank_code     varchar(16) NOT NULL,
    account_no    varchar(19) NOT NULL,
    holder        varchar(100) NOT NULL,
    status        varchar(16) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'DONE', 'FAILED')),
    reference     varchar(64),
    -- Admin who tried again; empty when the system did it on payday.
    requested_by  uuid,
    sent_at       timestamptz,
    created_at    timestamptz NOT NULL DEFAULT app_now(),
    updated_at    timestamptz NOT NULL DEFAULT app_now()
);
CREATE UNIQUE INDEX payouts_one_live ON payouts (batch_id, tutor_id) WHERE status <> 'FAILED';
CREATE INDEX payouts_tutor ON payouts (tutor_id);

-- The closed list. Sessions and amounts never change after the closing; only what payday did with a line is written here.
CREATE TABLE payout_lines (
    batch_id      uuid NOT NULL REFERENCES payout_batches (id),
    receipt_id    uuid NOT NULL,
    session_id    uuid NOT NULL,
    tutor_id      uuid NOT NULL,
    kind          varchar(16) NOT NULL,
    amount        bigint NOT NULL,
    fee_percent   int NOT NULL,
    tutor_amount  bigint NOT NULL,
    service_date  date NOT NULL,
    eligible_at   timestamptz NOT NULL,
    -- PAYOUT: in the order payout_id. FEE_ONLY: the tutor's part is 0đ. The others were left out on payday.
    result        varchar(16) CHECK (result IN ('PAYOUT', 'FEE_ONLY', 'LOCKED', 'CHANGED', 'NO_ACCOUNT')),
    payout_id     uuid REFERENCES payouts (id),
    PRIMARY KEY (batch_id, receipt_id, session_id),
    FOREIGN KEY (receipt_id, session_id) REFERENCES session_funds (receipt_id, session_id),
    CHECK ((payout_id IS NOT NULL) = (result IS NOT DISTINCT FROM 'PAYOUT'))
);
CREATE INDEX payout_lines_payout ON payout_lines (payout_id);

ALTER TABLE session_funds
    ADD COLUMN payout_id uuid REFERENCES payouts (id),
    -- The learner got the money back after the tutor had been paid; the row stays PAID_OUT.
    ADD COLUMN returned_at timestamptz,
    DROP CONSTRAINT session_funds_status_check,
    ADD CONSTRAINT session_funds_status_check
        CHECK (status IN ('HELD', 'LOCKED', 'ELIGIBLE', 'PAYING', 'PAID_OUT', 'REFUNDING', 'REFUNDED', 'REVIEW'));
CREATE INDEX session_funds_payout ON session_funds (payout_id);
ALTER TABLE ledger_entries ADD COLUMN payout_id uuid REFERENCES payouts (id);

-- FROM_TUTOR: paid out, then refunded to the learner. recovered: how much came back so far.
ALTER TABLE recoveries
    ADD COLUMN recovered bigint NOT NULL DEFAULT 0 CHECK (recovered BETWEEN 0 AND amount),
    -- The tutor won an appeal after the refund: nothing more should be taken from them.
    ADD COLUMN appeal_won boolean NOT NULL DEFAULT false,
    DROP CONSTRAINT recoveries_direction_check,
    DROP CONSTRAINT recoveries_status_check,
    ADD CONSTRAINT recoveries_direction_check CHECK (direction IN ('TO_TUTOR', 'FROM_TUTOR')),
    ADD CONSTRAINT recoveries_status_check CHECK (status IN ('DUE', 'RECOVERED', 'HARD_TO_RECOVER', 'SETTLED'));
-- What admins recorded, one row per step.
CREATE TABLE recovery_entries (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    recovery_id  uuid NOT NULL REFERENCES recoveries (id),
    kind         varchar(16) NOT NULL CHECK (kind IN ('RECOVERED', 'HARD_TO_RECOVER', 'SETTLED')),
    amount       bigint NOT NULL CHECK (amount > 0),
    note         text NOT NULL,
    admin_id     uuid NOT NULL,
    at           timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX recovery_entries_recovery ON recovery_entries (recovery_id);
