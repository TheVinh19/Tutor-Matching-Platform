-- P17 (plan T-14): what an admin adds to the instructions of a feature, in versions; and accounts that may not use AI.

-- Only the content guidance. The task, the safety rules and the form of the answer stay in code (AiService.RULES).
CREATE TABLE ai_prompts (
    id         uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    feature    varchar(20)   NOT NULL CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN')),
    version    int           NOT NULL CHECK (version > 0),
    guidance   varchar(4000) NOT NULL,
    status     varchar(8)    NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    note       varchar(500),
    created_by uuid,
    created_at timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (feature, version)
);
CREATE UNIQUE INDEX ai_prompts_active_idx ON ai_prompts (feature) WHERE status = 'ACTIVE';
-- Version 1 adds nothing. Every feature so always has one version in use, and a way back to the start.
INSERT INTO ai_prompts (feature, version, guidance, status, note)
SELECT f, 1, '', 'ACTIVE', 'Mặc định, không thêm hướng dẫn'
FROM unnest(ARRAY['CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN']) f;

-- prompt_version: null for the admin's prompt test and for calls from before this. out_of_scope: the model refused; kept when the texts are removed.
ALTER TABLE ai_logs
    ADD COLUMN prompt_version int,
    ADD COLUMN out_of_scope   boolean NOT NULL DEFAULT false;

CREATE TABLE ai_blocked_accounts (
    account_id uuid         PRIMARY KEY,
    reason     varchar(500) NOT NULL,
    blocked_by uuid         NOT NULL,
    blocked_at timestamptz  NOT NULL DEFAULT now()
);
