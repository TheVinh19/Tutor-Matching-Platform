-- Demo reset (profile demo): back to the demo seed. Payment has no seed data. Run by POST .../internal/demo/reset and by
-- infra/postgres/clean-non-demo.ps1.
DELETE FROM charge_items;
DELETE FROM charges;
DELETE FROM webhook_events;
DELETE FROM outbox;
DELETE FROM processed_events;
