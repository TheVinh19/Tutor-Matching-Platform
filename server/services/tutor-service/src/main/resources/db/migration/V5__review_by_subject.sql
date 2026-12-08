-- Competence is reviewed per subject/level: evidence and videos point at the subjects they prove, each item has its own decision.
-- reject_reason is kept while a resubmitted item waits, so the admin sees the previous decision.
ALTER TABLE tutor_evidence ADD COLUMN title         varchar(150) NOT NULL DEFAULT '';
ALTER TABLE tutor_evidence ADD COLUMN status        varchar(16)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'));
ALTER TABLE tutor_evidence ADD COLUMN reject_reason text;
ALTER TABLE tutor_evidence ADD COLUMN reviewed_by   uuid;
ALTER TABLE tutor_evidence ADD COLUMN reviewed_at   timestamptz;
CREATE INDEX tutor_evidence_account_idx ON tutor_evidence (account_id);

-- One degree may cover several subjects. No FK to tutor_subjects: saving the profile draft rewrites those rows.
CREATE TABLE evidence_subjects (
    evidence_id  bigint      NOT NULL REFERENCES tutor_evidence (id) ON DELETE CASCADE,
    subject_code varchar(32) NOT NULL REFERENCES subjects (code),
    level_code   varchar(32) NOT NULL REFERENCES levels (code),
    PRIMARY KEY (evidence_id, subject_code, level_code)
);

-- Null on videos added before this version: shown without a subject.
ALTER TABLE tutor_videos ADD COLUMN title        varchar(150);
ALTER TABLE tutor_videos ADD COLUMN subject_code varchar(32) REFERENCES subjects (code);
ALTER TABLE tutor_videos ADD COLUMN level_code   varchar(32) REFERENCES levels (code);

ALTER TABLE tutor_subjects ADD COLUMN reviewed_by uuid;
ALTER TABLE tutor_subjects ADD COLUMN reviewed_at timestamptz;
-- Subjects of a profile not approved yet now wait for their own decision.
UPDATE tutor_subjects s SET status = 'PENDING' FROM tutor_profiles p
WHERE p.account_id = s.account_id AND p.status <> 'APPROVED' AND s.status = 'APPROVED';
