-- 15 extra approved, public tutors (tutor3..tutor17@demo.giasu.vn, ids ...0103..0117 from identity DemoAccountSeeder).
-- Together they cover every subject x level pair. Weekly windows live in booking-service R__demo_tutor_slots.sql.
-- Idempotent: safe to re-run; rows edited later through the app are left alone.
DROP TABLE IF EXISTS demo_tutors;
CREATE TEMP TABLE demo_tutors (n int, full_name text, bio text, experience text, mode text, rank int, subjects text, areas text);
INSERT INTO demo_tutors VALUES
 (3,  'Lê Minh Châu',    'Sinh viên năm 3 ĐH Sư phạm Hà Nội, kiên nhẫn với học sinh nhỏ.', '2 năm dạy kèm Toán tiểu học và THCS.', 'FLEX', 1, 'TOAN:TIEU_HOC TOAN:THCS', 'HN-CG HN-HBT'),
 (4,  'Phạm Thu Hà',     'Cử nhân Ngôn ngữ Anh, IELTS 8.0.', '4 năm dạy tiếng Anh giao tiếp và ôn thi các cấp.', 'ONLINE', 2, 'ANH:TIEU_HOC ANH:THCS ANH:THPT ANH:LUYEN_THI', ''),
 (5,  'Hoàng Đức Huy',   'Thạc sĩ Vật lý, ĐH Bách khoa Hà Nội.', '5 năm luyện thi Vật lý THPT quốc gia.', 'FLEX', 2, 'LY:THCS LY:THPT LY:LUYEN_THI', 'HN-DD HN-HBT'),
 (6,  'Vũ Ngọc Lan',     'Sinh viên năm 4 ĐH Khoa học Tự nhiên TP.HCM, ngành Hóa.', '2 năm dạy kèm Hóa tại nhà.', 'OFFLINE', 1, 'HOA:THCS HOA:THPT HOA:LUYEN_THI', 'HCM-Q1 HCM-Q3'),
 (7,  'Đặng Quốc Khánh', 'Giáo viên Toán THPT chuyên, giải Nhì HSG quốc gia.', '8 năm dạy Toán THPT, luyện thi đại học khối A.', 'FLEX', 3, 'TOAN:THPT TOAN:LUYEN_THI', 'HN-CG HN-DD'),
 (8,  'Bùi Thị Mai',     'Cử nhân Sư phạm Ngữ văn, thích đọc sách cùng học trò.', '3 năm dạy Văn tiểu học đến THPT.', 'FLEX', 1, 'VAN:TIEU_HOC VAN:THCS VAN:THPT', 'HCM-BT HCM-Q3'),
 (9,  'Ngô Thanh Tùng',  'Bác sĩ nội trú, đam mê Sinh học.', '4 năm dạy Sinh online, luyện thi khối B.', 'ONLINE', 2, 'SINH:THCS SINH:THPT SINH:LUYEN_THI', ''),
 (10, 'Đỗ Phương Linh',  'Thạc sĩ TESOL, cựu giáo viên trung tâm Anh ngữ.', '7 năm luyện thi tiếng Anh THPT và đại học.', 'FLEX', 3, 'ANH:THPT ANH:LUYEN_THI', 'HCM-Q1 HCM-BT'),
 (11, 'Trịnh Văn Nam',   'Cử nhân Sư phạm Lịch sử, kể chuyện lịch sử sinh động.', '3 năm dạy Sử - Địa online.', 'ONLINE', 1, 'SU:THCS SU:THPT SU:LUYEN_THI DIA:THCS DIA:THPT DIA:LUYEN_THI', ''),
 (12, 'Lý Hải Yến',      'Sinh viên năm cuối ĐH Sư phạm Hà Nội, ngành Địa lý.', '2 năm dạy Địa lý và Lịch sử THCS/THPT.', 'FLEX', 1, 'DIA:THCS DIA:THPT DIA:LUYEN_THI SU:THPT SU:LUYEN_THI', 'HN-HBT'),
 (13, 'Mai Anh Tuấn',    'Kỹ sư cơ khí, dạy Lý - Hóa theo cách thực hành.', '4 năm dạy kèm Toán, Lý, Hóa tại nhà.', 'OFFLINE', 2, 'LY:THCS LY:THPT HOA:THPT TOAN:THCS', 'HCM-Q3 HCM-BT'),
 (14, 'Phan Thảo Vy',    'Giáo viên tiểu học, chuyên kèm bài tập về nhà.', '5 năm dạy Toán, Tiếng Việt, tiếng Anh tiểu học.', 'OFFLINE', 1, 'TOAN:TIEU_HOC VAN:TIEU_HOC ANH:TIEU_HOC', 'HN-CG HN-DD'),
 (15, 'Cao Gia Bảo',     'Thạc sĩ Văn học, viết báo tự do.', '4 năm luyện viết nghị luận và ôn thi Văn.', 'ONLINE', 2, 'VAN:THCS VAN:THPT VAN:LUYEN_THI SU:THCS', ''),
 (16, 'Đinh Khánh Ly',   'Sinh viên Y dược TP.HCM, thủ khoa khối B.', '2 năm dạy Sinh và Hóa cho học sinh THCS/THPT.', 'FLEX', 1, 'SINH:THCS SINH:THPT SINH:LUYEN_THI HOA:THCS HOA:LUYEN_THI', 'HCM-Q1'),
 (17, 'Hồ Minh Quân',    'Kỹ sư phần mềm, từng đạt 29 điểm khối A1.', '3 năm luyện thi Toán, Lý và dạy tiếng Anh THCS.', 'FLEX', 2, 'TOAN:LUYEN_THI LY:LUYEN_THI ANH:THCS', 'HN-DD HN-HBT');

