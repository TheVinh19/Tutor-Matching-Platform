package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.springframework.jdbc.core.simple.JdbcClient;

/** After every test: every đồng received is in exactly one place, in the ledger and in the records (spec 2026-12-10, mục 4.3). */
final class Books {
    private Books() {}

    static void check(JdbcClient jdbc) {
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM receipts") + sum(jdbc, "SELECT sum(recovered) FROM recoveries"), -balance(jdbc, "EXTERNAL"));
        for (String state : new String[] {"HELD", "LOCKED", "ELIGIBLE", "PAYING"}) {
            assertEquals(sum(jdbc, "SELECT sum(amount) FROM session_funds WHERE status = '" + state + "'"), balance(jdbc, state), state);
        }
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM refunds WHERE status IN ('PENDING', 'SENT')"), balance(jdbc, "REFUNDING"));
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM refunds WHERE status = 'DONE'"), balance(jdbc, "REFUNDED"));
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM receipts WHERE status = 'REVIEW'") + sum(jdbc, """
                SELECT sum(amount) FROM session_funds s WHERE status = 'REVIEW' OR returned_at IS NOT NULL AND 'FAILED' =
                    (SELECT f.status FROM refunds f WHERE f.receipt_id = s.receipt_id AND f.session_id = s.session_id ORDER BY created_at DESC LIMIT 1)"""),
                balance(jdbc, "REVIEW"));
        long settled = sum(jdbc, "SELECT sum(amount) FROM recoveries WHERE status = 'SETTLED'");
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM payouts WHERE status = 'DONE'") + settled, balance(jdbc, "PAID_OUT"));
        assertEquals(sum(jdbc, "SELECT sum(amount - (amount * (100 - fee_percent) + 50) / 100) FROM session_funds WHERE status = 'PAID_OUT' AND returned_at IS NULL"),
                balance(jdbc, "FEE"));
        assertEquals(-sum(jdbc, "SELECT sum(amount - recovered) FROM recoveries WHERE direction = 'FROM_TUTOR' AND status = 'DUE'"), balance(jdbc, "RECEIVABLE"));
        assertEquals(-sum(jdbc, "SELECT sum(amount - recovered) FROM recoveries WHERE status = 'HARD_TO_RECOVER'") - settled, balance(jdbc, "LOSS"));
    }

    static long balance(JdbcClient jdbc, String state) {
        return jdbc.sql("SELECT coalesce(sum(CASE WHEN to_state = :s THEN amount ELSE -amount END), 0) FROM ledger_entries WHERE :s IN (from_state, to_state)")
                .param("s", state).query(Long.class).single();
    }

    private static long sum(JdbcClient jdbc, String sql) { return jdbc.sql("SELECT coalesce((" + sql + "), 0)").query(Long.class).single(); }
}
