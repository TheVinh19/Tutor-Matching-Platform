-- P13: a period made for testing earns no EXP and counts in no figure about the tutor. Only an admin marks one; every change stays here.
ALTER TABLE plans ADD COLUMN is_test boolean NOT NULL DEFAULT false;
-- P07, P12: a period with a lesson given back in full takes no review. Decided when it closes; the ones closed before keep theirs.
ALTER TABLE plans ADD COLUMN review_closed boolean NOT NULL DEFAULT false;

CREATE TABLE plan_test_marks (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    plan_id     uuid NOT NULL REFERENCES plans (id) ON DELETE CASCADE,
    is_test     boolean NOT NULL,
    reason      varchar(1000) NOT NULL,
    marked_by   uuid NOT NULL,
    marked_at   timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX plan_test_marks_plan ON plan_test_marks (plan_id);
