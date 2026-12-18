package vn.giasu.payment.ledger;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.time.AppTime;

/**
 * The append-only money book (spec 2026-12-10, mục 4.2): every entry moves an amount from one state to another, so the balance of a
 * state is what went in minus what went out. Always written in the transaction that changes the records.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Ledger {
    /** RECEIVABLE: owed back by tutors. LOSS: borne by Lumi. Both are below zero, the rest is never. */
    public enum State { EXTERNAL, HELD, LOCKED, ELIGIBLE, PAYING, PAID_OUT, FEE, REFUNDING, REFUNDED, REVIEW, RECEIVABLE, LOSS }

    private final JdbcClient jdbc;

    Ledger(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** One entry for a whole transaction. refund may be null. */
    public void move(State from, State to, long amount, UUID receipt, UUID refund, String reason) {
        add(AppTime.now(), from, to, amount, receipt, null, refund, null, null, reason);
    }

    /** An admin sends waiting money back (refund), or records what became of a recovery. session is null for a whole transaction. */
    public void byAdmin(State from, State to, long amount, UUID receipt, UUID session, UUID refund, UUID admin, String reason) {
        add(AppTime.now(), from, to, amount, receipt, session, refund, null, admin, reason);
    }

    /** One entry for one session's money. at: when it happened in the business, which may be before now. */
    public void moveFund(State from, State to, long amount, UUID receipt, UUID session, UUID refund, String reason, OffsetDateTime at) {
        add(at, from, to, amount, receipt, session, refund, null, null, reason);
    }

    /** One session's part of a payout order. */
    public void payout(State from, State to, long amount, UUID receipt, UUID session, UUID payout, String reason) {
        add(AppTime.now(), from, to, amount, receipt, session, null, payout, null, reason);
    }

    /** One entry per session paid by this transaction. */
    public void moveSessions(State from, State to, UUID receipt, String reason) {
        jdbc.sql("""
                INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason)
                SELECT ?, ?, amount, receipt_id, session_id, ? FROM session_funds WHERE receipt_id = ? ORDER BY session_id""")
                .params(from.name(), to.name(), reason, receipt).update();
    }

    /**
     * A step of a whole transaction's refund. Money already split into sessions moves session by session, so the ledger of each session
     * adds up as well as the total; a transaction that never paid an invoice moves as one.
     */
    public void wholeRefund(State from, State to, long amount, UUID receipt, UUID refund, UUID actor, String reason) {
        long split = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE receipt_id = ? AND status = 'REFUNDING'").param(receipt)
                .query(Long.class).single();
        if (split != amount) {
            add(AppTime.now(), from, to, amount, receipt, null, refund, null, actor, reason);
            return;
        }
        jdbc.sql("""
                INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, session_id, refund_id, actor_id, reason)
                SELECT ?, ?, ?, amount, receipt_id, session_id, ?, ?, ? FROM session_funds
                WHERE receipt_id = ? AND status = 'REFUNDING' AND amount > 0 ORDER BY session_id""")
                .params(AppTime.now(), from.name(), to.name(), refund, actor, reason, receipt).update();
    }

    /** A part of 0đ (fee 0% or 100%) is no movement. */
    private void add(OffsetDateTime at, State from, State to, long amount, UUID receipt, UUID session, UUID refund, UUID payout, UUID actor, String reason) {
        if (amount == 0) return;
        jdbc.sql("""
                INSERT INTO ledger_entries (at, from_state, to_state, amount, receipt_id, session_id, refund_id, payout_id, actor_id, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(at, from.name(), to.name(), amount, receipt, session, refund, payout, actor, reason).update();
    }
}
