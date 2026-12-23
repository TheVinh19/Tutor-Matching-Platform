-- 40 more tutors (tutor18..tutor57@demo.giasu.vn, ids ...0118..0157 from identity DemoAccountSeeder) to build and try search on.
-- 18..52 are public. 53..57 must never be found: pending, rejected, draft, no video, video not approved yet.
-- Weekly windows live in booking-service R__demo_tutor_slots.sql. Only written for a tutor with no profile yet, so later edits stay.
DROP TABLE IF EXISTS demo_tutors;
CREATE TEMP TABLE demo_tutors (n int, full_name text, bio text, experience text, mode text, rank int, subjects text, areas text, exp int,
                               status text DEFAULT 'APPROVED', video text DEFAULT 'APPROVED', id uuid);
INSERT INTO demo_tutors VALUES
 -- Two people with one name.
 (18, 'Nguyễn Minh Anh',      'Sinh viên năm 2 ĐH Ngoại thương, IELTS 7.5, phát âm chuẩn giọng Mỹ.', '1 năm kèm tiếng Anh cho học sinh tiểu học và THCS.', 'ONLINE', 1, 'ANH:TIEU_HOC ANH:THCS', '', NULL),
 (19, 'Nguyễn Minh Anh',      'Cử nhân Sư phạm Toán, chuyên lấy lại gốc cho học sinh mất căn bản.', '3 năm dạy Toán THCS, ôn thi vào lớp 10.', 'OFFLINE', 2, 'TOAN:THCS', 'HCM-Q1 HCM-Q3 HCM-BT', 1350),
 (20, 'Trần Quốc Bảo',        'Tiến sĩ Toán học, giảng viên ĐH Khoa học Tự nhiên Hà Nội.', '12 năm luyện thi đại học và bồi dưỡng học sinh giỏi Toán.', 'FLEX', 3, 'TOAN:THPT TOAN:LUYEN_THI', 'HN-CG HN-DD HN-HBT', 5200),
 (21, 'Lê Thị Hồng Nhung',    'Cử nhân Giáo dục tiểu học, luyện chữ đẹp và tập đọc cho bé vào lớp 1.', '6 năm chủ nhiệm lớp 1 và lớp 2.', 'OFFLINE', 2, 'TOAN:TIEU_HOC VAN:TIEU_HOC', 'HCM-BT', 1500),
 (22, 'Phạm Gia Huy',         'Sinh viên năm 3 ĐH Bách khoa TP.HCM, ngành Điện tử.', '2 năm dạy kèm Toán, Lý cho học sinh trung bình khá.', 'FLEX', 1, 'TOAN:THCS TOAN:THPT LY:THCS LY:THPT', 'HCM-Q3', 400),
 (23, 'Võ Thị Kim Ngân',      'Cử nhân Hóa học, dạy bằng sơ đồ tư duy và thí nghiệm ảo.', '5 năm dạy Hóa online, luyện đề khối A và B.', 'ONLINE', 2, 'HOA:THCS HOA:THPT HOA:LUYEN_THI', '', 1800),
 (24, 'Hoàng Thị Thu Trang',  'Thạc sĩ Ngôn ngữ học, giáo viên Ngữ văn trường THPT chuyên.', '9 năm luyện thi Văn khối C và D.', 'OFFLINE', 3, 'VAN:THPT VAN:LUYEN_THI', 'HN-DD HN-HBT', 3600),
 (25, 'Huỳnh Tấn Phát',       'Cử nhân Sư phạm Địa lý, thích dạy qua bản đồ và phim tài liệu.', '3 năm dạy Địa tại nhà, ôn thi khối C.', 'OFFLINE', 1, 'DIA:THCS DIA:THPT DIA:LUYEN_THI', 'HCM-Q1 HCM-BT', 900),
 (26, 'Đỗ Thị Thanh Hương',   'Thạc sĩ Sinh học, nghiên cứu viên phòng thí nghiệm di truyền.', '6 năm luyện thi khối B, chuyên phần di truyền.', 'FLEX', 2, 'SINH:THPT SINH:LUYEN_THI HOA:LUYEN_THI', 'HN-CG', 2400),
 (27, 'Nguyễn Hữu Thắng',     'Sinh viên năm 1 ĐH Bách khoa Hà Nội, thủ khoa đầu vào khối A00.', 'Chưa đi dạy, vừa thi đại học xong nên nắm chắc đề mới.', 'ONLINE', 1, 'TOAN:LUYEN_THI LY:LUYEN_THI HOA:LUYEN_THI', '', NULL),
 (28, 'Bùi Quang Minh',       'Cử nhân Lịch sử, hướng dẫn viên bảo tàng cuối tuần.', '4 năm dạy Sử THCS, THPT và ôn thi khối C.', 'OFFLINE', 2, 'SU:THCS SU:THPT SU:LUYEN_THI', 'HCM-Q1 HCM-Q3', 1250),
 (29, 'Dương Khánh Vân',      'Chứng chỉ CELTA, IELTS 8.5, từng sống 10 năm ở Úc.', '8 năm dạy tiếng Anh giao tiếp, IELTS và ôn thi đại học.', 'FLEX', 3, 'ANH:TIEU_HOC ANH:THCS ANH:THPT ANH:LUYEN_THI', 'HCM-Q1 HCM-Q3 HCM-BT', 4700),
 (30, 'Phan Văn Đức',         'Cử nhân Sư phạm Vật lý, giáo viên THPT đã nghỉ hưu.', '30 năm đứng lớp, nhiều học sinh đạt giải cấp thành phố.', 'OFFLINE', 3, 'LY:THCS LY:THPT LY:LUYEN_THI', 'HN-HBT', 5000),
 (31, 'Ngô Bảo Trâm',         'Sinh viên năm 2 ĐH Sư phạm TP.HCM, ngành Giáo dục đặc biệt.', '1 năm hỗ trợ học sinh tiểu học khó tập trung, tiếp thu chậm.', 'FLEX', 1, 'TOAN:TIEU_HOC VAN:TIEU_HOC', 'HCM-Q3', 200),
 (32, 'Vương Đình Khoa',      'Kỹ sư Hóa dầu, ĐH Bách khoa Hà Nội.', '4 năm dạy kèm Hóa, Lý THPT vào buổi tối.', 'OFFLINE', 2, 'HOA:THPT HOA:LUYEN_THI LY:THPT', 'HN-CG HN-DD', 1700),
 (33, 'Trương Mỹ Duyên',      'Cử nhân Sư phạm Sinh học, giảng chậm và dễ hiểu.', '2 năm kèm Sinh cho học sinh THCS, THPT.', 'OFFLINE', 1, 'SINH:THCS SINH:THPT', 'HN-HBT HN-DD', 600),
 (34, 'Lâm Chí Thành',        'Cử nhân Sư phạm Toán Tin, dạy toàn thời gian.', '7 năm dạy Toán online từ lớp 1 đến lớp 12.', 'ONLINE', 2, 'TOAN:TIEU_HOC TOAN:THCS TOAN:THPT TOAN:LUYEN_THI', '', 3100),
 (35, 'Tạ Thị Bích Phượng',   'Cử nhân Sư phạm Ngữ văn, giáo viên THCS công lập.', '5 năm ôn thi Văn vào lớp 10.', 'OFFLINE', 2, 'VAN:THCS', 'HN-CG', 2000),
 (36, 'Đoàn Nhật Nam',        'Sinh viên năm 3 Học viện Ngoại giao, đạt 28,5 điểm khối C00.', '1 năm ôn thi Sử, Địa và tiếng Anh THPT.', 'FLEX', 1, 'SU:THPT SU:LUYEN_THI DIA:THPT DIA:LUYEN_THI ANH:THPT', 'HN-DD', NULL),
 (37, 'Hà Thùy Linh',         'Thạc sĩ Giáo dục tiểu học, soạn giả sách bài tập.', '10 năm dạy Toán, Tiếng Việt, tiếng Anh tiểu học.', 'ONLINE', 3, 'TOAN:TIEU_HOC VAN:TIEU_HOC ANH:TIEU_HOC', '', 4100),
 (38, 'Châu Ngọc Hân',        'Bác sĩ đa khoa, ĐH Y Dược TP.HCM.', '3 năm luyện thi khối B tại nhà.', 'OFFLINE', 2, 'SINH:THCS SINH:THPT SINH:LUYEN_THI HOA:THCS HOA:THPT', 'HCM-BT HCM-Q3', 1400),
 (39, 'Quách Tuấn Kiệt',      'Cử nhân Vật lý, làm video khoa học trên mạng.', '2 năm dạy Lý online theo nhóm nhỏ.', 'ONLINE', 1, 'LY:THCS LY:THPT LY:LUYEN_THI', '', 1100),
 (40, 'Lương Thị Ánh Tuyết',  'Cử nhân Sư phạm Địa lý, giáo viên trường THCS.', '5 năm dạy Địa, Sử THCS và ôn học sinh giỏi.', 'OFFLINE', 2, 'DIA:THCS DIA:THPT SU:THCS', 'HN-CG HN-DD', 1600),
 (41, 'Nguyễn Thị Ngọc Ánh',  'Cử nhân Sư phạm tiếng Anh, TOEIC 950.', '2 năm dạy ngữ pháp và luyện đề THCS, THPT.', 'OFFLINE', 1, 'ANH:THCS ANH:THPT ANH:LUYEN_THI', 'HN-HBT HN-DD', 700),
 (42, 'Trần Đăng Khoa',       'Huy chương Đồng Olympic Toán quốc tế, học sinh giỏi quốc gia ba năm liền.', '6 năm bồi dưỡng đội tuyển học sinh giỏi, thi vào trường chuyên.', 'ONLINE', 3, 'TOAN:THCS TOAN:THPT TOAN:LUYEN_THI', '', 4400),
 (43, 'Đặng Thị Mỹ Linh',     'Sinh viên năm 4 ĐH Khoa học Xã hội và Nhân văn TP.HCM.', '2 năm ôn thi khối C: Văn, Sử, Địa.', 'FLEX', 1, 'VAN:THCS VAN:THPT VAN:LUYEN_THI SU:THPT DIA:THPT', 'HCM-BT', NULL),
 (44, 'Vũ Hoàng Long',        'Cử nhân Sư phạm Khoa học tự nhiên, dạy liên môn.', '6 năm dạy Toán, Lý, Hóa, Sinh THCS.', 'OFFLINE', 2, 'TOAN:THCS LY:THCS HOA:THCS SINH:THCS', 'HN-CG HN-DD HN-HBT', 2800),
 (45, 'Bạch Thanh Thảo',      'Chứng chỉ TESOL, giáo viên trường quốc tế, dạy song ngữ Anh - Việt.', '7 năm dạy Toán và tiếng Anh theo chương trình Cambridge.', 'FLEX', 3, 'TOAN:TIEU_HOC ANH:TIEU_HOC ANH:THCS', 'HN-CG', 3900),
 (46, 'Kiều Đức Mạnh',        'Sinh viên năm 3 ĐH Kinh tế Quốc dân, vui tính, gần gũi.', '1 năm kèm bài tập về nhà Toán, Văn, Anh THCS.', 'FLEX', 1, 'TOAN:THCS VAN:THCS ANH:THCS', 'HN-HBT', 100),
 -- As little text as people get away with, then as much.
 (47, 'Nguyễn An',            'Dạy Toán.', '1 năm.', 'ONLINE', 1, 'TOAN:THCS', '', NULL),
 (48, 'Phùng Thị Diệu Hiền',  'Thạc sĩ Địa lý học, giáo viên THPT chuyên và tác giả nhiều bộ đề ôn thi. Mỗi buổi học gồm ôn kiến thức cũ, giảng bài mới bằng sơ đồ, luyện Atlat và chữa đề. Học sinh nhận nhận xét sau từng buổi, phụ huynh nhận báo cáo mỗi tháng. Phù hợp với bạn cần tăng điểm nhanh trong ba tháng cuối trước kỳ thi.', '11 năm luyện thi Sử, Địa khối C. Nhiều học sinh đạt từ 9 điểm.', 'ONLINE', 3, 'DIA:THPT DIA:LUYEN_THI SU:THPT SU:LUYEN_THI', '', 3500),
 (49, 'Tôn Nữ Hoài Thương',   'Cử nhân Ngữ văn, ĐH Sư phạm Huế.', '4 năm dạy Văn online mọi cấp.', 'ONLINE', 2, 'VAN:TIEU_HOC VAN:THCS VAN:THPT VAN:LUYEN_THI', '', 1200),
 (50, 'Mạc Thế Vinh',         'Kỹ sư phần mềm, thường xuyên đi lại giữa Hà Nội và TP.HCM.', '3 năm dạy Toán, Lý, Anh THPT, giải bài bằng lập trình.', 'FLEX', 2, 'TOAN:THPT LY:THPT ANH:THPT', 'HN-CG HCM-Q1', 2100),
 -- Maths waits for a decision (below): found by Hóa and Sinh only.
 (51, 'Lê Hoàng Yến Nhi',     'Sinh viên năm 3 ĐH Y Dược TP.HCM.', '1 năm kèm Hóa, Sinh THCS.', 'OFFLINE', 1, 'HOA:THCS SINH:THCS', 'HCM-Q1', 300),
 -- Public, but declares no free time.
 (52, 'Tăng Vĩnh Phúc',       'Thạc sĩ Vật lý, đang kín lịch.', '8 năm luyện thi Lý và Toán tại TP.HCM.', 'OFFLINE', 3, 'LY:THCS LY:THPT LY:LUYEN_THI TOAN:LUYEN_THI', 'HCM-Q1 HCM-Q3', 4900);
