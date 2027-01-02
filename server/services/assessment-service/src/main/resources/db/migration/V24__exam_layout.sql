-- An exam in sections, with texts that several questions share. layout: see Layout; empty means one section without a name that is worth 10 points,
-- as every exam was before. The sections and questions of an exam are copies, so a later change of the draft never reaches them.
ALTER TABLE exam_drafts ADD COLUMN layout jsonb;
ALTER TABLE exams ADD COLUMN layout jsonb;

-- section_id empty: the first section. pinned: keeps its place when the questions of the section are mixed.
ALTER TABLE draft_questions ADD COLUMN section_id uuid, ADD COLUMN stimulus_id uuid, ADD COLUMN pinned boolean NOT NULL DEFAULT false,
    ALTER COLUMN max_points TYPE numeric(6, 2), ADD CONSTRAINT draft_questions_max_points_check CHECK (max_points BETWEEN 0 AND 100);
ALTER TABLE exam_questions ADD COLUMN section_id uuid, ADD COLUMN stimulus_id uuid, ADD COLUMN pinned boolean NOT NULL DEFAULT false,
    ALTER COLUMN max_points TYPE numeric(6, 2), ADD CONSTRAINT exam_questions_max_points_check CHECK (max_points BETWEEN 0 AND 100);

-- override_points: what the tutor set instead of the mark the question got by itself. It wins over everything else; see ItemResult.
ALTER TABLE attempt_items DROP CONSTRAINT attempt_items_essay_points_check, ALTER COLUMN essay_points TYPE numeric(6, 2),
    ADD CONSTRAINT attempt_items_essay_points_check CHECK (essay_points BETWEEN 0 AND 100),
    ADD COLUMN override_points numeric(6, 2) CHECK (override_points BETWEEN 0 AND 100);
