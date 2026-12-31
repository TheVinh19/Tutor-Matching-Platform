-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM notifications WHERE recipient_id::text NOT LIKE '00000000-0000-0000-0000-%'
    OR (ref_id IS NOT NULL AND ref_id <> '10000000-0000-0000-0000-000000000001');
DELETE FROM outbox;
DELETE FROM processed_events;
