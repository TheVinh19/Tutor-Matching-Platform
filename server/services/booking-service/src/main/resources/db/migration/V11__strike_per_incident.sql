-- A makeup keeps the session's id, so a no-show is tied to the report it came from: withdrawing one report leaves the others.
-- Rows from before stay without one and are still matched by session.
ALTER TABLE strike_proposals ADD COLUMN incident_id uuid REFERENCES session_incidents (id);
ALTER TABLE learner_strikes ADD COLUMN incident_id uuid REFERENCES session_incidents (id);
