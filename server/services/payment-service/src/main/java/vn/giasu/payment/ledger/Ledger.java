package vn.giasu.payment.ledger;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The append-only money book (spec 2026-12-10, mục 4.2): every entry moves an amount from one state to another, so the balance of a
 * state is what went in minus what went out. Always written in the transaction that changes the records.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Ledger {
    public enum State { EXTERNAL, HELD, REFUNDING, REFUNDED, REVIEW }

    private final JdbcClient jdbc;

    Ledger(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** One entry for a whole transaction. refund and actor may be null. */
    public void move(State from, State to, long amount, UUID receipt, UUID refund, UUID actor, String reason) {
        jdbc.sql("INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, refund_id, actor_id, reason) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(from.name(), to.name(), amount, receipt, refund, actor, reason).update();
    }

    /** One entry per session paid by this transaction. */
    public void moveSessions(State from, State to, UUID receipt, String reason) {
        jdbc.sql("""
                INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason)
                SELECT ?, ?, amount, receipt_id, session_id, ? FROM session_funds WHERE receipt_id = ? ORDER BY session_id""")
                .params(from.name(), to.name(), reason, receipt).update();
    }
}
