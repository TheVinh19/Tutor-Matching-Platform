-- One set of release times instead of a rule in every query. A learner sees a thing when its time has come; see Releases, the only place that sets them.
-- answers_opened_once_at is never taken back: whoever saw the answers once may not take the exam again.
ALTER TABLE attempts ADD COLUMN score_visible_at timestamptz;
ALTER TABLE exams ADD COLUMN answers_visible_at timestamptz, ADD COLUMN explanations_visible_at timestamptz, ADD COLUMN answers_opened_once_at timestamptz;

UPDATE attempts a SET score_visible_at = coalesce((SELECT max(i.graded_at) FROM attempt_items i WHERE i.attempt_id = a.id), a.submitted_at)
WHERE a.submitted_at IS NOT NULL AND a.score IS NOT NULL;
UPDATE exams e SET answers_visible_at = x.opened, explanations_visible_at = x.opened, answers_opened_once_at = x.opened
FROM (SELECT a.exam_id, CASE e.answer_policy WHEN 'WHEN_RELEASED' THEN greatest(e.answers_released_at, a.submitted_at) ELSE a.submitted_at END AS opened
      FROM attempts a JOIN exams e ON e.id = a.exam_id
      WHERE a.submitted_at IS NOT NULL AND (e.answer_policy <> 'WHEN_RELEASED' OR e.answers_released_at IS NOT NULL)) x WHERE x.exam_id = e.id;
-- Opened by the tutor, maybe before the learner handed in: from now on that is the policy, so nothing shows while the learner still works on it.
-- answers_released_at is not used any more.
UPDATE exams SET answer_policy = 'AFTER_SUBMIT' WHERE answer_policy = 'WHEN_RELEASED' AND answers_released_at IS NOT NULL;

-- with_solution: AI was told the explanation the tutor wrote, so the text may repeat it.
ALTER TABLE answer_explanations ADD COLUMN with_solution boolean NOT NULL DEFAULT true, DROP CONSTRAINT answer_explanations_pkey,
    ADD PRIMARY KEY (exam_question_id, chosen, with_solution);
