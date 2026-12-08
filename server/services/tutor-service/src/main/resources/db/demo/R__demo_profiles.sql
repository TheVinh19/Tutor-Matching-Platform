-- Demo data for the 5 mock accounts (fixed UUIDs from identity DemoAccountSeeder).
-- tutor1 = approved, tutor2 = pending review. Idempotent: safe to re-run.
INSERT INTO tutor_profiles (account_id, full_name, bio, experience, teaching_mode, rank, status, submitted_at, reviewed_at, reviewed_by)
VALUES ('00000000-0000-0000-0000-000000000002', 'Nguyễn Văn An', 'Sinh viên năm 4 ĐH Sư phạm Hà Nội, chuyên Toán.', '3 năm dạy kèm Toán THCS/THPT, luyện thi vào 10.', 'FLEX', 1, 'APPROVED', now(), now(), '00000000-0000-0000-0000-000000000001'),
       ('00000000-0000-0000-0000-000000000003', 'Trần Thị Bình', 'Cử nhân Ngữ văn, yêu thích văn học hiện đại.', '2 năm dạy Văn THPT online.', 'ONLINE', 1, 'PENDING', now(), NULL, NULL)
ON CONFLICT (account_id) DO NOTHING;

INSERT INTO tutor_subjects (account_id, subject_code, level_code, status) VALUES
    ('00000000-0000-0000-0000-000000000002', 'TOAN', 'THCS', 'APPROVED'),
    ('00000000-0000-0000-0000-000000000002', 'TOAN', 'THPT', 'APPROVED'),
    ('00000000-0000-0000-0000-000000000002', 'ANH', 'THCS', 'APPROVED'),
    ('00000000-0000-0000-0000-000000000003', 'VAN', 'THPT', 'PENDING'),
    ('00000000-0000-0000-0000-000000000003', 'VAN', 'LUYEN_THI', 'PENDING')
ON CONFLICT DO NOTHING;

INSERT INTO tutor_areas (account_id, area_code) VALUES
    ('00000000-0000-0000-0000-000000000002', 'HN-CG'),
    ('00000000-0000-0000-0000-000000000002', 'HN-DD')
ON CONFLICT DO NOTHING;

INSERT INTO approval_history (account_id, action, reason, actor_id)
SELECT '00000000-0000-0000-0000-000000000003', 'SUBMIT', NULL, '00000000-0000-0000-0000-000000000003'
WHERE NOT EXISTS (SELECT 1 FROM approval_history WHERE account_id = '00000000-0000-0000-0000-000000000003');
INSERT INTO approval_history (account_id, action, reason, actor_id)
SELECT '00000000-0000-0000-0000-000000000002', 'APPROVE', 'Dữ liệu demo', '00000000-0000-0000-0000-000000000001'
WHERE NOT EXISTS (SELECT 1 FROM approval_history WHERE account_id = '00000000-0000-0000-0000-000000000002');

-- P12: tutor1 is public only with an approved teaching video.
INSERT INTO tutor_videos (id, account_id, url, status, reviewed_by, reviewed_at)
SELECT '00000000-0000-0000-0000-0000000000a1', '00000000-0000-0000-0000-000000000002', 'https://www.youtube.com/watch?v=aqz-KE-bpKQ',
       'APPROVED', '00000000-0000-0000-0000-000000000001', now()
WHERE EXISTS (SELECT 1 FROM tutor_profiles WHERE account_id = '00000000-0000-0000-0000-000000000002')
ON CONFLICT (id) DO NOTHING;
UPDATE tutor_videos SET title = 'Bài giảng mẫu', subject_code = 'TOAN', level_code = 'THCS'
WHERE id = '00000000-0000-0000-0000-0000000000a1' AND title IS NULL;

-- tutor1: Maths experience is checked, English has no evidence, so the public page shows both cases.
WITH e AS (
    INSERT INTO tutor_evidence (account_id, kind, title, url, status, reviewed_by, reviewed_at)
    SELECT account_id, 'EXPERIENCE', '3 năm dạy kèm Toán THCS/THPT', 'https://drive.google.com/demo', 'APPROVED', '00000000-0000-0000-0000-000000000001', now()
    FROM tutor_profiles p WHERE account_id = '00000000-0000-0000-0000-000000000002'
        AND NOT EXISTS (SELECT 1 FROM tutor_evidence x WHERE x.account_id = p.account_id)
    RETURNING id)
INSERT INTO evidence_subjects (evidence_id, subject_code, level_code)
SELECT e.id, 'TOAN', l FROM e, unnest(ARRAY['THCS', 'THPT']) AS l;

-- tutor2 (pending): both subjects and one degree wait for the admin.
WITH e AS (
    INSERT INTO tutor_evidence (account_id, kind, title, url)
    SELECT account_id, 'DEGREE', 'Cử nhân Ngữ văn', 'https://drive.google.com/demo'
    FROM tutor_profiles p WHERE account_id = '00000000-0000-0000-0000-000000000003' AND status = 'PENDING'
        AND NOT EXISTS (SELECT 1 FROM tutor_evidence x WHERE x.account_id = p.account_id)
    RETURNING id)
INSERT INTO evidence_subjects (evidence_id, subject_code, level_code)
SELECT e.id, 'VAN', l FROM e, unnest(ARRAY['THPT', 'LUYEN_THI']) AS l;
