-- Competence is reviewed per subject, at the highest level taught; an approved level covers the lower ones.
CREATE TABLE evidence_subjects_new (
    evidence_id  bigint      NOT NULL REFERENCES tutor_evidence (id) ON DELETE CASCADE,
    subject_code varchar(32) NOT NULL REFERENCES subjects (code),
    PRIMARY KEY (evidence_id, subject_code)
);
INSERT INTO evidence_subjects_new SELECT DISTINCT evidence_id, subject_code FROM evidence_subjects;
DROP TABLE evidence_subjects;
ALTER TABLE evidence_subjects_new RENAME TO evidence_subjects;

-- History item ids of subjects were SUBJECT|LEVEL.
UPDATE item_decisions SET item_id = split_part(item_id, '|', 1) WHERE item_type = 'SUBJECT';

UPDATE tutor_subjects s SET status = 'APPROVED', reject_reason = NULL
FROM tutor_profiles p, levels l
WHERE p.account_id = s.account_id AND p.status IN ('PENDING', 'APPROVED') AND l.code = s.level_code AND s.status <> 'APPROVED'
  AND EXISTS (SELECT 1 FROM tutor_subjects a JOIN levels al ON al.code = a.level_code
              WHERE a.account_id = s.account_id AND a.subject_code = s.subject_code AND a.status = 'APPROVED' AND al.sort_order > l.sort_order);
