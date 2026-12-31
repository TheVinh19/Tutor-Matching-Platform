-- Many rows for measuring, only for the throwaway stack lumi-e2e: 2,000 tutors, 20,500 periods and 164,000 lessons.
-- tutor1 gets 500 periods and learner1 is in 100 of them. "Đặt lại demo" removes everything again.
--   docker exec -i lumi-e2e-postgres-1 psql -U postgres -v ON_ERROR_STOP=1 < infra/demo/load-data.sql
\c tutor_db
BEGIN;
INSERT INTO tutor_profiles (account_id, full_name, bio, teaching_mode, status, submitted_at, reviewed_at, origin_lat, origin_lng, origin_ward, origin_province, travel_radius_km)
SELECT md5('tutor' || i)::uuid, 'Gia sư đo tải ' || i, repeat('Dạy theo năng lực từng học sinh. ', 10), 'FLEX',
       CASE WHEN i <= 300 THEN 'PENDING' WHEN i <= 350 THEN 'REJECTED' ELSE 'APPROVED' END, app_now() - i * interval '1 hour', CASE WHEN i > 300 THEN app_now() END,
       20.9 + (i % 100) * 0.002, 105.7 + (i % 90) * 0.002, 'Phường Hoàn Kiếm', 'Hà Nội', 10
FROM generate_series(1, 2000) i;
INSERT INTO tutor_subjects (account_id, subject_code, level_code, status)
SELECT md5('tutor' || i)::uuid, s, 'THPT', CASE WHEN i <= 300 THEN 'PENDING' ELSE 'APPROVED' END FROM generate_series(1, 2000) i, unnest(ARRAY['TOAN', 'LY']) s;
INSERT INTO tutor_videos (id, account_id, url, title, subject_code, level_code, status)
SELECT gen_random_uuid(), md5('tutor' || i)::uuid, 'https://www.youtube.com/watch?v=dQw4w9WgXcQ', 'Bài giảng mẫu', 'TOAN', 'THPT', 'APPROVED' FROM generate_series(301, 2000) i;
COMMIT;
\c learning_db
BEGIN;
-- One weekly time for each period of a tutor, so no two lessons of anybody meet.
INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at, closed_at, sessions_per_week, weeks, tutor_rank, learner_name, created_at)
SELECT md5('plan' || p)::uuid, md5('learner' || p % 2500)::uuid, md5('tutor' || p % 2000 + 1)::uuid, 'TOAN', 'THPT', 'ONLINE', 'HOAN_TAT_NGHIA_VU', 'PAID',
       current_date - 140, current_date - 80, app_now() - interval '141 days', app_now() - interval '70 days', 1, 8, 1, 'Học viên ' || p % 2500, app_now() - interval '142 days'
FROM generate_series(0, 19999) p;
INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, completed_at, confirmed_at, started_at, price, mode)
SELECT md5('session' || p || '-' || w)::uuid, md5('plan' || p)::uuid, md5('tutor' || p % 2000 + 1)::uuid, md5('learner' || p % 2500)::uuid, t, t + interval '2 hours', t + interval '3 hours',
       'CONFIRMED', t + interval '2 hours', t + interval '3 hours', t, 200000, 'ONLINE'
FROM generate_series(0, 19999) p, generate_series(0, 7) w,
     LATERAL (SELECT ((current_date - 140 + w * 7 + (p / 2000) % 7) + make_interval(hours => 8 + 4 * ((p / 2000) / 7))) AT TIME ZONE 'Asia/Ho_Chi_Minh' AS t) x;
-- tutor1: four lessons a day, two days for each period; the last 20 are still to come.
CREATE TEMP TABLE big AS
SELECT q, md5('big' || q)::uuid AS id, CASE WHEN q > 400 THEN '00000000-0000-0000-0000-000000000004'::uuid ELSE md5('learner' || q)::uuid END AS learner,
       CASE WHEN q > 480 THEN current_date + 60 + (q - 480) * 2 ELSE current_date - 200 - (480 - q) * 2 END AS day, q > 480 AS ahead
FROM generate_series(1, 500) q;
INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at, closed_at, sessions_per_week, weeks, tutor_rank, learner_name, created_at)
SELECT id, learner, '00000000-0000-0000-0000-000000000002', 'TOAN', 'THPT', 'ONLINE', CASE WHEN ahead THEN 'CONFIRMED' ELSE 'HOAN_TAT_NGHIA_VU' END, 'PAID', day, day + 6,
       app_now(), CASE WHEN NOT ahead THEN day + 20 END, 7, 1, 1, 'Học viên đo tải ' || q, CASE WHEN ahead THEN app_now() ELSE day - 5 END
FROM big;
INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, completed_at, confirmed_at, price, mode)
SELECT md5('big' || q || '-' || n)::uuid, id, '00000000-0000-0000-0000-000000000002', learner, t, t + interval '2 hours', t + interval '3 hours',
       CASE WHEN ahead THEN 'SCHEDULED' ELSE 'CONFIRMED' END, CASE WHEN NOT ahead THEN t + interval '2 hours' END, CASE WHEN NOT ahead THEN t + interval '3 hours' END, 200000, 'ONLINE'
FROM big, generate_series(0, 7) n, LATERAL (SELECT ((day + n / 4) + make_interval(hours => 8 + 3 * (n % 4))) AT TIME ZONE 'Asia/Ho_Chi_Minh' AS t) x;
COMMIT;
ANALYZE;
