-- What the tutor writes about the results of one or more exams (plan T-10).

-- Three layers that never mix. metrics: worked out by the service, no API changes them. ai_content: as AI wrote it, for the tutor only.
-- tutor_content: the tutor's own text by section. published_content: the sections the tutor shares, as the other side reads them; empty in a draft.
-- One report for each set of exams, so asking twice does not make two. exam_ids: in the order of ids.
CREATE TABLE learning_reports (
    id                uuid         PRIMARY KEY,
    plan_id           uuid         NOT NULL,
    tutor_id          uuid         NOT NULL,
    learner_id        uuid         NOT NULL,
    exam_ids          uuid[]       NOT NULL UNIQUE,
    metrics           jsonb        NOT NULL,
    ai_content        jsonb,
    ai_log_ref        uuid,                               -- operation_id in ai_logs of ai-service
    tutor_content     jsonb        NOT NULL DEFAULT '{}',
    sections          text[]       NOT NULL DEFAULT '{SUMMARY,STRENGTHS,WEAKNESSES,ADVICE}',
    status            varchar(16)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED')),
    published_content jsonb,
    published_at      timestamptz,
    created_at        timestamptz  NOT NULL DEFAULT app_now(),
    updated_at        timestamptz  NOT NULL DEFAULT app_now(),
    CHECK ((status = 'PUBLISHED') = (published_content IS NOT NULL AND published_at IS NOT NULL))
);
CREATE INDEX learning_reports_plan_idx ON learning_reports (plan_id, created_at DESC);

ALTER TABLE ai_tasks ADD COLUMN report_id uuid REFERENCES learning_reports (id);
CREATE UNIQUE INDEX ai_tasks_one_running_report_idx ON ai_tasks (report_id) WHERE status = 'RUNNING';
CREATE INDEX ai_tasks_report_idx ON ai_tasks (report_id, created_at DESC);

-- What AI said about one wrong answer, kept so that asking again costs nothing. The question of an exam never changes. chosen: the original
-- letter, '-' when the question was left out.
CREATE TABLE answer_explanations (
    exam_question_id uuid        NOT NULL REFERENCES exam_questions (id),
    chosen           char(1)     NOT NULL,
    text             text        NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (exam_question_id, chosen)
);