INSERT INTO demo_tutors VALUES
 (53, 'Đào Văn Phú',          'Cử nhân Toán ứng dụng.', '2 năm dạy Toán THPT.', 'FLEX', 1, 'TOAN:THPT TOAN:LUYEN_THI', 'HN-DD', NULL, 'PENDING', 'PENDING'),
 (54, 'Cung Thị Lệ',          'Sinh viên ngành Ngôn ngữ Anh.', '6 tháng dạy tiếng Anh.', 'ONLINE', 1, 'ANH:THCS', '', NULL, 'REJECTED', NULL),
 (55, 'Thái Bình An',         'Đang bổ sung giới thiệu.', '', 'OFFLINE', 1, 'HOA:THPT', 'HCM-BT', NULL, 'DRAFT', NULL),
 (56, 'Nghiêm Xuân Hòa',      'Cử nhân Sư phạm Hóa học.', '3 năm dạy Hóa THPT.', 'FLEX', 1, 'HOA:THPT', 'HN-CG', NULL, 'APPROVED', NULL),
 (57, 'Âu Dương Mẫn',         'Cử nhân Sinh học.', '2 năm dạy Sinh THPT.', 'ONLINE', 1, 'SINH:THPT', '', NULL, 'APPROVED', 'PENDING');
UPDATE demo_tutors SET id = ('00000000-0000-0000-0000-000000000' || (100 + n))::uuid;
DELETE FROM demo_tutors d USING tutor_profiles p WHERE p.account_id = d.id;

