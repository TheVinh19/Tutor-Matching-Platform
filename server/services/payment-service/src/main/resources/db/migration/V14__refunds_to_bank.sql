-- Refunds may also go to a bank account of the learner, through the mock partner. As for tutors, bank_code 'PAYPAL' means account_no is a PayPal email.
ALTER TABLE learner_refund_accounts RENAME COLUMN paypal_email TO account_no;
ALTER TABLE learner_refund_accounts
    ADD COLUMN bank_code varchar(16) NOT NULL DEFAULT 'PAYPAL',
    ADD COLUMN holder varchar(100) NOT NULL DEFAULT '';
ALTER TABLE learner_refund_accounts ALTER COLUMN bank_code DROP DEFAULT, ALTER COLUMN holder DROP DEFAULT;

-- All three empty: by the original transaction.
ALTER TABLE refunds RENAME COLUMN paypal_email TO account_no;
ALTER TABLE refunds ADD COLUMN bank_code varchar(16), ADD COLUMN holder varchar(100);
UPDATE refunds SET bank_code = 'PAYPAL', holder = '' WHERE account_no IS NOT NULL;
ALTER TABLE refunds ADD CONSTRAINT refunds_account_whole CHECK (num_nulls(bank_code, account_no, holder) IN (0, 3));
