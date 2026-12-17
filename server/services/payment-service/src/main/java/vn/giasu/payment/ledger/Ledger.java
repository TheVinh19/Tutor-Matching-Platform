package vn.giasu.payment.ledger;

import java.time.OffsetDateTime;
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
    public enum State { EXTERNAL, HELD, LOCKED, ELIGIBLE, REFUNDING, REFUNDED, REVIEW }

    private final JdbcClient jdbc;

    Ledger(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** One entry for a whole transaction. refund may be null. */
    public void move(State from, State to, long amount, UUID receipt, UUID refund, String reason) {
        jdbc.sql("INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, refund_id, reason) VALUES (?, ?, ?, ?, ?, ?)")
                .params(from.name(), to.name(), amount, receipt, refund, reason).update();
    }

    /** An admin sends waiting money back. session is null for a whole transaction. */
    public void byAdmin(State from, State to, long amount, UUID receipt, UUID session, UUID refund, UUID admin) {
        jdbc.sql("""
                INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, refund_id, actor_id, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'MANUAL')""").params(from.name(), to.name(), amount, receipt, session, refund, admin).update();
    }

    /** One entry for one session's money. at: when it happened in the business, which may be before now. */
    public void moveFund(State from, State to, long amount, UUID receipt, UUID session, UUID refund, String reason, OffsetDateTime at) {
        jdbc.sql("INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, session_id, refund_id, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(at, from.name(), to.name(), amount, receipt, session, refund, reason).update();
    }

    /** One entry per session paid by this transaction. */
    public void moveSessions(State from, State to, UUID receipt, String reason) {
        jdbc.sql("""
                INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason)
                SELECT ?, ?, amount, receipt_id, session_id, ? FROM session_funds WHERE receipt_id = ? ORDER BY session_id""")
                .params(from.name(), to.name(), reason, receipt).update();
    }
}
