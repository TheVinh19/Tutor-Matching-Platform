-- SePay Sandbox as a second way to pay (spec 2026-12-10, mục 3).
ALTER TABLE charges DROP CONSTRAINT charges_provider_check;
ALTER TABLE charges ADD CONSTRAINT charges_provider_check CHECK (provider IN ('PARTNER_MOCK', 'SEPAY_SANDBOX'));

-- The bank's own reference. SePay numbers one transfer differently in its webhook and in its API; this is what both have in common.
ALTER TABLE receipts ADD COLUMN reference text NOT NULL DEFAULT '';

-- SePay runs on real time: no new SePay invoice from the moment a clock jump is announced until it has reached this service.
ALTER TABLE demo_clock ADD COLUMN sepay_blocked_until timestamptz;
