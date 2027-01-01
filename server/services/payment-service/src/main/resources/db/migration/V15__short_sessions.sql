-- P08: a session that was minutes short by the tutor's fault gives back only that part of its price.
ALTER TABLE outcomes ADD COLUMN minutes int;
-- What already went back for missing minutes. amount is what is left, so amount + short_back is what the session cost.
ALTER TABLE session_funds ADD COLUMN short_back bigint NOT NULL DEFAULT 0 CHECK (short_back >= 0);
ALTER TABLE refunds DROP CONSTRAINT refunds_reason_check;
ALTER TABLE refunds ADD CONSTRAINT refunds_reason_check
    CHECK (reason IN ('LATE', 'MISMATCH', 'DUPLICATE', 'PLAN_EXPIRED', 'HOLD_FAILED', 'MANUAL', 'SESSION', 'PENALTY', 'PRICE_DROP', 'SHORT'));
