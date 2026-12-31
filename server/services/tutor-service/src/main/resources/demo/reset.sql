-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM review_moderation WHERE review_id IN (SELECT id FROM reviews WHERE plan_id <> '10000000-0000-0000-0000-000000000001');
DELETE FROM reviews WHERE plan_id <> '10000000-0000-0000-0000-000000000001';
DELETE FROM exp_ledger WHERE NOT (tutor_id::text LIKE '00000000-0000-0000-0000-%' AND source_key = 'initial');
DELETE FROM tutor_stats;
DELETE FROM fraud_flags;
UPDATE reviews SET excluded = false WHERE excluded;
DELETE FROM outbox;
DELETE FROM rank_decisions;
-- The one of R__demo_z_revision.sql stays, whatever was decided about it.
DELETE FROM profile_revisions WHERE id IS DISTINCT FROM (SELECT min(id) FROM profile_revisions WHERE account_id = '00000000-0000-0000-0000-000000000104');
DELETE FROM tutor_profiles WHERE account_id::text NOT LIKE '00000000-0000-0000-0000-%';
DELETE FROM tutor_photos f WHERE NOT EXISTS (SELECT 1 FROM tutor_profiles p WHERE f.id IN (p.avatar_id, p.cover_id));
