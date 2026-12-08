-- Every decision on a subject, piece of evidence or video; the item rows only keep the latest one.
-- item_id: evidence id, video id, or SUBJECT|LEVEL. actor_email is copied from the admin's token so the history can show who decided.
CREATE TABLE item_decisions (
    id          bigserial   PRIMARY KEY,
    account_id  uuid        NOT NULL REFERENCES tutor_profiles (account_id) ON DELETE CASCADE,
    item_type   varchar(16) NOT NULL CHECK (item_type IN ('SUBJECT', 'EVIDENCE', 'VIDEO')),
    item_id     varchar(80) NOT NULL,
    status      varchar(16) NOT NULL CHECK (status IN ('APPROVED', 'REJECTED')),
    reason      text,
    actor_id    uuid        NOT NULL,
    actor_email varchar(255),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX item_decisions_account_idx ON item_decisions (account_id);

-- Latest decisions made before this table existed.
INSERT INTO item_decisions (account_id, item_type, item_id, status, reason, actor_id, created_at)
SELECT account_id, 'SUBJECT', subject_code || '|' || level_code, status, reject_reason, reviewed_by, reviewed_at FROM tutor_subjects
WHERE status <> 'PENDING' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
UNION ALL
SELECT account_id, 'EVIDENCE', id::text, status, reject_reason, reviewed_by, reviewed_at FROM tutor_evidence
WHERE status <> 'PENDING' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
UNION ALL
SELECT account_id, 'VIDEO', id::text, status, reject_reason, reviewed_by, reviewed_at FROM tutor_videos
WHERE status <> 'PENDING' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL;
