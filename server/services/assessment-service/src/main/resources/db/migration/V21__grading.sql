-- Marks the tutor is still working on (phase 5.6). No API of the learner reads this table.
CREATE TABLE grade_drafts (
    submission_id uuid        PRIMARY KEY REFERENCES submissions (id),
    revision      int         NOT NULL,
    marks         jsonb       NOT NULL,
    saved_at      timestamptz NOT NULL DEFAULT app_now()
);

-- One more try for one submission. It is used up by the submission that names it. set_at: when the present deadline was told.
CREATE TABLE redo_requests (
    id            uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    homework_id   uuid          NOT NULL REFERENCES homework (id),
    submission_id uuid          NOT NULL UNIQUE REFERENCES submissions (id),
    question_ids  uuid[]        NOT NULL DEFAULT '{}',
    notes         jsonb         NOT NULL DEFAULT '{}',
    comment       varchar(5000) NOT NULL DEFAULT '',
    due_at        timestamptz,
    set_at        timestamptz   NOT NULL,
    created_at    timestamptz   NOT NULL DEFAULT app_now(),
    withdrawn_at  timestamptz
);
CREATE INDEX redo_requests_homework_idx ON redo_requests (homework_id);
ALTER TABLE submissions ADD COLUMN redo_id uuid UNIQUE REFERENCES redo_requests (id);

CREATE TABLE homework_comments (
    id            uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    homework_id   uuid          NOT NULL REFERENCES homework (id),
    submission_no int,
    author_id     uuid          NOT NULL,
    client_id     uuid          NOT NULL,
    body          varchar(2000) NOT NULL CHECK (btrim(body) <> ''),
    created_at    timestamptz   NOT NULL DEFAULT app_now(),
    UNIQUE (homework_id, author_id, client_id)
);
CREATE INDEX homework_comments_idx ON homework_comments (homework_id, created_at);
CREATE TABLE homework_comment_reads (
    homework_id uuid        NOT NULL REFERENCES homework (id),
    account_id  uuid        NOT NULL,
    read_at     timestamptz NOT NULL,
    PRIMARY KEY (homework_id, account_id)
);
