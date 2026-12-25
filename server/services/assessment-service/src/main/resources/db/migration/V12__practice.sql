-- Self practice (plan T-12): questions a learner does alone, without a tutor. It never counts as an exam: the gradebook, comparisons, reports and
-- the signals for customer support read only exams and attempts.

-- config: what was asked for. source_session_id: the session this one repeats or follows. note: why it is shorter than asked for.
CREATE TABLE practice_sessions (
    id                uuid         PRIMARY KEY,
    learner_id        uuid         NOT NULL,
    mode              varchar(16)  NOT NULL CHECK (mode IN ('PRACTICE', 'MOCK_EXAM')),
    subject_code      varchar(32)  NOT NULL,
    level_code        varchar(32)  NOT NULL,
    grade             smallint     CHECK (grade BETWEEN 1 AND 12),
    config            jsonb        NOT NULL,
    status            varchar(16)  NOT NULL DEFAULT 'GENERATING' CHECK (status IN ('GENERATING', 'IN_PROGRESS', 'DONE', 'FAILED')),
    note              varchar(500),
    deadline_at       timestamptz, -- mock exams only
    correct_count     integer,
    score             numeric(4, 2),
    source_session_id uuid         REFERENCES practice_sessions (id),
    created_at        timestamptz  NOT NULL DEFAULT app_now(),
    finished_at       timestamptz
);
-- One unfinished session of each subject.
CREATE UNIQUE INDEX practice_sessions_one_open_idx ON practice_sessions (learner_id, subject_code) WHERE status IN ('GENERATING', 'IN_PROGRESS');
CREATE INDEX practice_sessions_learner_idx ON practice_sessions (learner_id, created_at DESC);

-- A copy of the question, so later changes to the bank do not reach it. source_question_id: the bank question, or for a repeated AI question the
-- first practice question with it. correct: the right option; is_correct: whether the learner found it. turns: follow-up questions to AI.
CREATE TABLE practice_questions (
    id                 uuid         PRIMARY KEY,
    session_id         uuid         NOT NULL REFERENCES practice_sessions (id),
    position           smallint     NOT NULL DEFAULT 0, -- given out when the session is ready
    source             varchar(8)   NOT NULL CHECK (source IN ('BANK', 'AI')),
    source_question_id uuid,
    topic_id           uuid         NOT NULL REFERENCES topics (id),
    topic              varchar(100) NOT NULL,
    difficulty         smallint     NOT NULL CHECK (difficulty BETWEEN 1 AND 3),
    content            text         NOT NULL,
    option_a           text         NOT NULL,
    option_b           text         NOT NULL,
    option_c           text         NOT NULL,
    option_d           text         NOT NULL,
    correct            char(1)      NOT NULL CHECK (correct IN ('A', 'B', 'C', 'D')),
    explanation        text         NOT NULL DEFAULT '',
    option_order       char(4)      NOT NULL DEFAULT 'ABCD',
    answer             char(1)      CHECK (answer IN ('A', 'B', 'C', 'D')),
    is_correct         boolean,
    answered_at        timestamptz,
    turns              jsonb        NOT NULL DEFAULT '[]',
    reported_reason    varchar(500),
    reported_at        timestamptz,
    report_resolved_at timestamptz
);
CREATE INDEX practice_questions_session_idx ON practice_questions (session_id, position);
CREATE INDEX practice_questions_reported_idx ON practice_questions (reported_at) WHERE reported_reason IS NOT NULL;

ALTER TABLE ai_tasks ADD COLUMN practice_id uuid REFERENCES practice_sessions (id);
CREATE UNIQUE INDEX ai_tasks_one_running_practice_idx ON ai_tasks (practice_id) WHERE status = 'RUNNING';
CREATE INDEX ai_tasks_practice_idx ON ai_tasks (practice_id, created_at DESC);
