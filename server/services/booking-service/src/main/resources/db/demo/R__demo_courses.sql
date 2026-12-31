-- One course of three periods between learner1 and tutor3, Mon/Wed 19:00-21:00, and a renewal the tutor turned down.
-- Weeks are counted from the first run: the third period started last Monday. No money went through Lumi for these, like the seed plan
-- of R__demo_booking.sql. A renewal waiting for payment is not seeded: its hold would run out ten minutes after the start.
DROP TABLE IF EXISTS demo_periods;
CREATE TEMP TABLE demo_periods AS
SELECT ('10000000-0000-0000-0000-00000000001' || n)::uuid AS id, n,
       date_trunc('week', app_now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + (n - 3) * 28 - 7 AS starts
FROM generate_series(1, 4) AS n;

INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, note, status, payment_status, reject_reason, start_date, end_date, meet_link,
                   created_at, proposed_at, confirmed_at, closed_at, sessions_per_week, weeks, renewed_from, renewal_qualified_at)
SELECT id, '00000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000103', 'TOAN', 'THCS', 'ONLINE', '',
       CASE WHEN n < 3 THEN 'HOAN_TAT_NGHIA_VU' WHEN n = 3 THEN 'CONFIRMED' ELSE 'REJECTED' END,
       CASE WHEN n < 4 THEN 'PAYMENT_PENDING_MOCK' END,
       CASE WHEN n = 4 THEN 'Tháng sau tôi kín lịch buổi tối.' END,
       starts, starts + 27, CASE WHEN n < 4 THEN 'https://meet.google.com/demo-giasu-002' END,
       CASE WHEN n = 4 THEN app_now() - interval '2 days' ELSE starts - interval '5 days' END,
       CASE WHEN n < 4 THEN starts - interval '4 days' END,
       CASE WHEN n < 4 THEN starts - interval '4 days' END,
       CASE WHEN n < 3 THEN starts + interval '24 days' WHEN n = 4 THEN app_now() - interval '1 day' END,
       2, 4, CASE WHEN n > 1 THEN ('10000000-0000-0000-0000-00000000001' || (n - 1))::uuid END,
       -- The renewal counted when the period before it was completed.
       CASE WHEN n IN (2, 3) THEN starts - interval '4 days' END
FROM demo_periods ORDER BY n
ON CONFLICT (id) DO NOTHING;

INSERT INTO plan_preferred_slots (plan_id, day_of_week, start_time)
SELECT id, d, time '19:00' FROM demo_periods, unnest(ARRAY[1, 3]) AS d WHERE n = 4
ON CONFLICT DO NOTHING;

-- No conflict target: an hour that either of them already has is skipped instead of stopping the service from starting.
INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, meet_link, completed_at, confirmed_at)
SELECT gen_random_uuid(), s.id, '00000000-0000-0000-0000-000000000103', '00000000-0000-0000-0000-000000000004', s.at, s.at + interval '2 hours', s.at + interval '3 hours',
       CASE WHEN s.done THEN 'CONFIRMED' ELSE 'SCHEDULED' END, 'https://meet.google.com/demo-giasu-002',
       CASE WHEN s.done THEN s.at + interval '2 hours' END, CASE WHEN s.done THEN s.at + interval '3 hours' END
FROM (SELECT p.id, t.at, t.at + interval '3 hours' < app_now() AS done
      FROM demo_periods p, generate_series(0, 3) AS w, unnest(ARRAY[0, 2]) AS d,
           LATERAL (SELECT (p.starts + w * 7 + d + time '19:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS at) t
      WHERE p.n < 4 AND NOT EXISTS (SELECT 1 FROM sessions x WHERE x.plan_id = p.id)) s
ON CONFLICT DO NOTHING;
DROP TABLE demo_periods;
