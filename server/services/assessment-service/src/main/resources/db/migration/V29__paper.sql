-- An exam taken on pictures of its own pages: {"pages": [{"fileId": ...}], "checkedAt": ...}. checkedAt: when the tutor last looked at exactly these
-- pages as the learner gets them. Empty for an exam made of typed questions; each question of the others has its place in body.paper.
ALTER TABLE exam_drafts ADD COLUMN paper jsonb;
ALTER TABLE exams ADD COLUMN paper jsonb;
