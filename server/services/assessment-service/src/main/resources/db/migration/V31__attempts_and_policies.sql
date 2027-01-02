-- Several attempts at one exam, in orders of their own (codes), and a policy for the score, the answers and the explanations each. See Retakes and Releases.
ALTER TABLE attempts DROP CONSTRAINT attempts_exam_id_key;
ALTER TABLE attempts ADD COLUMN no integer NOT NULL DEFAULT 1, ADD COLUMN variant_code varchar(8), ADD CONSTRAINT attempts_no_key UNIQUE (exam_id, no);
ALTER TABLE attempts ALTER COLUMN no DROP DEFAULT;
CREATE UNIQUE INDEX attempts_open_key ON attempts (exam_id) WHERE submitted_at IS NULL;

ALTER TABLE exams
    ADD COLUMN max_attempts        integer     NOT NULL DEFAULT 1 CHECK (max_attempts BETWEEN 1 AND 10),
    ADD COLUMN retake_rule         varchar(16) NOT NULL DEFAULT 'ANY' CHECK (retake_rule IN ('ANY', 'BELOW_SCORE')),
    ADD COLUMN retake_below        numeric(4, 2) CHECK (retake_below BETWEEN 0 AND 10),
    ADD COLUMN retake_wait_minutes integer     NOT NULL DEFAULT 0 CHECK (retake_wait_minutes >= 0),
    ADD COLUMN official_rule       varchar(8)  NOT NULL DEFAULT 'BEST' CHECK (official_rule IN ('BEST', 'LATEST', 'FIRST')),
    ADD COLUMN official_attempt_id uuid REFERENCES attempts (id) ON DELETE SET NULL,
    ADD COLUMN ended_at            timestamptz,
    ADD COLUMN score_policy        varchar(16) NOT NULL DEFAULT 'AFTER_SUBMIT' CHECK (score_policy IN ('AFTER_SUBMIT', 'AFTER_DUE', 'WHEN_RELEASED')),
    ADD COLUMN explanation_policy  varchar(16) NOT NULL DEFAULT 'AFTER_SUBMIT' CHECK (explanation_policy IN ('AFTER_SUBMIT', 'AFTER_DUE', 'WHEN_RELEASED')),
    ADD CHECK (retake_rule <> 'BELOW_SCORE' OR retake_below IS NOT NULL),
    DROP CONSTRAINT exams_answer_policy_check,
    ADD CONSTRAINT exams_answer_policy_check CHECK (answer_policy IN ('AFTER_SUBMIT', 'AFTER_DUE', 'WHEN_RELEASED'));
UPDATE exams SET explanation_policy = answer_policy WHERE answer_policy <> 'AFTER_SUBMIT';
UPDATE exams e SET official_attempt_id = a.id FROM attempts a WHERE a.exam_id = e.id AND a.score IS NOT NULL;
CREATE INDEX exams_official_idx ON exams (official_attempt_id);

-- places: [{questionId, optionOrder}] in the order of this code.
CREATE TABLE exam_variants (
    exam_id uuid       NOT NULL REFERENCES exams (id),
    code    varchar(8) NOT NULL,
    places  jsonb      NOT NULL,
    PRIMARY KEY (exam_id, code)
);
