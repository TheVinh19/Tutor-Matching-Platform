-- Weekly windows for the 15 extra demo tutors (ids ...0103..0117, profiles in tutor-service R__demo_tutors.sql).
-- Spread over mornings, afternoons, evenings and weekends. Format per window: day/start/end (1 = Monday).
-- Seeded only for a tutor with no windows yet, so edits made in the calendar editor are never doubled.
DROP TABLE IF EXISTS demo_tutor_windows;
CREATE TEMP TABLE demo_tutor_windows (n int, mode text, windows text);
INSERT INTO demo_tutor_windows VALUES
 (3,  'FLEX',    '1/17:30/21:30 3/17:30/21:30 5/17:30/21:30 6/08:00/11:00 7/08:00/11:00'),
 (4,  'ONLINE',  '1/18:00/22:00 2/18:00/22:00 3/18:00/22:00 4/18:00/22:00 5/18:00/22:00'),
 (5,  'FLEX',    '2/14:00/17:00 4/14:00/17:00 6/08:00/12:00 6/14:00/18:00 7/14:00/18:00'),
 (6,  'OFFLINE', '1/08:00/11:00 3/08:00/11:00 5/08:00/11:00 7/09:00/12:00'),
 (7,  'FLEX',    '1/19:00/22:00 2/19:00/22:00 4/19:00/22:00 6/13:00/17:00 7/13:00/17:00'),
 (8,  'FLEX',    '2/08:00/12:00 4/08:00/12:00 6/08:00/12:00 3/18:00/21:00 5/18:00/21:00'),
 (9,  'ONLINE',  '1/13:00/17:00 2/13:00/17:00 3/13:00/17:00 4/13:00/17:00 5/13:00/17:00'),
 (10, 'FLEX',    '6/08:00/12:00 6/18:00/22:00 7/08:00/12:00 7/18:00/22:00 3/19:00/22:00'),
 (11, 'ONLINE',  '1/08:00/10:00 2/08:00/10:00 3/08:00/10:00 4/08:00/10:00 5/08:00/10:00 6/19:00/21:00'),
 (12, 'FLEX',    '2/17:00/20:00 4/17:00/20:00 6/14:00/17:00 7/09:00/12:00'),
 (13, 'OFFLINE', '1/14:00/16:30 3/14:00/16:30 5/14:00/16:30 6/18:00/21:00 7/18:00/21:00'),
 (14, 'OFFLINE', '1/16:00/19:00 2/16:00/19:00 3/16:00/19:00 4/16:00/19:00 5/16:00/19:00 6/09:00/11:00'),
 (15, 'ONLINE',  '1/19:30/21:30 3/19:30/21:30 5/19:30/21:30 7/14:00/18:00'),
 (16, 'FLEX',    '2/08:00/11:00 4/08:00/11:00 6/13:00/17:00 7/13:00/17:00 5/18:00/22:00'),
 (17, 'FLEX',    '1/18:00/22:00 3/18:00/22:00 5/18:00/22:00 6/08:00/12:00 7/08:00/12:00 7/14:00/18:00');

INSERT INTO availability_slots (id, tutor_id, day_of_week, start_time, end_time, mode, effective_from)
SELECT md5('demo-slot-' || d.n || '-' || w)::uuid, ('00000000-0000-0000-0000-000000000' || (100 + d.n))::uuid,
       split_part(w, '/', 1)::smallint, split_part(w, '/', 2)::time, split_part(w, '/', 3)::time, d.mode, current_date - 30
FROM demo_tutor_windows d, unnest(string_to_array(d.windows, ' ')) AS w
WHERE NOT EXISTS (SELECT 1 FROM availability_slots s WHERE s.tutor_id = ('00000000-0000-0000-0000-000000000' || (100 + d.n))::uuid);

DROP TABLE demo_tutor_windows;