INSERT INTO tutor_profiles (account_id, full_name, bio, experience, teaching_mode, rank, status, reject_reason, submitted_at, reviewed_at, reviewed_by, rank_since, entry_rank2)
SELECT id, full_name, bio, experience, mode, rank, status, CASE status WHEN 'REJECTED' THEN 'Thiếu minh chứng trình độ tiếng Anh' END,
       CASE WHEN status <> 'DRAFT' THEN now() - interval '1 day' * (n + 1) END,
       CASE WHEN status IN ('APPROVED', 'REJECTED') THEN now() - interval '1 day' * n END,
       CASE WHEN status IN ('APPROVED', 'REJECTED') THEN '00000000-0000-0000-0000-000000000001'::uuid END,
       CASE status WHEN 'APPROVED' THEN now() - interval '1 day' * n END, rank >= 2
FROM demo_tutors;

INSERT INTO tutor_subjects (account_id, subject_code, level_code, status)
SELECT id, split_part(s, ':', 1), split_part(s, ':', 2), CASE status WHEN 'APPROVED' THEN 'APPROVED' ELSE 'PENDING' END
FROM demo_tutors, unnest(string_to_array(subjects, ' ')) AS s;
INSERT INTO tutor_subjects (account_id, subject_code, level_code, status) SELECT id, 'TOAN', 'THCS', 'PENDING' FROM demo_tutors WHERE n = 51;

