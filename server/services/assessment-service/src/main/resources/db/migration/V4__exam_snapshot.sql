-- An exam keeps its own copy of the questions it was assigned with. Later changes to the bank or to a draft never reach it.

ALTER TABLE exams
    DROP CONSTRAINT exams_kind_check,
    DROP CONSTRAINT exams_question_count_check,
    ADD CONSTRAINT exams_kind_check CHECK (kind IN ('PLACEMENT', 'PERIODIC', 'MIDTERM', 'FINAL', 'CUSTOM')),
    ADD CONSTRAINT exams_question_count_check CHECK (question_count BETWEEN 1 AND 50),
    ADD COLUMN open_at             timestamptz,
    ADD COLUMN due_at              timestamptz,
    ADD COLUMN instructions        text        NOT NULL DEFAULT '',
    ADD COLUMN answer_policy       varchar(16) NOT NULL DEFAULT 'AFTER_SUBMIT' CHECK (answer_policy IN ('AFTER_SUBMIT', 'WHEN_RELEASED')),
    ADD COLUMN answers_released_at timestamptz,
    ADD COLUMN shuffle_options     boolean     NOT NULL DEFAULT true,
    ADD COLUMN cancelled_at        timestamptz,
    ADD COLUMN tutor_comment       text,
    ADD COLUMN snapshot_at         timestamptz, -- NULL: assigned before this version and not started; the questions are picked at the start
    ADD COLUMN chain_id            uuid;        -- first period of the renewal chain
-- A period may have any number of exams of each kind.
DROP INDEX exams_one_placement_idx;
DROP INDEX exams_one_final_idx;

-- source_question_id has no foreign key: it may be a bank question or a question of a draft.
-- max_points is set for essays only; multiple-choice questions share the rest of the 10 points equally.
CREATE TABLE exam_questions (
    id                 uuid         PRIMARY KEY,
    exam_id            uuid         NOT NULL REFERENCES exams (id),
    position           smallint     NOT NULL,
    source_question_id uuid,
    topic_id           uuid         REFERENCES topics (id),
    topic              varchar(100) NOT NULL,
    difficulty         smallint     NOT NULL CHECK (difficulty BETWEEN 1 AND 3),
    type               varchar(16)  NOT NULL DEFAULT 'MULTIPLE_CHOICE',
    max_points         numeric(4, 2),
    content            text         NOT NULL,
    option_a           text,
    option_b           text,
    option_c           text,
    option_d           text,
    correct            char(1),
    explanation        text         NOT NULL DEFAULT '',
    UNIQUE (exam_id, position),
    CONSTRAINT exam_questions_type_check CHECK (
        (type = 'MULTIPLE_CHOICE' AND max_points IS NULL AND num_nulls(option_a, option_b, option_c, option_d, correct) = 0
            AND correct IN ('A', 'B', 'C', 'D'))
        OR (type = 'ESSAY' AND max_points IS NOT NULL AND max_points > 0 AND max_points <= 10
            AND num_nonnulls(option_a, option_b, option_c, option_d, correct) = 0))
);

ALTER TABLE attempts
    ADD COLUMN submit_kind   varchar(8) CHECK (submit_kind IN ('LEARNER', 'AUTO')),
    ADD COLUMN last_saved_at timestamptz,
    ADD COLUMN score         numeric(4, 2); -- out of 10
ALTER TABLE attempt_items
    ALTER COLUMN question_id DROP NOT NULL, -- only rows written before this version have it
    ADD COLUMN exam_question_id uuid REFERENCES exam_questions (id),
    ADD COLUMN answer_version   integer NOT NULL DEFAULT 0;

-- Exams already started: copy the questions the learner got. Submitted ones keep every stored number.
INSERT INTO exam_questions (id, exam_id, position, source_question_id, topic_id, topic, difficulty, content,
                            option_a, option_b, option_c, option_d, correct, explanation)
SELECT gen_random_uuid(), a.exam_id, i.position, q.id, q.topic_id, q.topic, q.difficulty, q.content,
       q.option_a, q.option_b, q.option_c, q.option_d, q.correct, q.explanation
FROM attempt_items i JOIN attempts a ON a.id = i.attempt_id JOIN questions q ON q.id = i.question_id;

UPDATE attempt_items i SET exam_question_id = q.id
FROM attempts a JOIN exam_questions q ON q.exam_id = a.exam_id
WHERE a.id = i.attempt_id AND q.position = i.position;
ALTER TABLE attempt_items ALTER COLUMN exam_question_id SET NOT NULL;

UPDATE exams e SET snapshot_at = a.started_at FROM attempts a WHERE a.exam_id = e.id;
UPDATE attempts SET submit_kind = 'LEARNER', score = round(correct_count * 10.0 / total, 2) WHERE submitted_at IS NOT NULL;
