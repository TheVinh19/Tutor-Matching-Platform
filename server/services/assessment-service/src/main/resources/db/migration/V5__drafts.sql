-- Drafts a tutor writes before assigning an exam, with a history of versions.

CREATE TABLE exam_drafts (
    id               uuid         PRIMARY KEY,
    tutor_id         uuid         NOT NULL,
    plan_id          uuid,
    title            varchar(200) NOT NULL,
    kind             varchar(16)  NOT NULL CHECK (kind IN ('PLACEMENT', 'PERIODIC', 'MIDTERM', 'FINAL', 'CUSTOM')),
    subject_code     varchar(32)  NOT NULL,
    level_code       varchar(32)  NOT NULL,
    grade            smallint     CHECK (grade BETWEEN 1 AND 12),
    instructions     text         NOT NULL DEFAULT '',
    duration_minutes smallint     NOT NULL CHECK (duration_minutes BETWEEN 5 AND 180),
    config           jsonb        NOT NULL DEFAULT '{}',  -- what to generate: number of questions, difficulty mix, topic weights, note
    revision         integer      NOT NULL DEFAULT 1,     -- grows with every change and never goes back
    status           varchar(16)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    created_at       timestamptz  NOT NULL DEFAULT app_now(),
    updated_at       timestamptz  NOT NULL DEFAULT app_now()
);
CREATE INDEX exam_drafts_tutor_idx ON exam_drafts (tutor_id, status, updated_at DESC);

-- A question may be incomplete while it is being written; DraftRules lists what is missing before an exam is assigned.
-- version = the draft revision of its last change, so it only grows, even for a question that was deleted and restored.
CREATE TABLE draft_questions (
    id                 uuid        PRIMARY KEY,
    draft_id           uuid        NOT NULL REFERENCES exam_drafts (id),
    position           smallint    NOT NULL,
    type               varchar(16) NOT NULL DEFAULT 'MULTIPLE_CHOICE' CHECK (type IN ('MULTIPLE_CHOICE', 'ESSAY')),
    max_points         numeric(4, 2),
    topic_id           uuid        REFERENCES topics (id),
    difficulty         smallint    NOT NULL DEFAULT 2 CHECK (difficulty BETWEEN 1 AND 3),
    content            text        NOT NULL DEFAULT '',
    option_a           text        NOT NULL DEFAULT '',
    option_b           text        NOT NULL DEFAULT '',
    option_c           text        NOT NULL DEFAULT '',
    option_d           text        NOT NULL DEFAULT '',
    correct            char(1)     CHECK (correct IN ('A', 'B', 'C', 'D')),
    explanation        text        NOT NULL DEFAULT '',
    version            integer     NOT NULL,
    locked             boolean     NOT NULL DEFAULT false, -- AI may not change it; the tutor still may
    reviewed           boolean     NOT NULL DEFAULT true,  -- false: written by AI and not yet read by the tutor
    origin             varchar(8)  NOT NULL CHECK (origin IN ('MANUAL', 'AI', 'BANK', 'REUSED')),
    last_changed_by    varchar(8)  NOT NULL CHECK (last_changed_by IN ('TUTOR', 'AI')),
    edited_by_tutor    boolean     NOT NULL DEFAULT false,
    source_question_id uuid,
    ai_task_id         uuid,
    UNIQUE (draft_id, position) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE draft_versions (
    id         uuid        PRIMARY KEY,
    draft_id   uuid        NOT NULL REFERENCES exam_drafts (id),
    no         integer     NOT NULL,
    reason     varchar(16) NOT NULL CHECK (reason IN ('MANUAL', 'BEFORE_AI', 'BEFORE_RESTORE', 'ASSIGNED')),
    note       varchar(200),
    snapshot   jsonb       NOT NULL,
    created_at timestamptz NOT NULL DEFAULT app_now(),
    UNIQUE (draft_id, no)
);

ALTER TABLE exams ADD COLUMN draft_version_id uuid REFERENCES draft_versions (id);
