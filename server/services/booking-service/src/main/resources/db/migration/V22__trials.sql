-- A free hour to try a tutor before a paid period. No money, EXP, public review or penalty: it only takes a place in the calendar.

-- Only tutors who said so take trials; no row is no.
CREATE TABLE trial_settings (
    tutor_id   uuid        PRIMARY KEY,
    open       boolean     NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT app_now()
);

-- TRIAL: the hour of an accepted trial, a row here so that the same constraints guard it against every other lesson. It belongs to no
-- period, and everything that is about a period, its money or its EXP reads only rows with one.
ALTER TABLE sessions ALTER COLUMN plan_id DROP NOT NULL;
ALTER TABLE sessions DROP CONSTRAINT sessions_status_check;
ALTER TABLE sessions ADD CONSTRAINT sessions_status_check CHECK (status IN (
    'HELD', 'SCHEDULED', 'IN_PROGRESS', 'CANCEL_REPORTED', 'COMPLETED_PENDING_CONFIRM', 'CONFIRMED', 'DISPUTED',
    'LEARNER_ABSENT_PENDING', 'LEARNER_ABSENT', 'TUTOR_ABSENT_REPORTED', 'FAILED_TUTOR', 'CANCELLED', 'RELEASED',
    'MAKEUP_PENDING', 'LOCKED', 'FORFEITED', 'CHANGE_HELD', 'PARTIAL_REFUND', 'TRIAL'));
ALTER TABLE sessions ADD CONSTRAINT sessions_trial CHECK ((status = 'TRIAL') = (plan_id IS NULL));

-- A place without a period is the one of a trial.
ALTER TABLE study_places ALTER COLUMN plan_id DROP NOT NULL;

-- REQUESTED holds no time. ACCEPTED holds it (session_id) and becomes DONE when the hour is over, whoever came.
CREATE TABLE trials (
    id               uuid        PRIMARY KEY,
    learner_id       uuid        NOT NULL,
    tutor_id         uuid        NOT NULL,
    subject_code     varchar(32) NOT NULL,
    level_code       varchar(32) NOT NULL,
    mode             varchar(16) NOT NULL CHECK (mode IN ('ONLINE', 'OFFLINE')),
    start_at         timestamptz NOT NULL,
    end_at           timestamptz NOT NULL CHECK (end_at > start_at),
    note             text        NOT NULL DEFAULT '',
    status           varchar(16) NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EXPIRED', 'DONE')),
    -- Whether it uses up the one trial of this pair and one of the three in 30 days.
    counts           boolean     NOT NULL DEFAULT true,
    place_id         uuid        REFERENCES study_places (id),
    meet_link        varchar(500),
    session_id       uuid        UNIQUE REFERENCES sessions (id) ON DELETE SET NULL,
    expires_at       timestamptz NOT NULL,
    -- As the profile said it when they asked, like in plans.
    learner_name     text,
    learner_kind     varchar(10),
    student_name     text,
    grade            int,
    goal             text,
    reason           text,
    cancelled_by     uuid,
    -- For the other one of the two only, never public.
    learner_feedback text,
    tutor_feedback   text,
    -- What the learner does next: CONTINUE opens the ordinary booking form, nothing is created by it.
    choice           varchar(8)  CHECK (choice IN ('CONTINUE', 'STOP')),
    reminded_60_at   timestamptz,
    reminded_30_at   timestamptz,
    created_at       timestamptz NOT NULL DEFAULT app_now(),
    updated_at       timestamptz NOT NULL DEFAULT app_now(),
    CHECK (status <> 'ACCEPTED' OR session_id IS NOT NULL)
);
CREATE UNIQUE INDEX trials_once_per_pair_idx ON trials (learner_id, tutor_id) WHERE counts;
CREATE INDEX trials_learner_idx ON trials (learner_id, created_at DESC);
CREATE INDEX trials_tutor_idx ON trials (tutor_id, created_at DESC);
CREATE INDEX trials_open_idx ON trials (expires_at) WHERE status = 'REQUESTED';
