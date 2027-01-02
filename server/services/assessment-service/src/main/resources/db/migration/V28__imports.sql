-- Exams read from a file. Each reading is a row of its own and never replaces an earlier one; applied_no is the one whose questions are in the draft.
ALTER TABLE draft_questions ADD COLUMN problems text[] NOT NULL DEFAULT '{}', -- what the import could not settle: see Parsed
    DROP CONSTRAINT draft_questions_origin_check, ADD CONSTRAINT draft_questions_origin_check CHECK (origin IN ('MANUAL', 'AI', 'BANK', 'REUSED', 'IMPORT')),
    ADD CONSTRAINT draft_questions_settled_check CHECK (NOT reviewed OR problems = '{}');
ALTER TABLE draft_versions DROP CONSTRAINT draft_versions_reason_check,
    ADD CONSTRAINT draft_versions_reason_check CHECK (reason IN ('MANUAL', 'BEFORE_AI', 'BEFORE_RESTORE', 'BEFORE_IMPORT', 'ASSIGNED'));

CREATE TABLE exam_imports (
    id                uuid        PRIMARY KEY,
    tutor_id          uuid        NOT NULL,
    client_request_id uuid        NOT NULL,
    draft_id          uuid        NOT NULL UNIQUE REFERENCES exam_drafts (id),
    kind              varchar(8)  NOT NULL CHECK (kind IN ('DOCX', 'PAGES')),
    topic_id          uuid        REFERENCES topics (id), -- for every question it adds
    applied_no        integer,
    created_at        timestamptz NOT NULL DEFAULT app_now(),
    UNIQUE (tutor_id, client_request_id)
);

-- started_at empty: waits for its turn. draft_revision: the draft as it was when this reading was asked for. Times are real ones: they only say when to give up.
CREATE TABLE exam_import_reads (
    import_id      uuid        NOT NULL REFERENCES exam_imports (id) ON DELETE CASCADE,
    no             integer     NOT NULL,
    status         varchar(8)  NOT NULL DEFAULT 'READING' CHECK (status IN ('READING', 'READY', 'FAILED')),
    error_code     varchar(64),
    message        varchar(500),
    draft_revision integer     NOT NULL,
    blocks         jsonb,
    parsed         jsonb,
    created_at     timestamptz NOT NULL DEFAULT clock_timestamp(),
    started_at     timestamptz,
    PRIMARY KEY (import_id, no)
);
CREATE INDEX exam_import_reads_running_idx ON exam_import_reads (created_at) WHERE status = 'READING';

-- Where a question of the draft came from: two of them with the same ref were split, one with two refs was put together. A row whose question is not in the
-- draft any more says that the tutor deleted it, so the next reading does not bring it back by itself.
CREATE TABLE import_questions (
    import_id   uuid   NOT NULL REFERENCES exam_imports (id) ON DELETE CASCADE,
    question_id uuid   NOT NULL,
    refs        text[] NOT NULL,
    blocks      text[] NOT NULL,
    suggested   text,
    PRIMARY KEY (import_id, question_id)
);
CREATE INDEX import_questions_question_idx ON import_questions (question_id);
