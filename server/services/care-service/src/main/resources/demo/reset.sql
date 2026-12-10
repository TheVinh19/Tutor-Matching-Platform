-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
-- FAQ seed rows (V2/V3) use ids 10000000-0000-0000-0000-*.
DELETE FROM ticket_messages;
DELETE FROM faq_gaps;
DELETE FROM care_tier_history;
DELETE FROM care_tiers;
DELETE FROM care_tasks;
DELETE FROM care_contacts;
DELETE FROM contact_views;
DELETE FROM faqs WHERE id::text NOT LIKE '10000000-0000-0000-0000-%';
DELETE FROM tickets;
