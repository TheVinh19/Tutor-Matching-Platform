-- Every deleted lesson is checked against moves_session, and every period is looked up by the one it renews.
CREATE INDEX sessions_moves_idx ON sessions (moves_session) WHERE moves_session IS NOT NULL;
CREATE INDEX plans_renewed_from_idx ON plans (renewed_from) WHERE renewed_from IS NOT NULL;
