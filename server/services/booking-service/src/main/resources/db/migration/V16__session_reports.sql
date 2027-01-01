-- P04, P07, P08: what the tutor reports about a taught session, minutes promised for a later session, and a partial refund for a short one.

-- Every version stays. minutes: the length the two people had, next to the planned 120 and next to the server's own start and end times.
CREATE TABLE session_reports (
    session_id   uuid        NOT NULL REFERENCES sessions (id),
    version      int         NOT NULL,
    content      text        NOT NULL,
    actual_start timestamptz NOT NULL,
    actual_end   timestamptz NOT NULL CHECK (actual_end > actual_start),
    minutes      int         NOT NULL GENERATED ALWAYS AS (floor(extract(epoch FROM actual_end - actual_start) / 60)::int) STORED,
    -- Why it was shorter, or what the two agreed about the length.
    length_note  text,
    -- Why these times differ from when the buttons were pressed.
    time_note    text,
    -- Empty for the first version only.
    edit_reason  text,
    author_id    uuid        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (session_id, version),
    CHECK ((version = 1) = (edit_reason IS NULL))
);

-- Minutes missing from one session, to be taught on top of a later one: no session, fee or EXP of its own.
-- PROPOSED by the tutor, AGREED or DECLINED by the learner, DONE when the learner confirms done_minutes of it. WITHDRAWN: replaced by
-- another promise. REFUNDED: a decided case gave money back for these minutes instead.
CREATE TABLE minute_promises (
    id           uuid        PRIMARY KEY,
    from_session uuid        NOT NULL REFERENCES sessions (id),
    to_session   uuid        NOT NULL REFERENCES sessions (id),
    minutes      int         NOT NULL CHECK (minutes BETWEEN 1 AND 119),
    note         text        NOT NULL DEFAULT '',
    status       varchar(16) NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED', 'AGREED', 'DECLINED', 'WITHDRAWN', 'DONE', 'REFUNDED')),
    proposed_at  timestamptz NOT NULL DEFAULT app_now(),
    answered_at  timestamptz,
    answer_note  text,
    done_minutes int,
    done_at      timestamptz,
    CHECK (from_session <> to_session),
    CHECK ((status = 'DONE') = (done_minutes IS NOT NULL)),
    CHECK (done_minutes BETWEEN 1 AND minutes)
);
CREATE UNIQUE INDEX minute_promises_open_idx ON minute_promises (from_session) WHERE status IN ('PROPOSED', 'AGREED');
CREATE INDEX minute_promises_to_idx ON minute_promises (to_session);

-- Sessions that ended before reports existed are accepted as they were.
ALTER TABLE sessions ADD COLUMN report_required boolean NOT NULL DEFAULT true;
UPDATE sessions SET report_required = false WHERE completed_at IS NOT NULL;

-- PARTIAL_REFUND: taught, but a case found refund_minutes missing by the tutor's fault and never made up.
ALTER TABLE sessions ADD COLUMN refund_minutes int CHECK (refund_minutes BETWEEN 1 AND 119);
ALTER TABLE sessions DROP CONSTRAINT sessions_status_check;
ALTER TABLE sessions ADD CONSTRAINT sessions_status_check CHECK (status IN (
    'HELD', 'SCHEDULED', 'IN_PROGRESS', 'CANCEL_REPORTED', 'COMPLETED_PENDING_CONFIRM', 'CONFIRMED', 'DISPUTED',
    'LEARNER_ABSENT_PENDING', 'LEARNER_ABSENT', 'TUTOR_ABSENT_REPORTED', 'FAILED_TUTOR', 'CANCELLED', 'RELEASED',
    'MAKEUP_PENDING', 'LOCKED', 'FORFEITED', 'CHANGE_HELD', 'PARTIAL_REFUND'));
ALTER TABLE sessions ADD CONSTRAINT sessions_refund_minutes CHECK (status <> 'PARTIAL_REFUND' OR refund_minutes IS NOT NULL);
ALTER TABLE money_outcomes ADD COLUMN minutes int;

-- SHORT: the learner asks for the missing minutes. TUTOR_SHORT: they were missing, never made up, and are refunded.
ALTER TABLE cases DROP CONSTRAINT cases_kind_check;
ALTER TABLE cases ADD CONSTRAINT cases_kind_check CHECK (kind IN ('DISPUTE', 'TUTOR_ABSENT', 'MAKEUP', 'PLACE', 'SHORT'));
ALTER TABLE cases DROP CONSTRAINT cases_outcome_check;
ALTER TABLE cases ADD CONSTRAINT cases_outcome_check CHECK (outcome IN ('TUTOR_FAULT', 'LEARNER_WRONG', 'NO_FAULT', 'TUTOR_SHORT'));
ALTER TABLE cases DROP CONSTRAINT cases_proposed_outcome_check;
ALTER TABLE cases ADD CONSTRAINT cases_proposed_outcome_check CHECK (proposed_outcome IN ('TUTOR_FAULT', 'LEARNER_WRONG', 'NO_FAULT', 'TUTOR_SHORT'));
