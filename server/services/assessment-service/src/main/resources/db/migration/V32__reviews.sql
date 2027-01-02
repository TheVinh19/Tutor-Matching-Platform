-- The tutor marks in private and hands the whole attempt back once. Afterwards the learner may ask for another look at a question, and every change is kept with its reason.
ALTER TABLE attempts ADD COLUMN returned_at timestamptz;
UPDATE attempts a SET returned_at = coalesce((SELECT max(i.graded_at) FROM attempt_items i WHERE i.attempt_id = a.id), a.submitted_at) WHERE a.score IS NOT NULL;

-- criteria: {id of the criterion: points}, adding up to the points of the question. grade_version: counts what the tutor saved, so two tabs do not overwrite each other.
ALTER TABLE attempt_items
    ADD COLUMN criteria      jsonb,
    ADD COLUMN grade_version integer NOT NULL DEFAULT 0;

CREATE TABLE score_reviews (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id uuid          NOT NULL REFERENCES attempts (id),
    position   integer       NOT NULL,
    learner_id uuid          NOT NULL,
    reason     varchar(1000) NOT NULL,
    status     varchar(8)    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'KEPT', 'CHANGED')),
    answer     varchar(1000),
    decided_by uuid,
    created_at timestamptz   NOT NULL DEFAULT app_now(),
    decided_at timestamptz,
    UNIQUE (attempt_id, position),
    CHECK ((status = 'OPEN') = (decided_at IS NULL)),
    CHECK (status = 'OPEN' OR answer IS NOT NULL)
);

-- Every change of a question's points after the attempt was handed back.
CREATE TABLE score_changes (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id uuid          NOT NULL REFERENCES attempts (id),
    position   integer       NOT NULL,
    actor_id   uuid          NOT NULL,
    review_id  uuid REFERENCES score_reviews (id),
    before     numeric(6, 2) NOT NULL,
    after      numeric(6, 2) NOT NULL,
    reason     varchar(1000) NOT NULL,
    created_at timestamptz   NOT NULL DEFAULT app_now()
);
CREATE INDEX score_changes_attempt_idx ON score_changes (attempt_id, position, created_at);
