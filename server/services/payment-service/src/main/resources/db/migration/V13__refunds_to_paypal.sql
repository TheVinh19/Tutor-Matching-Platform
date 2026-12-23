-- Where a learner wants refunds: their own PayPal email, whoever paid the invoice. Without a row, refunds follow the original transaction.
CREATE TABLE learner_refund_accounts (
    learner_id    uuid PRIMARY KEY,
    paypal_email  varchar(127) NOT NULL,
    updated_at    timestamptz NOT NULL DEFAULT app_now()
);
ALTER TABLE refunds
    -- Fixed when the order is written; a later change of the account only counts for new orders. Empty: by the original transaction.
    ADD COLUMN paypal_email varchar(127),
    -- What the order is known by at PayPal, and what was sent: PayPal has no VND.
    ADD COLUMN paypal_batch varchar(64),
    ADD COLUMN usd numeric(12, 2);
