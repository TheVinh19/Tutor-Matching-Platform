-- Search order "popular": learners with a confirmed session in the last 90 days, copied from booking at each sync like the other stats.
ALTER TABLE tutor_stats ADD COLUMN recent_learners integer NOT NULL DEFAULT 0;
-- Search order "newest" looks up the first approval of every tutor found.
CREATE INDEX approval_history_account_idx ON approval_history (account_id, created_at);
