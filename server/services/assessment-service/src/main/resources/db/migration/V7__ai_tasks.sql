-- Work given to AI, and what it proposes to change (plan T-07, T-08). A draft with questions in it changes only when the tutor accepts.

-- created_at and finished_at are real times, not the demo clock's: they say when a task has taken too long.
CREATE TABLE ai_tasks (
    id                uuid         PRIMARY KEY,
    owner_id          uuid         NOT NULL,
    draft_id          uuid         REFERENCES exam_drafts (id),
    kind              varchar(16)  NOT NULL CHECK (kind IN ('GENERATE', 'ADD', 'REPLACE', 'ADJUST', 'DISTRACTORS', 'EXPLANATION', 'METADATA', 'REVIEW',
                                                            'REPORT', 'PRACTICE')),
    client_request_id uuid         NOT NULL,              -- made by the browser: the same click sent twice is one task
    request           jsonb        NOT NULL,
    status            varchar(16)  NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED', 'CANCELLED')),
    requested         smallint     NOT NULL,              -- questions asked for, and written
    produced          smallint     NOT NULL DEFAULT 0,
    result            jsonb        NOT NULL DEFAULT '{}', -- what the page shows besides questions and proposals, e.g. which questions are missing
    error_code        varchar(32),
    message           varchar(500),
    provider          varchar(16),                        -- who answered; MOCK: sample text
    model             varchar(100),
    created_at        timestamptz  NOT NULL DEFAULT now(),
    finished_at       timestamptz,
    UNIQUE (owner_id, client_request_id)
);
CREATE UNIQUE INDEX ai_tasks_one_running_idx ON ai_tasks (draft_id) WHERE status = 'RUNNING';
CREATE INDEX ai_tasks_draft_idx ON ai_tasks (draft_id, created_at DESC);

-- ADD: a new question, question_id is filled when it is accepted. UPDATE: only the named fields of question_id change, and only while the question
-- still is what it was when AI was asked (before). STALE: it was not. No FK to draft_questions: the question may be deleted while the proposal waits.
CREATE TABLE ai_proposals (
    id          uuid        PRIMARY KEY,
    task_id     uuid        NOT NULL REFERENCES ai_tasks (id),
    no          smallint    NOT NULL,
    op          varchar(8)  NOT NULL CHECK (op IN ('ADD', 'UPDATE')),
    question_id uuid,
    fields      text[]      NOT NULL DEFAULT '{}',
    before      jsonb,
    after       jsonb       NOT NULL,
    status      varchar(8)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'STALE')),
    decided_at  timestamptz,
    UNIQUE (task_id, no)
);
