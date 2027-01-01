-- Files of coursework (phase 5), kept in the database. The content never changes once stored, so everything given out or handed in keeps what
-- it had. purged_at: the content is gone, the name stays.
CREATE TABLE files (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   uuid         NOT NULL,
    client_id  uuid         NOT NULL, -- made by the browser: the same upload sent twice is one file
    name       varchar(150) NOT NULL,
    mime       varchar(100) NOT NULL,
    size       bigint       NOT NULL CHECK (size > 0),
    sha256     char(64)     NOT NULL,
    data       bytea,
    created_at timestamptz  NOT NULL DEFAULT app_now(),
    purged_at  timestamptz,
    UNIQUE (owner_id, client_id),
    CHECK ((data IS NULL) = (purged_at IS NOT NULL))
);
ALTER TABLE files ALTER COLUMN data SET STORAGE EXTERNAL; -- PDF, pictures and ZIP are compressed already
CREATE INDEX files_live_idx ON files (created_at) WHERE purged_at IS NULL;

-- The only record of where a file is used: who may read it and when it may go both follow from here. ref_id depends on kind: VERSION the
-- version of a library item, TEMPLATE the library item, LESSON the lesson, HOMEWORK_* the version of a homework, DRAFT the homework,
-- SUBMISSION and GRADE_DRAFT the submission, GRADE the published result. expired_at: the class is over for so long that the content may go.
CREATE TABLE file_uses (
    kind       varchar(20)  NOT NULL CHECK (kind IN ('VERSION', 'TEMPLATE', 'LESSON', 'HOMEWORK_QUESTION', 'HOMEWORK_REFERENCE', 'HOMEWORK_SOLUTION',
                                                     'DRAFT', 'SUBMISSION', 'GRADE_DRAFT', 'GRADE')),
    ref_id     uuid         NOT NULL,
    file_id    uuid         NOT NULL REFERENCES files (id),
    position   smallint     NOT NULL,
    note       varchar(500) NOT NULL DEFAULT '',
    expired_at timestamptz,
    PRIMARY KEY (kind, ref_id, file_id)
);
CREATE INDEX file_uses_file_idx ON file_uses (file_id);

-- Only accounts whose limit an admin changed.
CREATE TABLE file_quotas (
    account_id uuid        PRIMARY KEY,
    max_bytes  bigint      NOT NULL CHECK (max_bytes >= 0),
    updated_by uuid        NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT app_now()
);
