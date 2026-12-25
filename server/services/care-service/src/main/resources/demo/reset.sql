-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
-- FAQ seed rows (V2/V3) use ids 10000000-0000-0000-0000-*, seed requests 10000000-0000-0000-0000-0000000001*.
DELETE FROM ticket_ratings;
DELETE FROM ticket_files;
DELETE FROM support_access_log;
DELETE FROM ticket_events;
DELETE FROM ticket_messages;
DELETE FROM faq_gaps;
DELETE FROM care_tier_history;
DELETE FROM care_tiers;
DELETE FROM care_tasks;
DELETE FROM care_contacts;
DELETE FROM contact_views;
DELETE FROM faqs WHERE id::text NOT LIKE '10000000-0000-0000-0000-%';
UPDATE faqs SET status = 'PUBLISHED' WHERE status <> 'PUBLISHED';
DELETE FROM tickets;
DELETE FROM support_staff;
DELETE FROM processed_events;
-- now(), not app_now(): the reset also puts the clock back to real time.
SELECT demo_support_seed(now());
