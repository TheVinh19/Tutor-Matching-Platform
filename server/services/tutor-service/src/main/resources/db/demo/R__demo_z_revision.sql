-- Named to run after the profiles. tutor4 has sent an edit of the approved profile: the admin has one to compare from the start. Once decided it does not come back.
INSERT INTO profile_revisions (account_id, full_name, bio, experience, education, teaching_method, headline)
SELECT account_id, full_name, bio, experience, 'Cử nhân Ngôn ngữ Anh', 'Mỗi buổi 30 phút nói, 30 phút sửa bài viết, phần còn lại luyện đề theo mục tiêu.',
    'Gia sư Tiếng Anh, luyện nói và viết theo mục tiêu'
FROM tutor_profiles p WHERE account_id = '00000000-0000-0000-0000-000000000104' AND status = 'APPROVED'
    AND NOT EXISTS (SELECT 1 FROM profile_revisions r WHERE r.account_id = p.account_id);
-- tutor1 has the whole top of a profile to show.
UPDATE tutor_profiles SET headline = 'Gia sư Toán, luyện thi vào 10 và THPT', teaching_since = 2023
WHERE account_id = '00000000-0000-0000-0000-000000000002' AND headline = '' AND teaching_since IS NULL;