INSERT INTO tutor_areas (account_id, area_code)
SELECT id, a FROM demo_tutors, unnest(string_to_array(nullif(areas, ''), ' ')) AS a;

INSERT INTO approval_history (account_id, action, reason, actor_id, created_at)
SELECT id, 'SUBMIT', NULL, id, now() - interval '1 day' * (n + 1) FROM demo_tutors WHERE status <> 'DRAFT'
UNION ALL
SELECT id, CASE status WHEN 'APPROVED' THEN 'APPROVE' ELSE 'REJECT' END,
       CASE status WHEN 'APPROVED' THEN 'Dữ liệu demo' ELSE 'Thiếu minh chứng trình độ tiếng Anh' END, '00000000-0000-0000-0000-000000000001', now() - interval '1 day' * n
FROM demo_tutors WHERE status IN ('APPROVED', 'REJECTED');

INSERT INTO tutor_videos (id, account_id, url, title, subject_code, level_code, status, reviewed_by, reviewed_at)
SELECT md5('demo-video-' || n)::uuid, id, 'https://www.youtube.com/watch?v=aqz-KE-bpKQ', 'Bài giảng mẫu', split_part(subjects, ':', 1),
       split_part(split_part(subjects, ' ', 1), ':', 2), video,
       CASE video WHEN 'APPROVED' THEN '00000000-0000-0000-0000-000000000001'::uuid END, CASE video WHEN 'APPROVED' THEN now() - interval '1 day' * n END
