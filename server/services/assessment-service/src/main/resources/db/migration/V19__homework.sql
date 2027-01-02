-- Homework given to one period of a class (phase 5.4). A template of the library is copied into it; neither changes the other afterwards.
-- version: the newest homework_versions.no. next_at: the next moment something happens on its own (opening, reminders, solution).
-- due_session_id: the one lesson the deadline follows (NEXT_SESSION). due_waiting: that lesson has no time at present.
-- due_set_at: when the present deadline was told; reminders before it make no sense.
CREATE TABLE homework (
    id                   uuid         PRIMARY KEY,
    batch_id             uuid         NOT NULL, -- made by the browser: the same click sent twice gives it once
    plan_id              uuid         NOT NULL REFERENCES class_plans (plan_id),
    course_id            uuid         NOT NULL,
    session_id           uuid         REFERENCES class_sessions (session_id),
    tutor_id             uuid         NOT NULL,
    learner_id           uuid         NOT NULL,
    source_item_id       uuid         REFERENCES library_items (id),
    title                varchar(160) NOT NULL CHECK (btrim(title) <> ''),
    version              int          NOT NULL DEFAULT 1,
    grading              varchar(16)  NOT NULL CHECK (grading IN ('OVERALL', 'PER_QUESTION', 'COMMENT')),
    max_points           numeric(5,2) CHECK (max_points BETWEEN 1 AND 100),
    answer_mode          varchar(8)   NOT NULL CHECK (answer_mode IN ('TEXT', 'FILE', 'BOTH', 'CONFIRM')),
    max_submissions      int          NOT NULL CHECK (max_submissions BETWEEN 1 AND 20),
    due_mode             varchar(16)  NOT NULL CHECK (due_mode IN ('NONE', 'FIXED', 'NEXT_SESSION')),
    due_session_id       uuid         REFERENCES class_sessions (session_id),
    due_waiting          boolean      NOT NULL DEFAULT false,
    due_at               timestamptz,
    due_set_at           timestamptz,
    remind               boolean      NOT NULL DEFAULT true,
    late_policy          varchar(8)   NOT NULL CHECK (late_policy IN ('REFUSE', 'ACCEPT')),
    late_until           timestamptz,
    solution_policy      varchar(16)  NOT NULL CHECK (solution_policy IN ('WITH_RESULT', 'AFTER_DUE', 'MANUAL')),
    solution_released_at timestamptz,
    status               varchar(16)  NOT NULL CHECK (status IN ('DRAFT', 'SCHEDULED', 'OPEN', 'CLOSED', 'ARCHIVED', 'CANCELLED')),
    open_at              timestamptz,
    opened_at            timestamptz,
    closed_at            timestamptz,
    cancelled_at         timestamptz,
    replaces_id          uuid         REFERENCES homework (id) ON DELETE SET NULL,
    next_at              timestamptz,
    created_at           timestamptz  NOT NULL DEFAULT app_now(),
    UNIQUE (batch_id, plan_id),
    CHECK ((grading = 'COMMENT') = (max_points IS NULL)),
    CHECK (status <> 'SCHEDULED' OR open_at IS NOT NULL),
    CHECK (status NOT IN ('OPEN', 'CLOSED', 'ARCHIVED', 'CANCELLED') OR opened_at IS NOT NULL)
);
CREATE INDEX homework_tutor_idx ON homework (tutor_id, created_at DESC);
CREATE INDEX homework_learner_idx ON homework (learner_id) WHERE opened_at IS NOT NULL;
CREATE INDEX homework_due_session_idx ON homework (due_session_id) WHERE due_mode = 'NEXT_SESSION';
CREATE INDEX homework_next_idx ON homework (next_at) WHERE next_at IS NOT NULL;
CREATE INDEX homework_source_idx ON homework (source_item_id) WHERE source_item_id IS NOT NULL;

-- What was set, as it was at the time. A version somebody could read never changes. note: a correction that does not change the questions.
CREATE TABLE homework_versions (
    id          uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    homework_id uuid          NOT NULL REFERENCES homework (id) ON DELETE CASCADE,
    no          int           NOT NULL,
    title       varchar(160)  NOT NULL,
    content     jsonb         NOT NULL,
    note        varchar(1000) NOT NULL DEFAULT '',
    created_at  timestamptz   NOT NULL DEFAULT app_now(),
    UNIQUE (homework_id, no)
);

CREATE TABLE homework_events (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    homework_id uuid        NOT NULL REFERENCES homework (id) ON DELETE CASCADE,
    actor_id    uuid, -- empty: by itself
    kind        varchar(20) NOT NULL,
    detail      jsonb       NOT NULL DEFAULT '{}',
    created_at  timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX homework_events_idx ON homework_events (homework_id, id);

-- One reminder of a kind for one deadline, however often it is moved.
CREATE TABLE homework_reminders (
    homework_id uuid        NOT NULL REFERENCES homework (id) ON DELETE CASCADE,
    kind        varchar(16) NOT NULL,
    due_at      timestamptz NOT NULL,
    PRIMARY KEY (homework_id, kind, due_at)
);
