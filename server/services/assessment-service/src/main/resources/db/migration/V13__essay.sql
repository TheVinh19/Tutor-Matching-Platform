-- Essays of literature exams (plan QĐ-11): the learner writes, the tutor of the exam grades. attempts.total and correct_count count the
-- multiple-choice questions only; attempts.score stays empty until every essay has its points.

-- essay_points empty: waiting for the tutor. An essay handed in empty gets 0 at once, without graded_at.
ALTER TABLE attempt_items
    ADD COLUMN answer_text   text CHECK (length(answer_text) <= 20000),
    ADD COLUMN essay_points  numeric(4, 2) CHECK (essay_points BETWEEN 0 AND 10),
    ADD COLUMN essay_comment varchar(2000),
    ADD COLUMN graded_at     timestamptz;

-- The list of exams waiting for their tutor.
CREATE INDEX attempts_grading_idx ON attempts (submitted_at) WHERE submitted_at IS NOT NULL AND score IS NULL;
