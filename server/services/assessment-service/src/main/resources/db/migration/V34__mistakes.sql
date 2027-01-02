-- The notebook of mistakes. What went wrong is not copied here: it is read from exams, practice and homework each time, see Answers.
-- text_key: as question_key gives it. The note stays while the tutor keeps the answers closed.
CREATE TABLE mistake_notes (
    learner_id      uuid          NOT NULL,
    text_key        text          NOT NULL,
    note            varchar(2000) NOT NULL DEFAULT '',
    self_checked_at timestamptz,
    PRIMARY KEY (learner_id, text_key)
);

-- One notice a day at most, and only for a learner who asked for it.
CREATE TABLE review_settings (
    learner_id   uuid    PRIMARY KEY,
    enabled      boolean NOT NULL,
    last_sent_on date
);
CREATE INDEX review_settings_enabled_idx ON review_settings (learner_id) WHERE enabled;

CREATE INDEX attempts_learner_idx ON attempts (learner_id, submitted_at);
CREATE INDEX practice_questions_key_idx ON practice_questions (text_key);
CREATE INDEX exam_questions_key_idx ON exam_questions (text_key);
CREATE INDEX submissions_returned_idx ON submissions (homework_id, no) WHERE state = 'RETURNED';
