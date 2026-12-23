-- Demo reset (profile demo): back to the demo seed. The only seed, the PayPal accounts, comes back with DemoPaypalAccounts. Run by POST .../internal/demo/reset and by
-- infra/postgres/clean-non-demo.ps1. TRUNCATE because ledger_entries refuses DELETE.
TRUNCATE reconciliations, reconciliation_issues, recovery_entries, recoveries, payout_lines, payouts, payout_batches, tutor_payout_accounts, learner_refund_accounts, outcomes, ledger_entries, refunds, session_funds, receipts, charge_items, charges, charges_legacy, webhook_events, outbox, processed_events;
-- Written in demo time, which the reset leaves.
UPDATE demo_clock SET sepay_blocked_until = NULL;
DELETE FROM fee_settings WHERE old_percent IS NOT NULL;
