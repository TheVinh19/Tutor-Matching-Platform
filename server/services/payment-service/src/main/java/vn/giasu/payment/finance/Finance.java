package vn.giasu.payment.finance;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Read side of the finance pages (TASK 6.9.1): totals of a period, the balances now, and every transaction under one filter. */
@Component
public class Finance {
    public enum Type { PAYMENT, REFUND, PAYOUT }
    /** Dates are Vietnamese days, both included. q: invoice code, transaction, or plan. person: an account id or its last characters. */
    public record Filter(Type type, LocalDate from, LocalDate to, String q, String learner, String tutor, String provider, String status) {}
    /** received: money in, whatever it was for. fee: what Lumi earned, less what went back. */
    public record Period(long received, long refunded, long paidOut, long fee, long recovered) {}
    /** Now, not of the period. waiting counts what an admin has to act on. */
    public record Balance(long held, long locked, long eligible, long paying, long refunding, long review, long receivable, long loss,
                          long waitingReceipts, long failedPayouts, long openIssues) {}
    /** code: the invoice, or the month of a payout. txn: the provider's transaction, for a refund the one refunded. reason: why refunded or waiting. */
    public record Row(Type type, UUID id, OffsetDateTime at, String code, String txn, long amount, String provider, String status, String reason,
                      UUID chargeId, UUID planId, UUID learnerId, UUID tutorId, UUID sessionId, UUID batchId) {}
    public record Total(long count, long amount) {}
    public record Page(List<Row> items, int page, int size, long count, long amount) {}

    /** One shape for money in, money back and money out. */
    private static final String ROWS = """
            FROM (
                SELECT 'PAYMENT' AS type, r.id, r.paid_at AS at, c.code, r.provider_txn AS txn, r.amount, r.provider, r.status, coalesce(r.review_reason, '') AS reason,
                       c.id AS charge_id, c.plan_id, c.learner_id, c.tutor_id, NULL::uuid AS session_id, NULL::uuid AS batch_id
                FROM receipts r LEFT JOIN charges c ON c.id = r.charge_id
                UNION ALL
                SELECT 'REFUND', f.id, f.created_at, c.code, r.provider_txn, f.amount, r.provider, f.status, f.reason,
                       c.id, c.plan_id, c.learner_id, c.tutor_id, f.session_id, NULL
                FROM refunds f JOIN receipts r ON r.id = f.receipt_id LEFT JOIN charges c ON c.id = r.charge_id
                UNION ALL
                SELECT 'PAYOUT', p.id, p.created_at, to_char(b.month, 'MM/YYYY'), p.reference, p.amount, 'PARTNER_MOCK', p.status, '',
                       NULL, NULL, NULL, p.tutor_id, NULL, b.id
                FROM payouts p JOIN payout_batches b ON b.id = p.batch_id
            ) t WHERE type = :type AND at >= :from AND at < :to""";

    private final JdbcClient jdbc;

