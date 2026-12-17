-- A refund the partner refused stays visible for the admin's reconciliation (REFUND_FAILED) instead of REFUNDING forever.
ALTER TABLE charges DROP CONSTRAINT charges_status_check;
ALTER TABLE charges ADD CONSTRAINT charges_status_check CHECK (status IN ('PENDING', 'EXPIRED', 'FAILED', 'PAID_AWAITING_HOLD', 'HOLD_UNKNOWN',
    'HELD', 'REFUNDING', 'REFUNDED', 'REFUND_FAILED'));
ALTER TABLE charges DROP CONSTRAINT charges_check;
ALTER TABLE charges ADD CONSTRAINT charges_refund_state_check CHECK ((status IN ('REFUNDING', 'REFUNDED', 'REFUND_FAILED')) = (refund_reason IS NOT NULL));
