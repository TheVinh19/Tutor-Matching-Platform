-- What the session costs at that moment, with a PARTIAL outcome: payment may not have heard yet that a change of mode made it cheaper.
ALTER TABLE money_outcomes ADD COLUMN price bigint;
