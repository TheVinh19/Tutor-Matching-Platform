-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM review_moderation WHERE review_id IN (SELECT id FROM reviews WHERE plan_id <> '10000000-0000-0000-0000-000000000001');
DELETE FROM reviews WHERE plan_id <> '10000000-0000-0000-0000-000000000001';
DELETE FROM exp_ledger WHERE NOT (tutor_id::text LIKE '00000000-0000-0000-0000-%' AND source_key = 'initial');
DELETE FROM tutor_stats;
DELETE FROM rank_decisions;
DELETE FROM tutor_profiles WHERE account_id::text NOT LIKE '00000000-0000-0000-0000-%';
