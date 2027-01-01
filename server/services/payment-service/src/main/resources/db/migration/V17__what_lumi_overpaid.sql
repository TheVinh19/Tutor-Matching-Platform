-- TO_TUTOR: recovered is what the tutor has got by hand. A later decision may leave them less than that, even nothing; they owe the difference.
ALTER TABLE recoveries
    DROP CONSTRAINT recoveries_amount_check,
    DROP CONSTRAINT recoveries_check,
    ADD CONSTRAINT recoveries_amount_check CHECK (amount > 0 OR direction = 'TO_TUTOR' AND amount = 0),
    ADD CONSTRAINT recoveries_check CHECK (recovered >= 0 AND (recovered <= amount OR direction = 'TO_TUTOR'));

-- V16 could name one new order as the answer to several refused ones of the same amount. Each order answers one, oldest first;
-- a refused one left without an order waits for an admin again.
WITH affected AS (
    SELECT DISTINCT n.receipt_id, n.session_id, n.amount FROM refunds n
    WHERE n.amount < (SELECT sum(f.amount) FROM refunds f WHERE f.retried_by = n.id)
), refused AS (
    SELECT f.id, f.receipt_id, f.session_id, f.amount, f.created_at,
           row_number() OVER (PARTITION BY f.receipt_id, f.session_id, f.amount ORDER BY f.created_at, f.id) AS k
    FROM refunds f JOIN affected a ON a.receipt_id = f.receipt_id AND a.session_id = f.session_id AND a.amount = f.amount
    WHERE f.partial AND f.status = 'FAILED'
), ordered AS (
    SELECT n.id, n.receipt_id, n.session_id, n.amount, n.created_at,
           row_number() OVER (PARTITION BY n.receipt_id, n.session_id, n.amount ORDER BY n.created_at, n.id) AS k
    FROM refunds n JOIN affected a ON a.receipt_id = n.receipt_id AND a.session_id = n.session_id AND a.amount = n.amount
    WHERE n.partial AND n.reason = 'MANUAL'
)
UPDATE refunds f SET retried_by = (SELECT o.id FROM ordered o WHERE o.receipt_id = r.receipt_id AND o.session_id = r.session_id AND o.amount = r.amount
                                   AND o.k = r.k AND o.created_at > r.created_at)
FROM refused r WHERE r.id = f.id;
