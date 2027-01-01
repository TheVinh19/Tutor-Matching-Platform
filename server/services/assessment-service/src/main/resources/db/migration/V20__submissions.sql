-- What the learner works on (phase 5.5). Only they read it; the tutor is told no more than that there is one.
CREATE TABLE homework_drafts (
    homework_id uuid        PRIMARY KEY REFERENCES homework (id) ON DELETE CASCADE,
    revision    int         NOT NULL,
    answers     jsonb       NOT NULL,
    text        text        NOT NULL,
    saved_at    timestamptz NOT NULL DEFAULT app_now()
);

-- A copy of the draft at the moment it was handed in; never changed. REPLACED: handed in again before the tutor began.
CREATE TABLE submissions (
    id           uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    homework_id  uuid        NOT NULL REFERENCES homework (id),
    no           int         NOT NULL,
    client_id    uuid        NOT NULL, -- made by the browser: the same click sent twice hands in once
    version_no   int         NOT NULL,
    answers      jsonb       NOT NULL,
    text         text        NOT NULL,
    actor_id     uuid        NOT NULL,
    submitted_at timestamptz NOT NULL,
    late         boolean     NOT NULL,
    state        varchar(12) NOT NULL CHECK (state IN ('SUBMITTED', 'REPLACED', 'GRADING', 'REDO', 'RETURNED')),
    auto_marks   jsonb,
    returned_at  timestamptz,
    UNIQUE (homework_id, no),
    UNIQUE (homework_id, client_id)
);
CREATE INDEX submissions_waiting_idx ON submissions (submitted_at) WHERE state IN ('SUBMITTED', 'GRADING');

-- Only added to, never changed: the last one counts, those before show what was corrected. actor_id empty: marked by itself.
CREATE TABLE grade_versions (
    id            uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    submission_id uuid         NOT NULL REFERENCES submissions (id),
    no            int          NOT NULL,
    score         numeric(5,2) CHECK (score BETWEEN 0 AND 100),
    marks         jsonb        NOT NULL,
    actor_id      uuid,
    reason        varchar(500),
    created_at    timestamptz  NOT NULL DEFAULT app_now(),
    UNIQUE (submission_id, no)
);
