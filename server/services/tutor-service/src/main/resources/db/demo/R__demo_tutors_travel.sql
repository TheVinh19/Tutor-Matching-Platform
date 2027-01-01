-- Where the demo tutors who teach in person set out from: the centre of the first district they were given, a little apart from each other.
-- Only demo accounts, and only while they have no range yet, so later edits stay. Runs after R__demo_tutors*.sql by its name.
UPDATE tutor_profiles p
SET origin_lat = d.lat + (d.n % 7 - 3) * 0.003, origin_lng = d.lng + (d.n % 5 - 2) * 0.003,
    origin_ward = d.ward, origin_province = d.province, travel_radius_km = 4 + d.n % 7
FROM (SELECT DISTINCT ON (a.account_id) a.account_id, right(a.account_id::text, 3)::int AS n, c.*
      FROM tutor_areas a JOIN (VALUES
          ('HN-CG', 21.0362, 105.7906, 'Cầu Giấy', 'Hà Nội'),
          ('HN-DD', 21.0181, 105.8297, 'Đống Đa', 'Hà Nội'),
          ('HN-HBT', 21.0060, 105.8570, 'Hai Bà Trưng', 'Hà Nội'),
          ('HCM-Q1', 10.7757, 106.7004, 'Sài Gòn', 'TP. Hồ Chí Minh'),
          ('HCM-Q3', 10.7793, 106.6870, 'Xuân Hòa', 'TP. Hồ Chí Minh'),
          ('HCM-BT', 10.8106, 106.7091, 'Bình Thạnh', 'TP. Hồ Chí Minh')) c (code, lat, lng, ward, province) ON c.code = a.area_code
      WHERE a.account_id::text LIKE '00000000-0000-0000-0000-000000000%'
      ORDER BY a.account_id, a.area_code) d
WHERE p.account_id = d.account_id AND p.teaching_mode <> 'ONLINE' AND p.travel_radius_km IS NULL;
