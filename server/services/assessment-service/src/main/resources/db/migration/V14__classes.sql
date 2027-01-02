-- Coursework (phase 5): a copy of the classes booking owns, read again whenever the topic booking.classes says that one changed.
-- A class is a period with its renewals; course_id is the first period. Only agreed periods are here. GONE: booking does not know it any more.
CREATE TABLE class_plans (
    plan_id          uuid        PRIMARY KEY,
    course_id        uuid        NOT NULL,
    learner_id       uuid        NOT NULL,
    tutor_id         uuid        NOT NULL,
    subject_code     varchar(32) NOT NULL,
    level_code       varchar(32) NOT NULL,
    status           varchar(32) NOT NULL,
    start_date       date,
    end_date         date,
    closed_at        timestamptz,
    seen_at          timestamptz NOT NULL DEFAULT app_now(),
    files_expired_at timestamptz -- the files of the class were let go (retention)
);
CREATE INDEX class_plans_course_idx ON class_plans (course_id);
CREATE INDEX class_plans_tutor_idx ON class_plans (tutor_id);
CREATE INDEX class_plans_learner_idx ON class_plans (learner_id);

-- taught: the tutor reported this lesson at its present time.
CREATE TABLE class_sessions (
    session_id uuid        PRIMARY KEY,
    plan_id    uuid        NOT NULL REFERENCES class_plans (plan_id) ON DELETE CASCADE,
    start_at   timestamptz NOT NULL,
    end_at     timestamptz NOT NULL,
    status     varchar(32) NOT NULL,
    taught     boolean     NOT NULL
);
CREATE INDEX class_sessions_plan_idx ON class_sessions (plan_id, start_at);

-- booking.classes already applied (common-core ProcessedEvents).
CREATE TABLE processed_events (
    event_id     uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
