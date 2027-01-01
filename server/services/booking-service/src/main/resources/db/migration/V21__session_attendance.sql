-- Who said they are ready or present for a lesson, by the server's clock. Only information: nothing is paid, refunded or penalised by it.

-- READY: "I will be there". PRESENT: in the call or at the place, in the words of the one who pressed it. slot_start: when the lesson was
-- planned at that moment, so a lesson moved to another time starts without any. The first press stays; the key makes the next ones nothing.
CREATE TABLE session_attendance (
    session_id   uuid        NOT NULL REFERENCES sessions (id) ON DELETE CASCADE,
    party        varchar(8)  NOT NULL CHECK (party IN ('LEARNER', 'TUTOR')),
    kind         varchar(8)  NOT NULL CHECK (kind IN ('READY', 'PRESENT')),
    slot_start   timestamptz NOT NULL,
    at           timestamptz NOT NULL DEFAULT app_now(),
    actor_id     uuid        NOT NULL,
    -- The student, when a parent holds the account (as the plan knew them). Empty: the holder studies, or the plan does not know.
    on_behalf_of text,
    PRIMARY KEY (session_id, party, kind, slot_start)
);

-- How one side tried to reach the other around a lesson. Not proof by itself: an absence report still says it in its own fields.
CREATE TABLE session_contacts (
    id         uuid         PRIMARY KEY,
    session_id uuid         NOT NULL REFERENCES sessions (id) ON DELETE CASCADE,
    party      varchar(8)   NOT NULL CHECK (party IN ('LEARNER', 'TUTOR')),
    slot_start timestamptz  NOT NULL,
    channel    varchar(8)   NOT NULL CHECK (channel IN ('PHONE', 'MESSAGE', 'EMAIL', 'OTHER')),
    note       varchar(500) NOT NULL DEFAULT '',
    at         timestamptz  NOT NULL DEFAULT app_now()
);
CREATE INDEX session_contacts_session_idx ON session_contacts (session_id, at);

-- The start of the lesson the tutor was reminded about, to press "start" or to press "end". Another time of the lesson is reminded again.
ALTER TABLE sessions ADD COLUMN start_nudged_for timestamptz, ADD COLUMN end_nudged_for timestamptz;
-- Lessons that were over before this existed are not reminded of.
UPDATE sessions SET start_nudged_for = start_at, end_nudged_for = start_at WHERE end_at < app_now();

-- Time lost in the middle of a lesson (the line dropped, a pause). Reports from before have none, so their minutes stay.
ALTER TABLE session_reports ADD COLUMN break_minutes int NOT NULL DEFAULT 0 CHECK (break_minutes BETWEEN 0 AND 240);
ALTER TABLE session_reports ALTER COLUMN minutes SET EXPRESSION AS (floor(extract(epoch FROM actual_end - actual_start) / 60)::int - break_minutes);
ALTER TABLE session_reports ADD CONSTRAINT session_reports_minutes_check CHECK (minutes >= 1) NOT VALID;
