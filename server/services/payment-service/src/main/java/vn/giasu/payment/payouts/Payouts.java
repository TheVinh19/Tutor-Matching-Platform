package vn.giasu.payment.payouts;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;
import vn.giasu.payment.partner.PaypalClient;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/**
 * Monthly closing and payouts (spec 2026-12-10, mục 4.3). At 23:59 on the 8th the list is fixed: what was earned at that moment, taught
 * before this month and 72 hours old. From 00:00 on the 10th each tutor gets one order for the lines that are still theirs. A month
 * that was missed is closed later from the ledger, with the same result.
 */
@Service
public class Payouts {
    private static final Logger log = LoggerFactory.getLogger(Payouts.class);

    record Batch(UUID id, LocalDate month, OffsetDateTime payAt) {}
    record Line(UUID receiptId, UUID sessionId, long amount, long tutorAmount, State status, boolean payable) {}
    record Account(String bankCode, String accountNo, String holder) {}
    public record Payout(UUID id, UUID batchId, LocalDate month, UUID tutorId, long amount, String bankCode, String accountNo, String holder, String status,
                         String paypalBatch) {}
    public record SessionAmount(UUID sessionId, long amount) {}

    /** An account as the screens show it: the last four digits, or a PayPal email without most of its name. */
    static final String MASKED = """
            CASE WHEN bank_code = 'PAYPAL' THEN left(account_no, 2) || '•••' || substring(account_no FROM '@.*$') ELSE '•••• ' || right(account_no, 4) END""";
    private static final String SELECT = """
            SELECT p.id, p.batch_id, b.month, p.tutor_id, p.amount, p.bank_code, p.account_no, p.holder, p.status, p.paypal_batch
            FROM payouts p JOIN payout_batches b ON b.id = p.batch_id""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Settlement settlement;
    private final Ledger ledger;
    private final Notifier notifier;

    Payouts(JdbcClient jdbc, TransactionTemplate tx, Settlement settlement, Ledger ledger, Notifier notifier) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settlement = settlement;
        this.ledger = ledger;
        this.notifier = notifier;
    }

    static OffsetDateTime cutoff(YearMonth m) { return m.atDay(8).atTime(23, 59).atZone(AppTime.VN).toOffsetDateTime(); }

    static OffsetDateTime payday(YearMonth m) { return m.atDay(10).atStartOfDay(AppTime.VN).toOffsetDateTime(); }

    /**
     * Closes and pays every month that is due, oldest first: a month is paid before the next one is closed, so a session is in one
     * month's list only. Booking is asked for missed outcomes before each step; when it does not answer, nothing is closed or paid.
     */
    void runDue() {
        while (true) {
            Optional<Batch> unpaid = jdbc.sql("SELECT id, month, pay_at FROM payout_batches WHERE paid_at IS NULL ORDER BY month LIMIT 1")
                    .query(Batch.class).optional();
            if (unpaid.isPresent()) {
                if (unpaid.get().payAt().isAfter(AppTime.now())) return;
                settlement.pullOpen();
                pay(unpaid.get());
                continue;
            }
            YearMonth next = nextToClose().orElse(null);
            if (next == null || cutoff(next).isAfter(AppTime.now())) return;
            settlement.pullOpen();
            close(next);
        }
    }

    /** The first month whose closing has not been made, or empty before any money ever came in. */
    Optional<YearMonth> nextToClose() {
        Optional<LocalDate> last = jdbc.sql("SELECT max(month) FROM payout_batches").query(LocalDate.class).optional();
        if (last.isPresent()) return Optional.of(YearMonth.from(last.get()).plusMonths(1));
        return jdbc.sql("SELECT min(at) FROM ledger_entries").query(OffsetDateTime.class).optional().map(first -> {
            YearMonth m = YearMonth.from(first.atZoneSameInstant(AppTime.VN));
            return cutoff(m).isBefore(first) ? m.plusMonths(1) : m;
        });
    }

    /**
     * The state at the cutoff is rebuilt from the ledger, so it does not matter how late this runs or what happened meanwhile.
     * shortcut: the month of a session comes from its last outcome, not from the one known at the cutoff; it only differs when the
     * session was reopened and taught on another date since, and then payday leaves the line out. Keep it in the ledger if reports need it.
     */
    private void close(YearMonth m) {
        tx.executeWithoutResult(s -> {
            UUID batch = jdbc.sql("""
                    INSERT INTO payout_batches (month, cutoff, pay_at) VALUES (?, ?, ?) ON CONFLICT (month) DO NOTHING RETURNING id""")
                    .params(m.atDay(1), cutoff(m), payday(m)).query(UUID.class).optional().orElse(null);
            if (batch == null) return;
            int lines = jdbc.sql("""
                    INSERT INTO payout_lines (batch_id, receipt_id, session_id, tutor_id, kind, amount, fee_percent, tutor_amount, service_date, eligible_at)
                    SELECT :batch, f.receipt_id, f.session_id, f.tutor_id, f.kind, f.amount, f.fee_percent, (f.amount * (100 - f.fee_percent) + 50) / 100,
                           d.service_date, e.eligible_at
                    FROM session_funds f
                    JOIN (SELECT receipt_id, session_id, sum(CASE WHEN to_state = 'ELIGIBLE' THEN amount WHEN from_state = 'ELIGIBLE' THEN -amount ELSE 0 END) AS earned,
                                 max(at) FILTER (WHERE to_state = 'ELIGIBLE' AND from_state <> 'PAYING') AS eligible_at
                          FROM ledger_entries WHERE at <= :cutoff AND session_id IS NOT NULL GROUP BY receipt_id, session_id) e
                      ON e.receipt_id = f.receipt_id AND e.session_id = f.session_id
                    JOIN outcomes o ON o.subject_id = f.subject_id
                    JOIN receipts r ON r.id = f.receipt_id
                    CROSS JOIN LATERAL (SELECT CASE f.kind WHEN 'PENALTY' THEN (r.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date ELSE o.service_date END
                                        AS service_date) d
                    WHERE f.status NOT IN ('PAYING', 'PAID_OUT') AND e.earned > 0 AND e.eligible_at + interval '72 hours' <= :cutoff AND d.service_date < :month""")
                    .param("batch", batch).param("cutoff", cutoff(m)).param("month", m.atDay(1)).update();
            log.info("Closed {}: {} lines", m, lines);
        });
    }

    private void pay(Batch b) {
        jdbc.sql("SELECT DISTINCT tutor_id FROM payout_lines WHERE batch_id = ? AND result IS NULL").param(b.id()).query(UUID.class).list()
                .forEach(tutor -> tx.executeWithoutResult(s -> order(b.id(), b.month(), tutor, null)));
        jdbc.sql("UPDATE payout_batches SET paid_at = app_now() WHERE id = ? AND paid_at IS NULL").param(b.id()).update();
    }

    /** One order for the lines not handled yet that are still earned exactly as they were closed. The batch row keeps two runs apart. */
    private void order(UUID batch, LocalDate month, UUID tutor, UUID admin) {
        jdbc.sql("SELECT id FROM payout_batches WHERE id = ? FOR UPDATE").param(batch).query(UUID.class).single();
        List<Line> lines = jdbc.sql("""
                SELECT l.receipt_id, l.session_id, l.amount, l.tutor_amount, f.status, f.status = 'ELIGIBLE' AND f.eligible_at = l.eligible_at AS payable
                FROM payout_lines l JOIN session_funds f ON f.receipt_id = l.receipt_id AND f.session_id = l.session_id
                WHERE l.batch_id = ? AND l.tutor_id = ? AND l.result IS NULL ORDER BY l.receipt_id, l.session_id FOR UPDATE OF f""")
                .params(batch, tutor).query(Line.class).list();
        lines.stream().filter(l -> !l.payable()).forEach(l -> result(batch, l, l.status() == State.LOCKED ? "LOCKED" : "CHANGED", null));
        // Fee 100%: nothing to transfer, the session is settled here.
        lines.stream().filter(l -> l.payable() && l.tutorAmount() == 0).forEach(l -> {
            result(batch, l, "FEE_ONLY", null);
            jdbc.sql("UPDATE session_funds SET status = 'PAID_OUT', updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(l.receiptId(), l.sessionId()).update();
            ledger.payout(State.ELIGIBLE, State.FEE, l.amount(), l.receiptId(), l.sessionId(), null, "FEE_ONLY");
        });
        List<Line> due = lines.stream().filter(l -> l.payable() && l.tutorAmount() > 0).toList();
        if (due.isEmpty()) return;
        long amount = due.stream().mapToLong(Line::tutorAmount).sum();
        Account account = jdbc.sql("SELECT bank_code, account_no, holder FROM tutor_payout_accounts WHERE tutor_id = ?").param(tutor)
                .query(Account.class).optional().orElse(null);
        if (account == null) {
            due.forEach(l -> result(batch, l, "NO_ACCOUNT", null));
            notifier.send(tutor, "PAYOUT_ACCOUNT_NEEDED", "Chưa chuyển được " + Refunds.money(amount) + " tiền dạy",
                    "Bạn chưa có tài khoản nhận tiền đã xác minh. Thêm tài khoản ở trang Thu nhập, khoản này được chi ở đợt sau.", "INCOME", null);
            return;
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO payouts (id, batch_id, tutor_id, amount, bank_code, account_no, holder, status, requested_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)""")
                .params(id, batch, tutor, amount, account.bankCode(), account.accountNo(), account.holder(), admin).update();
        due.forEach(l -> {
            result(batch, l, "PAYOUT", id);
            jdbc.sql("UPDATE session_funds SET status = 'PAYING', payout_id = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(id, l.receiptId(), l.sessionId()).update();
            ledger.payout(State.ELIGIBLE, State.PAYING, l.amount(), l.receiptId(), l.sessionId(), id, month.toString());
        });
    }

