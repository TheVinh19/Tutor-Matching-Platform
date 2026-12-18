-- A slot change to another study mode (spec 2026-12-10, mục 4.4): a higher price is paid with a TOP_UP invoice, whose plan_version is the
-- change's id; a lower one sends part of a session's money back while the rest stays held.

-- partial: only this part goes back, the money of the session stays where it is.
ALTER TABLE refunds ADD COLUMN partial boolean NOT NULL DEFAULT false;
ALTER TABLE refunds ADD CONSTRAINT refunds_partial_session CHECK (NOT partial OR session_id IS NOT NULL);
ALTER TABLE refunds DROP CONSTRAINT refunds_reason_check;
ALTER TABLE refunds ADD CONSTRAINT refunds_reason_check
    CHECK (reason IN ('LATE', 'MISMATCH', 'DUPLICATE', 'PLAN_EXPIRED', 'HOLD_FAILED', 'MANUAL', 'SESSION', 'PENALTY', 'PRICE_DROP'));
