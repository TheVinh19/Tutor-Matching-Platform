-- Demo reset (profile demo): back to the demo seed. Payment has no seed data. Run by POST .../internal/demo/reset and by
-- infra/postgres/clean-non-demo.ps1. TRUNCATE because ledger_entries refuses DELETE.
TRUNCATE ledger_entries, refunds, session_funds, receipts, charge_items, charges, charges_legacy, webhook_events, outbox, processed_events;
