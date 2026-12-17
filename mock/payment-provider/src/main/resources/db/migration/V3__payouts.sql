-- Payout orders: one tutor, several sessions, paid from the platform's account. reference: the partner's own code for the transfer.
ALTER TABLE commands DROP CONSTRAINT commands_kind_check;
ALTER TABLE commands ADD CONSTRAINT commands_kind_check CHECK (kind IN ('HOLD', 'REFUND_CHARGE', 'REFUND', 'PAYOUT'));
ALTER TABLE commands ADD COLUMN reference varchar(32) UNIQUE, ADD COLUMN tutor_id uuid, ADD COLUMN bank_code varchar(16),
    ADD COLUMN account_no varchar(32), ADD COLUMN holder varchar(100), ADD COLUMN lines text;
