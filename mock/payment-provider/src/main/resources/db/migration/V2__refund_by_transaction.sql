-- The platform holds the money itself now: no more HOLD orders, and a refund names the original transaction, which may be one of
-- another provider (SePay) that this partner never saw. Old orders keep their rows, so resending one still gets its first answer.
ALTER TABLE commands ALTER COLUMN charge_id DROP NOT NULL;
ALTER TABLE commands ADD COLUMN provider varchar(16), ADD COLUMN provider_txn varchar(64);
ALTER TABLE commands DROP CONSTRAINT commands_kind_check;
ALTER TABLE commands ADD CONSTRAINT commands_kind_check CHECK (kind IN ('HOLD', 'REFUND_CHARGE', 'REFUND'));
ALTER TABLE charges DROP COLUMN hold_mode;
-- What happens to the next refund of this payment: done, refused once, or done without a webhook.
ALTER TABLE charges ADD COLUMN refund_mode varchar(8) NOT NULL DEFAULT 'OK' CHECK (refund_mode IN ('OK', 'REJECT', 'LATE'));
