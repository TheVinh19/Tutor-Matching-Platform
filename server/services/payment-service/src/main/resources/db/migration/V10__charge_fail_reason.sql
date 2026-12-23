-- Why the checkout page failed an invoice (TASK 7): CARD_DECLINED_BALANCE, CARD_LOCKED, OTP_FAILED, CANCELLED, EXPIRED. Null for older
-- invoices, other channels and a wrong amount.
ALTER TABLE charges ADD COLUMN fail_reason varchar(32);