    Finance(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** From the ledger, so a total is the same whenever it is asked for. */
    public Period period(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                SELECT coalesce(sum(amount) FILTER (WHERE from_state = 'EXTERNAL' AND to_state <> 'RECEIVABLE'), 0) AS received,
                       coalesce(sum(amount) FILTER (WHERE to_state = 'REFUNDED'), 0) AS refunded,
                       coalesce(sum(CASE WHEN to_state = 'PAID_OUT' THEN amount ELSE -amount END) FILTER (WHERE 'PAID_OUT' IN (from_state, to_state)), 0) AS paid_out,
                       coalesce(sum(CASE WHEN to_state = 'FEE' THEN amount ELSE -amount END) FILTER (WHERE 'FEE' IN (from_state, to_state)), 0) AS fee,
                       coalesce(sum(amount) FILTER (WHERE from_state = 'EXTERNAL' AND to_state = 'RECEIVABLE'), 0) AS recovered
                FROM ledger_entries WHERE at >= :from AND at < :to""").param("from", start(from)).param("to", start(to.plusDays(1))).query(Period.class).single();
    }

    public Balance balance() {
        return jdbc.sql("""
                WITH b AS (SELECT state, sum(amount) AS amount FROM (
                    SELECT to_state AS state, amount FROM ledger_entries UNION ALL SELECT from_state, -amount FROM ledger_entries) m GROUP BY state)
                SELECT coalesce(sum(amount) FILTER (WHERE state = 'HELD'), 0) AS held, coalesce(sum(amount) FILTER (WHERE state = 'LOCKED'), 0) AS locked,
                       coalesce(sum(amount) FILTER (WHERE state = 'ELIGIBLE'), 0) AS eligible, coalesce(sum(amount) FILTER (WHERE state = 'PAYING'), 0) AS paying,
                       coalesce(sum(amount) FILTER (WHERE state = 'REFUNDING'), 0) AS refunding, coalesce(sum(amount) FILTER (WHERE state = 'REVIEW'), 0) AS review,
                       -coalesce(sum(amount) FILTER (WHERE state = 'RECEIVABLE'), 0) AS receivable, -coalesce(sum(amount) FILTER (WHERE state = 'LOSS'), 0) AS loss,
                       (SELECT count(*) FROM receipts WHERE status = 'REVIEW') AS waiting_receipts,
                       (SELECT count(*) FROM payouts p WHERE status = 'FAILED' AND EXISTS (SELECT 1 FROM payout_lines l WHERE l.payout_id = p.id)) AS failed_payouts,
                       (SELECT count(*) FROM reconciliation_issues WHERE resolved_at IS NULL) AS open_issues
                FROM b""").query(Balance.class).single();
    }

    /** One snapshot: the totals describe exactly the rows read with them. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page page(Filter f, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        String where = where(f, params);
        Total total = jdbc.sql("SELECT count(*) AS count, coalesce(sum(amount), 0) AS amount " + where).params(params).query(Total.class).single();
        List<Row> items = jdbc.sql("SELECT * " + where + " ORDER BY at DESC, id LIMIT :size OFFSET :skip").params(params).param("size", size)
                .param("skip", (long) page * size).query(Row.class).list();
        return new Page(items, page, size, total.count(), total.amount());
    }

    /** Most rows one Excel file holds: past that the admin narrows the filter. */
    public static final int EXPORT_MAX = 50_000;

    /** Every row of the filter, with the same totals as the page. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page all(Filter f) {
        Page p = page(f, 0, EXPORT_MAX);
        if (p.count() > EXPORT_MAX) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_ROWS", "Quá " + EXPORT_MAX + " giao dịch, hãy thu hẹp bộ lọc", Map.of("count", p.count()));
        }
        return p;
    }

    private static String where(Filter f, Map<String, Object> params) {
        List<String> and = new ArrayList<>(List.of(ROWS));
        params.put("type", f.type().name());
        params.put("from", start(f.from()));
        params.put("to", start(f.to().plusDays(1)));
        equal("(upper(code) = upper(:q) OR txn = :q OR plan_id::text = lower(:q) OR charge_id::text = lower(:q))", "q", f.q(), and, params);
        // right(): % and _ typed by the admin stay plain characters.
        equal("right(learner_id::text, length(:learner)) = lower(:learner)", "learner", f.learner(), and, params);
        equal("right(tutor_id::text, length(:tutor)) = lower(:tutor)", "tutor", f.tutor(), and, params);
        equal("provider = :provider", "provider", f.provider(), and, params);
        equal("status = :status", "status", f.status(), and, params);
        return String.join(" AND ", and);
    }

    private static void equal(String condition, String name, String value, List<String> and, Map<String, Object> params) {
        if (value == null || value.isBlank()) return;
        and.add(condition);
        params.put(name, value.strip());
    }

    private static OffsetDateTime start(LocalDate day) { return day.atStartOfDay(AppTime.VN).toOffsetDateTime(); }
}