-- Stable ids: account ...0100 + n; admin ...0001 approved everything.
INSERT INTO tutor_profiles (account_id, full_name, bio, experience, teaching_mode, rank, status, submitted_at, reviewed_at, reviewed_by, rank_since, entry_rank2)
SELECT ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, full_name, bio, experience, mode, rank, 'APPROVED',
       now() - interval '60 days', now() - interval '59 days', '00000000-0000-0000-0000-000000000001', now() - interval '59 days', rank >= 2
FROM demo_tutors
ON CONFLICT (account_id) DO NOTHING;

INSERT INTO tutor_subjects (account_id, subject_code, level_code)
SELECT ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, split_part(s, ':', 1), split_part(s, ':', 2)
FROM demo_tutors, unnest(string_to_array(subjects, ' ')) AS s
ON CONFLICT DO NOTHING;

INSERT INTO tutor_areas (account_id, area_code)
SELECT ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, a
FROM demo_tutors, unnest(string_to_array(nullif(areas, ''), ' ')) AS a
ON CONFLICT DO NOTHING;

INSERT INTO approval_history (account_id, action, reason, actor_id, created_at)
SELECT ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, 'APPROVE', 'Dữ liệu demo', '00000000-0000-0000-0000-000000000001', now() - interval '59 days'
FROM demo_tutors d
WHERE NOT EXISTS (SELECT 1 FROM approval_history h WHERE h.account_id = ('00000000-0000-0000-0000-000000000' || (100 + d.n))::uuid);

-- P12: public only with an approved teaching video.
INSERT INTO tutor_videos (id, account_id, url, status, reviewed_by, reviewed_at)
SELECT md5('demo-video-' || n)::uuid, ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, 'https://www.youtube.com/watch?v=aqz-KE-bpKQ',
       'APPROVED', '00000000-0000-0000-0000-000000000001', now() - interval '59 days'
FROM demo_tutors
ON CONFLICT (id) DO NOTHING;

UPDATE tutor_videos v SET title = 'Bài giảng mẫu', subject_code = split_part(d.subjects, ':', 1),
       level_code = split_part(split_part(d.subjects, ' ', 1), ':', 2)
FROM demo_tutors d
WHERE v.id = md5('demo-video-' || d.n)::uuid AND v.title IS NULL;

-- Rank 2 and 3 tutors: checked degree and experience for every subject they teach.
WITH e AS (
    INSERT INTO tutor_evidence (account_id, kind, title, url, status, reviewed_by, reviewed_at)
    SELECT p.account_id, k.kind, k.title, 'https://drive.google.com/demo', 'APPROVED', '00000000-0000-0000-0000-000000000001', now() - interval '59 days'
    FROM demo_tutors d JOIN tutor_profiles p ON p.account_id = ('00000000-0000-0000-0000-000000000' || (100 + d.n))::uuid,
         LATERAL (VALUES ('DEGREE', split_part(d.bio, ',', 1)), ('EXPERIENCE', rtrim(d.experience, '.'))) AS k (kind, title)
    WHERE d.rank >= 2 AND NOT EXISTS (SELECT 1 FROM tutor_evidence x WHERE x.account_id = p.account_id)
    RETURNING id, account_id)
INSERT INTO evidence_subjects (evidence_id, subject_code, level_code)
SELECT e.id, s.subject_code, s.level_code FROM e JOIN tutor_subjects s ON s.account_id = e.account_id AND s.status = 'APPROVED';

-- EXP matching the rank: rank 2 = entry 1200 (as AdminProfileController grants), rank 3 = 3800.
INSERT INTO exp_ledger (id, tutor_id, source_key, type, points, reason, actor_id, occurred_at)
SELECT md5('demo-exp-' || n)::uuid, ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid, 'initial', 'INITIAL',
       CASE rank WHEN 3 THEN 3800 ELSE 1200 END, 'Dữ liệu demo', '00000000-0000-0000-0000-000000000001', now() - interval '59 days'
FROM demo_tutors
WHERE rank >= 2
ON CONFLICT (tutor_id, source_key) DO NOTHING;
DROP TABLE demo_tutors;
