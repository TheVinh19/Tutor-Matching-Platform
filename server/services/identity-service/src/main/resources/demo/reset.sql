-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM accounts WHERE id::text NOT LIKE '00000000-0000-0000-0000-%';
UPDATE accounts SET status = 'ACTIVE';
DELETE FROM learner_profiles;
DELETE FROM account_photos;
