-- A weekly slot change may also change the study mode, and with it the price (spec 2026-12-10, mục 4.4). A higher price is paid first:
-- until then the old sessions stay and the new times are held.

-- mode: empty means the plan's. moves_session: the session a CHANGE_HELD row holds a new time for; the row goes away when the change ends.
ALTER TABLE sessions
    ADD COLUMN mode varchar(16) CHECK (mode IN ('ONLINE', 'OFFLINE')),
    ADD COLUMN moves_session uuid REFERENCES sessions (id);
ALTER TABLE sessions DROP CONSTRAINT sessions_status_check;
ALTER TABLE sessions ADD CONSTRAINT sessions_status_check CHECK (status IN (
    'HELD', 'SCHEDULED', 'IN_PROGRESS', 'CANCEL_REPORTED', 'COMPLETED_PENDING_CONFIRM', 'CONFIRMED', 'DISPUTED',
    'LEARNER_ABSENT_PENDING', 'LEARNER_ABSENT', 'TUTOR_ABSENT_REPORTED', 'FAILED_TUTOR', 'CANCELLED', 'RELEASED',
    'MAKEUP_PENDING', 'LOCKED', 'FORFEITED', 'CHANGE_HELD'));
ALTER TABLE sessions ADD CONSTRAINT sessions_change_held CHECK ((status = 'CHANGE_HELD') = (moves_session IS NOT NULL));

-- The same guards against double booking; only a session and its own held new time may overlap (14:00 moved to 15:00).
ALTER TABLE sessions DROP CONSTRAINT sessions_tutor_no_overlap, DROP CONSTRAINT sessions_learner_no_overlap;
ALTER TABLE sessions
    ADD CONSTRAINT sessions_tutor_no_overlap EXCLUDE USING gist
        (tutor_id WITH =, (coalesce(moves_session, id)) WITH <>, tstzrange(start_at, block_until) WITH &&) WHERE (status NOT IN ('CANCELLED', 'RELEASED')),
    ADD CONSTRAINT sessions_learner_no_overlap EXCLUDE USING gist
        (learner_id WITH =, (coalesce(moves_session, id)) WITH <>, tstzrange(start_at, end_at) WITH &&) WHERE (status NOT IN ('CANCELLED', 'RELEASED'));

ALTER TABLE slot_changes
    ADD COLUMN to_mode varchar(16) CHECK (to_mode IN ('ONLINE', 'OFFLINE')),
    -- What the learner pays more (above 0) or gets back (below 0) for all sessions together, as both parties agreed to it.
    ADD COLUMN amount bigint NOT NULL DEFAULT 0,
    -- The invoice that paid it.
    ADD COLUMN charge_id uuid;
ALTER TABLE slot_changes DROP CONSTRAINT slot_changes_status_check;
-- AWAITING_PAYMENT: both agreed, the learner has to pay amount before expires_at.
ALTER TABLE slot_changes ADD CONSTRAINT slot_changes_status_check
    CHECK (status IN ('PENDING', 'AWAITING_PAYMENT', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'CANCELLED'));
DROP INDEX slot_changes_one_pending_idx;
CREATE UNIQUE INDEX slot_changes_one_pending_idx ON slot_changes (plan_id) WHERE status IN ('PENDING', 'AWAITING_PAYMENT');

-- The sessions of a change of mode, as both parties agreed to them.
CREATE TABLE slot_change_items (
    change_id   uuid        NOT NULL REFERENCES slot_changes (id),
    session_id  uuid        NOT NULL REFERENCES sessions (id),
    old_start   timestamptz NOT NULL,
    new_start   timestamptz NOT NULL,
    amount      bigint      NOT NULL,
    PRIMARY KEY (change_id, session_id)
);
