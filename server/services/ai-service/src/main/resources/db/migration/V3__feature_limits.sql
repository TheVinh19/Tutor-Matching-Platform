-- AI for exams (plan T-06): a switch and a daily limit per feature, one use for an operation of several calls, thinking tokens, and a
-- temperature that may be left to the model.

-- One row for each feature a role can use. max_items: questions or exams in one request, empty where the text length is the limit.
-- max_output_tokens: for one model call, empty = ai_config.max_tokens.
CREATE TABLE ai_features (
    feature           varchar(20) NOT NULL CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN')),
    role              varchar(8)  NOT NULL CHECK (role IN ('LEARNER', 'TUTOR')),
    enabled           boolean     NOT NULL DEFAULT true,
    daily_limit       int         NOT NULL CHECK (daily_limit BETWEEN 1 AND 10000),
    max_items         int         CHECK (max_items BETWEEN 1 AND 50),
    max_output_tokens int         CHECK (max_output_tokens BETWEEN 256 AND 65536),
    PRIMARY KEY (feature, role)
);
INSERT INTO ai_features (feature, role, daily_limit, max_items, max_output_tokens) VALUES
    ('CHAT',     'LEARNER', 30, NULL, NULL),
    ('CHAT',     'TUTOR',   30, NULL, NULL),
    ('GENERATE', 'TUTOR',   10, 40,   16384),
    ('EDIT',     'TUTOR',   40, 20,   16384),
    ('REVIEW',   'TUTOR',   10, 50,   16384),
    ('REPORT',   'TUTOR',   10, 6,    8192),
    ('PRACTICE', 'LEARNER', 3,  20,   16384),
    ('EXPLAIN',  'LEARNER', 20, NULL, 2048),
    ('EXPLAIN',  'TUTOR',   20, NULL, 2048);

-- Uses so far were all of the assistant. ai_config.daily_limit_per_user is now the limit of an account for all features together.
ALTER TABLE ai_usage ADD COLUMN feature varchar(20) NOT NULL DEFAULT 'CHAT';
ALTER TABLE ai_usage ALTER COLUMN feature DROP DEFAULT;
ALTER TABLE ai_usage DROP CONSTRAINT ai_usage_pkey, ADD PRIMARY KEY (user_id, usage_date, feature);

-- One thing a user asked for, whatever number of calls it takes: one use, held at the start. COUNTED: it brought something;
-- REFUNDED: it did not, the use went back to usage_date. steps: each kind of call runs once, so sending it again costs nothing.
CREATE TABLE ai_operations (
    operation_id uuid        PRIMARY KEY,
    user_id      uuid        NOT NULL,
    feature      varchar(20) NOT NULL,
    usage_date   date        NOT NULL,
    status       varchar(8)  NOT NULL CHECK (status IN ('HELD', 'COUNTED', 'REFUNDED')),
    steps        text[]      NOT NULL,
    held_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_operations_held_idx ON ai_operations (held_at) WHERE status = 'HELD';

-- INVALID: the model answered, but not in the form asked for. tokens_out includes tokens_thinking.
ALTER TABLE ai_logs
    ADD COLUMN step            varchar(20),
    ADD COLUMN operation_id    uuid,
    ADD COLUMN account_role    varchar(8),
    ADD COLUMN tokens_thinking int,
    DROP CONSTRAINT ai_logs_feature_check,
    DROP CONSTRAINT ai_logs_status_check,
    ADD CONSTRAINT ai_logs_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN', 'TEST')),
    ADD CONSTRAINT ai_logs_status_check CHECK (status IN ('OK', 'ERROR', 'INVALID', 'BLOCKED'));

-- Empty = the model's own temperature: newer models ignore or refuse any other. Settings an admin saved stay as they are.
ALTER TABLE ai_config ALTER COLUMN temperature DROP NOT NULL;
UPDATE ai_config SET temperature = NULL, daily_limit_per_user = 100 WHERE updated_by IS NULL;
