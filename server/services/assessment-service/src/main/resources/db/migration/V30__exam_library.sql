-- Exams and questions of a tutor are kept in the folders of the library, with tags, a star and the same bin: see library_items.
-- A purged exam that was given before stays as a row without deleted_with, because exams.draft_version_id points at one of its versions.
ALTER TABLE exam_drafts ADD COLUMN folder_id uuid REFERENCES library_folders (id) ON DELETE SET NULL, ADD COLUMN tags text[] NOT NULL DEFAULT '{}',
    ADD COLUMN starred boolean NOT NULL DEFAULT false, ADD COLUMN deleted_at timestamptz, ADD COLUMN deleted_with uuid,
    ADD CONSTRAINT exam_drafts_deleted_check CHECK (deleted_at IS NOT NULL OR deleted_with IS NULL);
ALTER TABLE questions ADD COLUMN folder_id uuid REFERENCES library_folders (id) ON DELETE SET NULL, ADD COLUMN tags text[] NOT NULL DEFAULT '{}',
    ADD COLUMN starred boolean NOT NULL DEFAULT false, ADD COLUMN deleted_at timestamptz, ADD COLUMN deleted_with uuid,
    ADD CONSTRAINT questions_deleted_check CHECK ((deleted_at IS NULL) = (deleted_with IS NULL)),
    DROP CONSTRAINT questions_content_check, ADD CONSTRAINT questions_content_check CHECK (length(content) BETWEEN 1 AND 4000); -- "1+1" is a question
CREATE INDEX exam_drafts_folder_idx ON exam_drafts (folder_id) WHERE folder_id IS NOT NULL;
CREATE INDEX questions_folder_idx ON questions (folder_id) WHERE folder_id IS NOT NULL;
CREATE INDEX exam_drafts_trash_idx ON exam_drafts (deleted_at) WHERE deleted_with IS NOT NULL;
CREATE INDEX questions_trash_idx ON questions (deleted_at) WHERE deleted_with IS NOT NULL;
CREATE INDEX questions_owner_idx ON questions (owner_tutor_id, text_key) WHERE owner_tutor_id IS NOT NULL;
-- How often a question was given and how often it was right.
CREATE INDEX exam_questions_source_idx ON exam_questions (source_question_id) WHERE source_question_id IS NOT NULL;
-- Only rows of before V4 have a question_id, and nothing reads it any more; it must not keep a tutor from deleting the question.
ALTER TABLE attempt_items DROP CONSTRAINT attempt_items_question_id_fkey;

-- What a tutor's own question said before each change. The present text has the number after the last one here.
CREATE TABLE question_versions (
    question_id uuid        NOT NULL REFERENCES questions (id) ON DELETE CASCADE,
    no          integer     NOT NULL,
    snapshot    jsonb       NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (question_id, no)
);
