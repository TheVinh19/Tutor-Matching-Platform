-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM accounts WHERE id::text NOT LIKE '00000000-0000-0000-0000-%';
UPDATE accounts SET status = 'ACTIVE';
DELETE FROM learner_profiles;
DELETE FROM account_photos;
DELETE FROM saved_addresses;
INSERT INTO saved_addresses (id, account_id, name, line, detail, ward, province, lat, lng, is_default) VALUES
    ('20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000004', 'Nhà', '144 Xuân Thủy', 'Gọi trước khi tới', 'Cầu Giấy', 'Hà Nội', 21.036800, 105.782300, true),
    ('20000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000004', 'Nhà bà', '1 Tràng Thi', '', 'Hoàn Kiếm', 'Hà Nội', 21.028600, 105.848000, false);
