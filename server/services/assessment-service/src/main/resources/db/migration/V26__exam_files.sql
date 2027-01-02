-- Files in exams: photos of the working now, pictures in questions and the exam an import came from later. ref_id by kind: EXAM_DRAFT the draft,
-- IMPORT the import, QUESTION the question of the bank, EXAM and EXAM_SOLUTION the exam, EXAM_ANSWER and EXAM_MARKED the question of an attempt
-- (attempt_items.id), PRACTICE and PRACTICE_SOLUTION the practice question.
ALTER TABLE attempt_items ADD COLUMN id uuid NOT NULL DEFAULT gen_random_uuid() UNIQUE, ADD COLUMN files_version integer NOT NULL DEFAULT 0;

ALTER TABLE file_uses DROP CONSTRAINT file_uses_kind_check, ADD CONSTRAINT file_uses_kind_check
    CHECK (kind IN ('VERSION', 'TEMPLATE', 'LESSON', 'HOMEWORK_QUESTION', 'HOMEWORK_REFERENCE', 'HOMEWORK_SOLUTION', 'DRAFT', 'SUBMISSION', 'GRADE_DRAFT', 'GRADE',
                    'EXAM_DRAFT', 'IMPORT', 'QUESTION', 'EXAM', 'EXAM_SOLUTION', 'EXAM_ANSWER', 'EXAM_MARKED', 'PRACTICE', 'PRACTICE_SOLUTION'));

-- source_at: an exam was read from this file once. It may hold the answers, so it never goes into an exam or a question; the mark stays for good.
ALTER TABLE files ADD COLUMN source_at timestamptz;
CREATE INDEX files_same_idx ON files (owner_id, sha256);
