package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.springframework.jdbc.core.simple.JdbcClient;

/** After every test: every đồng received is in exactly one place, in the ledger and in the records (spec 2026-12-10, mục 4.3). */
final class Books {
    private Books() {}

    static void check(JdbcClient jdbc) {
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM receipts"), balance(jdbc, "HELD") + balance(jdbc, "LOCKED") + balance(jdbc, "ELIGIBLE")
                + balance(jdbc, "REFUNDING") + balance(jdbc, "REFUNDED") + balance(jdbc, "REVIEW"));
        for (String state : new String[] {"HELD", "LOCKED", "ELIGIBLE"}) {
            assertEquals(sum(jdbc, "SELECT sum(amount) FROM session_funds WHERE status = '" + state + "'"), balance(jdbc, state), state);
        }
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM refunds WHERE status IN ('PENDING', 'SENT')"), balance(jdbc, "REFUNDING"));
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM refunds WHERE status = 'DONE'"), balance(jdbc, "REFUNDED"));
        assertEquals(sum(jdbc, "SELECT sum(amount) FROM receipts WHERE status = 'REVIEW'")
                + sum(jdbc, "SELECT sum(amount) FROM session_funds WHERE status = 'REVIEW'"), balance(jdbc, "REVIEW"));
    }

    static long balance(JdbcClient jdbc, String state) {
        return jdbc.sql("SELECT coalesce(sum(CASE WHEN to_state = :s THEN amount ELSE -amount END), 0) FROM ledger_entries WHERE :s IN (from_state, to_state)")
                .param("s", state).query(Long.class).single();
    }

    private static long sum(JdbcClient jdbc, String sql) { return jdbc.sql("SELECT coalesce((" + sql + "), 0)").query(Long.class).single(); }
}
