-- Checkout page (TASK 7): the platform's invoice code to show, the method chosen, wrong OTPs counted per charge (not per browser tab),
-- and why a charge failed, sent back with the result.
ALTER TABLE charges ADD COLUMN code varchar(32),
    ADD COLUMN method varchar(8) CHECK (method IN ('ATM', 'INTL')),
    ADD COLUMN otp_failures int NOT NULL DEFAULT 0,
    ADD COLUMN fail_reason varchar(32);