FROM demo_tutors WHERE video IS NOT NULL;

-- Rank 2 and 3: checked degree and experience for every subject they teach.
WITH e AS (
    INSERT INTO tutor_evidence (account_id, kind, title, url, status, reviewed_by, reviewed_at)
    SELECT d.id, k.kind, k.title, 'https://drive.google.com/demo', 'APPROVED', '00000000-0000-0000-0000-000000000001', now() - interval '1 day' * d.n
    FROM demo_tutors d, LATERAL (VALUES ('DEGREE', split_part(d.bio, ',', 1)), ('EXPERIENCE', rtrim(d.experience, '.'))) AS k (kind, title)
    WHERE d.rank >= 2
    RETURNING id, account_id)
INSERT INTO evidence_subjects (evidence_id, subject_code)
SELECT DISTINCT e.id, s.subject_code FROM e JOIN tutor_subjects s ON s.account_id = e.account_id;

INSERT INTO exp_ledger (id, tutor_id, source_key, type, points, reason, actor_id, occurred_at)
SELECT md5('demo-exp-' || n)::uuid, id, 'initial', 'INITIAL', exp, 'Dữ liệu demo', '00000000-0000-0000-0000-000000000001', now() - interval '1 day' * n
FROM demo_tutors WHERE exp IS NOT NULL;
DROP TABLE demo_tutors;
