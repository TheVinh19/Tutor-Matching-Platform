-- TASK 6.6 / spec 2026-12-10 mục 4.2: makeup sessions, penalties, and the money result of every session for payment-service.
-- MAKEUP_PENDING: the learner called off in time (or paid the penalty) and has to pick a new time. LOCKED: the learner has to choose
-- between the penalty and losing the session. FORFEITED: lost by the learner, paid to the tutor like an absence.
ALTER TABLE sessions DROP CONSTRAINT sessions_status_check;
ALTER TABLE sessions ADD CONSTRAINT sessions_status_check CHECK (status IN (
    'HELD', 'SCHEDULED', 'IN_PROGRESS', 'CANCEL_REPORTED', 'COMPLETED_PENDING_CONFIRM', 'CONFIRMED', 'DISPUTED',
    'LEARNER_ABSENT_PENDING', 'LEARNER_ABSENT', 'TUTOR_ABSENT_REPORTED', 'FAILED_TUTOR', 'CANCELLED', 'RELEASED',
    'MAKEUP_PENDING', 'LOCKED', 'FORFEITED'));

-- One row per cancellation or absence. The penalty and the case refer to it; rescheduling clears the fields on the session, not this.
CREATE TABLE session_incidents (
    id                uuid        PRIMARY KEY,
    session_id        uuid        NOT NULL REFERENCES sessions (id),
    plan_id           uuid        NOT NULL REFERENCES plans (id),
    learner_id        uuid        NOT NULL,
    tutor_id          uuid        NOT NULL,
    -- EARLY: 12 hours before or more, at most twice per session. LATE: less than 12 hours. REPEAT: from the third time on.
    kind              varchar(16) NOT NULL CHECK (kind IN ('LEARNER_EARLY', 'LEARNER_LATE', 'LEARNER_REPEAT', 'LEARNER_ABSENT', 'TUTOR_CANCEL')),
    reason            text        NOT NULL,
    slot_start        timestamptz NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT app_now(),
    penalty           varchar(16) NOT NULL DEFAULT 'NONE' CHECK (penalty IN ('NONE', 'DUE', 'PAID', 'FORFEITED', 'WAIVED')),
    penalty_deadline  timestamptz,
    pick_deadline     timestamptz NOT NULL,
    makeup_until      date        NOT NULL,
    offered_at        timestamptz,
    declined_at       timestamptz,
    -- Deadlines stand still while a case about the session is undecided.
    paused_at         timestamptz,
    result            varchar(16) CHECK (result IN ('RESCHEDULED', 'FORFEITED', 'CANCELLED', 'WITHDRAWN')),
    closed_at         timestamptz
);
CREATE UNIQUE INDEX session_incidents_open_idx ON session_incidents (session_id) WHERE result IS NULL;
CREATE INDEX session_incidents_session_idx ON session_incidents (session_id, created_at);
CREATE INDEX session_incidents_learner_idx ON session_incidents (learner_id, created_at);

-- Reminders still to send for the open incident; each goes out once.
CREATE TABLE incident_reminders (
    incident_id uuid        NOT NULL REFERENCES session_incidents (id),
    kind        varchar(8)  NOT NULL CHECK (kind IN ('PENALTY', 'PICK')),
    due_at      timestamptz NOT NULL,
    sent_at     timestamptz,
    PRIMARY KEY (incident_id, kind, due_at)
);
CREATE INDEX incident_reminders_due_idx ON incident_reminders (due_at) WHERE sent_at IS NULL;

-- What payment-service has to do with the money of a session or of a penalty, every version with its business time. Sent as
-- SessionOutcome / PenaltyOutcome and read again by payment before it closes a month or pays, so a late event changes nothing.
CREATE TABLE money_outcomes (
    subject_id   uuid        NOT NULL,
    version      int         NOT NULL,
    subject      varchar(8)  NOT NULL CHECK (subject IN ('SESSION', 'PENALTY')),
    session_id   uuid        NOT NULL REFERENCES sessions (id),
    outcome      varchar(24) NOT NULL,
    at           timestamptz NOT NULL,
    service_date date        NOT NULL,
    deadline     timestamptz,
    case_id      uuid,
    PRIMARY KEY (subject_id, version)
);
CREATE INDEX money_outcomes_session_idx ON money_outcomes (session_id);

