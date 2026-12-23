-- VNPAY Sandbox as the way learners pay (TASK 7), and as a source of the daily comparison.
ALTER TABLE charges DROP CONSTRAINT charges_provider_check;
ALTER TABLE charges ADD CONSTRAINT charges_provider_check CHECK (provider IN ('PARTNER_MOCK', 'SEPAY_SANDBOX', 'VNPAY_SANDBOX'));

ALTER TABLE reconciliations DROP CONSTRAINT reconciliations_source_check;
ALTER TABLE reconciliations ADD CONSTRAINT reconciliations_source_check CHECK (source IN ('PARTNER', 'SEPAY', 'VNPAY', 'LEDGER'));
ALTER TABLE reconciliation_issues DROP CONSTRAINT reconciliation_issues_source_check;
ALTER TABLE reconciliation_issues ADD CONSTRAINT reconciliation_issues_source_check CHECK (source IN ('PARTNER', 'SEPAY', 'VNPAY', 'LEDGER'));
