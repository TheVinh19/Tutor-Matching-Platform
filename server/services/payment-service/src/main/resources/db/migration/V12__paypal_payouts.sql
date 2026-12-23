-- PayPal Sandbox payouts (docs/mock-contract.md): bank_code 'PAYPAL' means account_no is the tutor's PayPal email (127 characters at most there).
ALTER TABLE tutor_payout_accounts ALTER COLUMN account_no TYPE varchar(127);
ALTER TABLE payouts
    ALTER COLUMN account_no TYPE varchar(127),
    -- What the order is known by at PayPal, and what was sent: PayPal has no VND. Empty for the mock partner.
    ADD COLUMN paypal_batch varchar(64),
    ADD COLUMN usd numeric(12, 2);
