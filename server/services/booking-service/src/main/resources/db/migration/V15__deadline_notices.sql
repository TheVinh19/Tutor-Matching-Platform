-- P04, P11, P14: the 24 hours of the learner and the 72 hours of the tutor count from the moment their notice is on the web and the mail
-- server took its email. Until then the deadline is NULL: nobody can miss it, and both parties can still act.
ALTER TABLE cases ALTER COLUMN evidence_deadline DROP NOT NULL;

-- The notice each deadline waits for. subject_id: the session (CONFIRM, ABSENT) or the case (EVIDENCE). One counts at a time; asking again,
-- or the person acting before the deadline, closes the earlier one.
CREATE TABLE deadline_notices (
    notice_id    uuid        PRIMARY KEY,
    purpose      varchar(8)  NOT NULL CHECK (purpose IN ('CONFIRM', 'ABSENT', 'EVIDENCE')),
    subject_id   uuid        NOT NULL,
    session_id   uuid        NOT NULL REFERENCES sessions (id),
    recipient_id uuid        NOT NULL,
    status       varchar(9)  NOT NULL DEFAULT 'WAITING' CHECK (status IN ('WAITING', 'DELIVERED', 'FAILED', 'RETURNED', 'CLOSED')),
    status_at    timestamptz NOT NULL DEFAULT app_now(),
    -- Why it failed or came back, and the admin who saw it come back.
    reason       text,
    actor_id     uuid,
    created_at   timestamptz NOT NULL DEFAULT app_now()
);
CREATE UNIQUE INDEX deadline_notices_current_idx ON deadline_notices (subject_id, purpose) WHERE status <> 'CLOSED';
CREATE INDEX deadline_notices_session_idx ON deadline_notices (session_id);

-- Sessions the system must not accept by itself, waiting for an admin. While one is open the money of the session is locked.
-- NO_REPORT, ODD_TIME, NO_CONTACT_LOG: something the rule asks for is missing at the deadline. NOTICE_FAILED: the learner was never told.
-- EMAIL_RETURNED (CAN_XAC_MINH_LAI in P04): the email came back, before or after the session was accepted by itself.
CREATE TABLE session_checks (
    id         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id uuid        NOT NULL REFERENCES sessions (id),
    reason     varchar(16) NOT NULL CHECK (reason IN ('NO_REPORT', 'ODD_TIME', 'NO_CONTACT_LOG', 'NOTICE_FAILED', 'EMAIL_RETURNED')),
    opened_at  timestamptz NOT NULL DEFAULT app_now(),
    closed_at  timestamptz,
    -- ACCEPTED, CASE: what the admin decided. LEARNER: the learner answered. SETTLED: what was missing came.
    result     varchar(8)  CHECK (result IN ('ACCEPTED', 'CASE', 'LEARNER', 'SETTLED')),
    closed_by  uuid,
    note       text,
    CHECK ((closed_at IS NULL) = (result IS NULL))
);
CREATE UNIQUE INDEX session_checks_open_idx ON session_checks (session_id, reason) WHERE closed_at IS NULL;
CREATE INDEX session_checks_session_idx ON session_checks (session_id);

-- P11: how and when the tutor tried to reach a learner who did not come. NULL: not said, so the absence is never confirmed by itself.
-- UNKNOWN: reported before this was asked for.
ALTER TABLE session_incidents ADD COLUMN contact_channel varchar(8) CHECK (contact_channel IN ('PHONE', 'MESSAGE', 'EMAIL', 'OTHER', 'UNKNOWN'));
ALTER TABLE session_incidents ADD COLUMN contacted_at timestamptz;
UPDATE session_incidents SET contact_channel = 'UNKNOWN' WHERE kind = 'LEARNER_ABSENT';

ALTER TABLE case_events DROP CONSTRAINT case_events_action_check;
ALTER TABLE case_events ADD CONSTRAINT case_events_action_check
    CHECK (action IN ('OPENED', 'DECIDED', 'APPEALED', 'PROPOSED', 'TICKET', 'NOTICE_RETURNED', 'NOTICE_REVIEWED'));
ALTER TABLE case_events ALTER COLUMN action TYPE varchar(24);

-- Deadlines still running were counted from the click. They are asked for again (HoldJobs.askAgain) and start over; those already past stay.
UPDATE sessions SET confirm_deadline = NULL WHERE status = 'COMPLETED_PENDING_CONFIRM' AND confirm_deadline > app_now();
UPDATE sessions SET absent_deadline = NULL WHERE status = 'LEARNER_ABSENT_PENDING' AND absent_deadline > app_now();
UPDATE cases SET evidence_deadline = NULL WHERE status = 'OPEN' AND evidence_deadline > app_now();
