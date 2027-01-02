-- Practice with every kind of question that is marked by itself, and with questions taken from exams and homework.

-- source_ref: of an EXAM question the one in exam_questions, of a HOMEWORK question the submission; source_item: the question in that homework.
-- What the learner may see follows that exam or homework each time it is read, so closing it there closes it here. credit and outcome: as in attempt_items.
ALTER TABLE practice_questions DROP CONSTRAINT practice_questions_source_check,
    ADD CONSTRAINT practice_questions_source_check CHECK (source IN ('BANK', 'AI', 'EXAM', 'HOMEWORK')),
    ALTER COLUMN topic_id DROP NOT NULL,
    ADD COLUMN source_ref uuid, ADD COLUMN source_item uuid, ADD COLUMN credit double precision,
    ADD COLUMN outcome varchar(8) CHECK (outcome IN ('RIGHT', 'PARTIAL', 'WRONG', 'BLANK')),
    ADD CONSTRAINT practice_questions_source_ref_check CHECK ((source IN ('EXAM', 'HOMEWORK')) = (source_ref IS NOT NULL) AND (source = 'HOMEWORK') = (source_item IS NOT NULL));
UPDATE practice_questions SET credit = CASE WHEN is_correct THEN 1 ELSE 0 END,
    outcome = CASE WHEN is_correct THEN 'RIGHT' WHEN answer IS NULL THEN 'BLANK' ELSE 'WRONG' END WHERE is_correct IS NOT NULL;

-- Why there is this session: asked for by the learner, or made from the notebook of mistakes.
ALTER TABLE practice_sessions ADD COLUMN origin varchar(8) NOT NULL DEFAULT 'NORMAL' CHECK (origin IN ('NORMAL', 'MISTAKES', 'SIMILAR'));
