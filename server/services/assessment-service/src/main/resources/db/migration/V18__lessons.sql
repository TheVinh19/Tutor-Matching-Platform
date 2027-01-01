-- The tutor's plan for one lesson (phase 5.3). published: exactly what the learner sees, copied when the tutor publishes; later changes of
-- content do not touch it. taught: the activities done. The files of its materials are in file_uses (kind LESSON, note = the library item).
CREATE TABLE session_lessons (
    session_id     uuid        PRIMARY KEY REFERENCES class_sessions (session_id),
    plan_id        uuid        NOT NULL REFERENCES class_plans (plan_id),
    tutor_id       uuid        NOT NULL,
    source_item_id uuid        REFERENCES library_items (id),
    content        jsonb       NOT NULL,
    revision       int         NOT NULL DEFAULT 1,
    published      jsonb,
    published_at   timestamptz,
    published_ids  uuid[]      NOT NULL DEFAULT '{}', -- the activities in published
    taught         uuid[]      NOT NULL DEFAULT '{}',
    updated_at     timestamptz NOT NULL DEFAULT app_now(),
    CHECK ((published IS NULL) = (published_at IS NULL))
);
CREATE INDEX session_lessons_plan_idx ON session_lessons (plan_id);
CREATE INDEX session_lessons_tutor_idx ON session_lessons (tutor_id);
