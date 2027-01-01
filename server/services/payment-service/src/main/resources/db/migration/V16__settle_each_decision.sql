-- The price booking had when it decided on missing minutes.
ALTER TABLE outcomes ADD COLUMN price bigint;

-- A refused order for a part of a session's money waits until an admin orders it again, whatever other parts went back since.
ALTER TABLE refunds ADD COLUMN retried_by uuid REFERENCES refunds (id);
UPDATE refunds f SET retried_by = (SELECT n.id FROM refunds n WHERE n.receipt_id = f.receipt_id AND n.session_id = f.session_id AND n.partial
                                   AND n.reason = 'MANUAL' AND n.amount = f.amount AND n.created_at > f.created_at ORDER BY n.created_at LIMIT 1)
WHERE f.partial AND f.status = 'FAILED';

-- What Lumi has paid the tutor is counted like what the tutor gave back, so that a later decision can add to it.
UPDATE recoveries SET recovered = amount WHERE direction = 'TO_TUTOR' AND status = 'SETTLED';
