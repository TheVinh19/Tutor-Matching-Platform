-- AI on one mistake of a learner: what went wrong, and a practice session of questions like it.

-- source, source_ref, source_item: the answer it is about, as Answers names it. What may be read follows that answer each time. with_solution: AI had
-- the explanation, so it is shown only while the learner may see that one. content: empty until AI has answered; how far it is says the task.
CREATE TABLE mistake_analyses (
    id            uuid        PRIMARY KEY,
    learner_id    uuid        NOT NULL,
    source        varchar(16) NOT NULL,
    source_ref    uuid        NOT NULL,
    source_item   uuid,
    content       jsonb,
    with_solution boolean     NOT NULL DEFAULT false,
    simulated     boolean     NOT NULL DEFAULT false,
    created_at    timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX mistake_analyses_learner_idx ON mistake_analyses (learner_id, source_ref);

ALTER TABLE ai_tasks DROP CONSTRAINT ai_tasks_kind_check;
ALTER TABLE ai_tasks ADD CONSTRAINT ai_tasks_kind_check CHECK (kind IN ('GENERATE', 'ADD', 'REPLACE', 'ADJUST', 'DISTRACTORS', 'EXPLANATION', 'METADATA', 'REVIEW',
    'REPORT', 'PRACTICE', 'MATERIAL', 'MISTAKE'));
ALTER TABLE ai_tasks ADD COLUMN analysis_id uuid REFERENCES mistake_analyses (id);
CREATE UNIQUE INDEX ai_tasks_one_running_analysis_idx ON ai_tasks (analysis_id) WHERE status = 'RUNNING';
CREATE INDEX ai_tasks_analysis_idx ON ai_tasks (analysis_id, created_at DESC);

-- Of a session of SIMILAR questions: the question of the notebook it is for, and the answer that was wrong. The session counts once for that question.
ALTER TABLE practice_sessions ADD COLUMN source_key text, ADD COLUMN source_kind varchar(16), ADD COLUMN source_ref uuid, ADD COLUMN source_item uuid,
    ADD CONSTRAINT practice_sessions_similar_check CHECK ((origin = 'SIMILAR') = (source_key IS NOT NULL AND source_kind IS NOT NULL AND source_ref IS NOT NULL));
CREATE INDEX practice_sessions_source_idx ON practice_sessions (learner_id, source_key) WHERE source_key IS NOT NULL;