-- A session can have several cases over its life (absence, then the makeup lesson), one undecided at a time.
ALTER TABLE cases DROP CONSTRAINT cases_session_id_key;
CREATE UNIQUE INDEX cases_one_undecided_idx ON cases (session_id) WHERE status <> 'DECIDED';
CREATE INDEX cases_session_idx ON cases (session_id, created_at DESC);
ALTER TABLE cases DROP CONSTRAINT cases_kind_check;
ALTER TABLE cases ADD CONSTRAINT cases_kind_check CHECK (kind IN ('DISPUTE', 'TUTOR_ABSENT', 'MAKEUP'));
ALTER TABLE cases ADD COLUMN opened_by     uuid;
-- The session's state before the complaint: what it goes back to when the complaint is wrong.
ALTER TABLE cases ADD COLUMN before_status varchar(32);
ALTER TABLE cases ADD COLUMN incident_id   uuid REFERENCES session_incidents (id);
UPDATE cases SET opened_by = learner_id, before_status = CASE
    WHEN kind = 'TUTOR_ABSENT' THEN 'SCHEDULED'
    WHEN EXISTS (SELECT 1 FROM sessions s WHERE s.id = cases.session_id AND s.absent_note IS NOT NULL) THEN 'LEARNER_ABSENT_PENDING'
    ELSE 'COMPLETED_PENDING_CONFIRM' END;
ALTER TABLE cases ALTER COLUMN opened_by SET NOT NULL;
ALTER TABLE cases ALTER COLUMN before_status SET NOT NULL;

-- A support ticket is turned into a complaint once.
CREATE TABLE case_tickets (
    ticket_id uuid PRIMARY KEY,
    case_id   uuid NOT NULL REFERENCES cases (id)
);
ALTER TABLE case_events DROP CONSTRAINT case_events_action_check;
ALTER TABLE case_events ADD CONSTRAINT case_events_action_check CHECK (action IN ('OPENED', 'DECIDED', 'APPEALED', 'PROPOSED', 'TICKET'));

-- A no-show is proposed by the system when the absence stands; staff proposals name who wrote them.
ALTER TABLE strike_proposals ALTER COLUMN proposed_by DROP NOT NULL;

-- Running reports and the history that was still on the sessions.
INSERT INTO session_incidents (id, session_id, plan_id, learner_id, tutor_id, kind, reason, slot_start, created_at, penalty_deadline, pick_deadline,
                               makeup_until, offered_at, paused_at, result, closed_at)
SELECT gen_random_uuid(), s.id, s.plan_id, s.learner_id, s.tutor_id,
       CASE WHEN s.cancelled_by IS NULL THEN 'LEARNER_ABSENT'
            WHEN s.cancelled_by = s.tutor_id THEN 'TUTOR_CANCEL'
            WHEN s.start_at - s.cancelled_at >= interval '12 hours' THEN 'LEARNER_EARLY' ELSE 'LEARNER_LATE' END,
       coalesce(s.cancel_reason, s.absent_note, ''), s.start_at, coalesce(s.cancelled_at, s.absent_deadline - interval '24 hours', s.start_at),
       CASE WHEN s.cancelled_by IS NULL THEN coalesce(s.absent_deadline, s.start_at) + interval '6 days' END,
       CASE WHEN s.cancelled_by = s.tutor_id THEN coalesce(s.cancel_deadline, s.start_at)
            ELSE greatest((p.end_date + time '20:00') AT TIME ZONE 'Asia/Ho_Chi_Minh', app_now() + interval '7 days') END,
       greatest(p.end_date, (app_now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + 14),
       CASE WHEN s.offer_from IS NOT NULL THEN s.updated_at END,
       CASE WHEN s.status = 'DISPUTED' THEN s.updated_at END,
       CASE WHEN s.status IN ('CANCELLED') THEN 'CANCELLED' WHEN s.status = 'LEARNER_ABSENT' THEN 'FORFEITED'
            WHEN s.status IN ('CANCEL_REPORTED', 'LEARNER_ABSENT_PENDING', 'DISPUTED') THEN NULL ELSE 'WITHDRAWN' END,
       CASE WHEN s.status NOT IN ('CANCEL_REPORTED', 'LEARNER_ABSENT_PENDING', 'DISPUTED') THEN s.updated_at END
FROM sessions s JOIN plans p ON p.id = s.plan_id
WHERE p.end_date IS NOT NULL AND (s.cancelled_by IN (s.learner_id, s.tutor_id) OR s.absent_note IS NOT NULL AND s.started_at IS NOT NULL);
-- The learner's reports no longer run out after 24 hours.
UPDATE sessions SET status = 'MAKEUP_PENDING', cancel_deadline = NULL, updated_at = app_now()
WHERE status = 'CANCEL_REPORTED' AND cancelled_by = learner_id;
UPDATE cases c SET incident_id = i.id FROM session_incidents i WHERE i.session_id = c.session_id AND i.kind = 'LEARNER_ABSENT';

-- What the learner paid for this session, shown in notices and before a penalty; payment-service decides the amounts it charges.
-- NULL for periods paid before this column.
ALTER TABLE sessions ADD COLUMN price bigint CHECK (price > 0);