    private void result(UUID batch, Line l, String result, UUID payout) {
        jdbc.sql("UPDATE payout_lines SET result = ?, payout_id = ? WHERE batch_id = ? AND receipt_id = ? AND session_id = ?")
                .params(result, payout, batch, l.receiptId(), l.sessionId()).update();
    }

    /** The partner's final answer (webhook or lookup). What booking decided while the order was out is applied now. */
    @Transactional
    public void answered(UUID id, String result, String reference) {
        if (!List.of("OK", "REJECTED").contains(result)) return;
        Payout p = jdbc.sql(SELECT + " WHERE p.id = ? FOR UPDATE OF p").param(id).query(Payout.class).optional().orElse(null);
        if (p == null) {
            log.warn("Result for unknown payout {}", id);
            return;
        }
        if (!List.of("PENDING", "SENT").contains(p.status())) return;
        boolean done = "OK".equals(result);
        jdbc.sql("UPDATE payouts SET status = ?, reference = ?, updated_at = app_now() WHERE id = ?").params(done ? "DONE" : "FAILED", reference, id).update();
        List<Settlement.Fund> funds = settlement.ofPayout(id);
        for (Settlement.Fund f : funds) {
            jdbc.sql("UPDATE session_funds SET status = ?, payout_id = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(done ? "PAID_OUT" : "ELIGIBLE", done ? id : null, f.receiptId(), f.sessionId()).update();
            if (done) {
                ledger.payout(State.PAYING, State.PAID_OUT, f.tutorShare(), f.receiptId(), f.sessionId(), id, "PAYOUT");
                ledger.payout(State.PAYING, State.FEE, f.amount() - f.tutorShare(), f.receiptId(), f.sessionId(), id, "PAYOUT");
            } else {
                ledger.payout(State.PAYING, State.ELIGIBLE, f.amount(), f.receiptId(), f.sessionId(), id, "PAYOUT_FAILED");
            }
        }
        if (done) {
            notifier.send(p.tutorId(), "PAYOUT_DONE", "Đã chuyển " + Refunds.money(p.amount()) + " tiền dạy", "Đợt tháng " + p.month().getMonthValue() + "/"
                    + p.month().getYear() + ", " + funds.size() + " khoản. Mã giao dịch " + reference + ".", "INCOME", null);
        } else {
            log.warn("Partner refused payout {} of {} VND to tutor {}", id, p.amount(), p.tutorId());
        }
        funds.forEach(f -> settlement.reapply(f.receiptId(), f.sessionId()));
    }

    /**
     * The partner never got the order. What booking decided while it was out applies first, then the same order (same id, so a late
     * copy of the first request cannot pay twice) goes again for what is still the tutor's.
     */
    @Transactional
    public void notReceived(UUID id) {
        Payout p = jdbc.sql(SELECT + " WHERE p.id = ? FOR UPDATE OF p").param(id).query(Payout.class).optional().orElse(null);
        if (p == null || !"SENT".equals(p.status())) return;
        for (Settlement.Fund f : settlement.ofPayout(id)) {
            jdbc.sql("UPDATE session_funds SET status = 'ELIGIBLE', payout_id = NULL, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(f.receiptId(), f.sessionId()).update();
            ledger.payout(State.PAYING, State.ELIGIBLE, f.amount(), f.receiptId(), f.sessionId(), id, "NOT_RECEIVED");
            settlement.reapply(f.receiptId(), f.sessionId());
        }
        List<Line> lines = jdbc.sql("""
                SELECT l.receipt_id, l.session_id, l.amount, l.tutor_amount, f.status, f.status = 'ELIGIBLE' AND f.eligible_at = l.eligible_at AS payable
                FROM payout_lines l JOIN session_funds f ON f.receipt_id = l.receipt_id AND f.session_id = l.session_id
                WHERE l.payout_id = ? ORDER BY l.receipt_id, l.session_id FOR UPDATE OF f""").param(id).query(Line.class).list();
        lines.stream().filter(l -> !l.payable()).forEach(l -> result(p.batchId(), l, l.status() == State.LOCKED ? "LOCKED" : "CHANGED", null));
        List<Line> due = lines.stream().filter(Line::payable).toList();
        due.forEach(l -> {
            jdbc.sql("UPDATE session_funds SET status = 'PAYING', payout_id = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(id, l.receiptId(), l.sessionId()).update();
            ledger.payout(State.ELIGIBLE, State.PAYING, l.amount(), l.receiptId(), l.sessionId(), id, p.month().toString());
        });
        // Nothing left: the order stays as it was, failed and without lines, so it waits for no one.
        if (due.isEmpty()) jdbc.sql("UPDATE payouts SET status = 'FAILED', updated_at = app_now() WHERE id = ?").param(id).update();
        else jdbc.sql("UPDATE payouts SET amount = ?, status = 'PENDING', updated_at = app_now() WHERE id = ?")
                .params(due.stream().mapToLong(Line::tutorAmount).sum(), id).update();
    }

    /** Admin pays a refused order again: a new order with a new id, to the tutor's account of today, for what is still theirs. */
    public void retry(UUID id, UUID admin) {
        Payout failed = jdbc.sql(SELECT + " WHERE p.id = ?").param(id).query(Payout.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYOUT_NOT_FOUND", "Không tìm thấy lệnh chi"));
        if (!"FAILED".equals(failed.status())) throw new ApiException(HttpStatus.CONFLICT, "PAYOUT_NOT_FAILED", "Chỉ chi lại được lệnh đã thất bại");
        settlement.pullOpen();
        tx.executeWithoutResult(s -> {
            jdbc.sql("SELECT id FROM payout_batches WHERE id = ? FOR UPDATE").param(failed.batchId()).query(UUID.class).single();
            int lines = jdbc.sql("UPDATE payout_lines SET result = NULL, payout_id = NULL WHERE payout_id = ?").param(id).update();
            if (lines == 0) throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PAY", "Lệnh này đã được chi lại");
            order(failed.batchId(), failed.month(), failed.tutorId(), admin);
        });
    }

    List<Payout> find(String where) {
        return jdbc.sql(SELECT + " WHERE " + where + " ORDER BY p.updated_at LIMIT 50").query(Payout.class).list();
    }

    List<SessionAmount> lines(UUID payout) {
        return jdbc.sql("SELECT session_id, tutor_amount AS amount FROM payout_lines WHERE payout_id = ? ORDER BY service_date, session_id").param(payout)
                .query(SessionAmount.class).list();
    }

    void sent(UUID id) {
        jdbc.sql("UPDATE payouts SET status = 'SENT', sent_at = app_now(), updated_at = app_now() WHERE id = ? AND status = 'PENDING'").param(id).update();
    }

    void sentByPaypal(UUID id, PaypalClient.Order order) {
        jdbc.sql("UPDATE payouts SET status = 'SENT', paypal_batch = ?, usd = ?, sent_at = app_now(), updated_at = app_now() WHERE id = ? AND status = 'PENDING'")
                .params(order.batchId(), order.usd(), id).update();
    }

    /** Asked the partner and got no final answer: ask again in a minute, or send again if it never received the order. */
    void stillOpen(UUID id, boolean received) {
        jdbc.sql("UPDATE payouts SET status = ?, updated_at = app_now() WHERE id = ? AND status = 'SENT'").params(received ? "SENT" : "PENDING", id).update();
    }
}
