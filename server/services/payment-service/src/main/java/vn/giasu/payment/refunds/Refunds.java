package vn.giasu.payment.refunds;

import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;
import vn.giasu.payment.partner.Accounts;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PaypalClient;

/**
 * Refund orders by original transaction (spec 2026-12-10, mục 4.1), or to the PayPal or bank account the learner chose. An order is saved before it is sent (PaymentJobs) and keeps its
 * id: the partner refunds once however often it arrives. A refused order leaves the money to the admin, who orders a new one.
 */
@Service
public class Refunds {
    private static final Logger log = LoggerFactory.getLogger(Refunds.class);
    public static final String TOPIC = "payment.events";

    /** bankCode, accountNo, holder: empty when it follows the original transaction. */
    public record Refund(UUID id, UUID receiptId, UUID sessionId, String provider, String providerTxn, long amount, String reason, String status, boolean partial,
                         String bankCode, String accountNo, String holder, String paypalBatch) {}
    /** What the learner sees of money going back: one row per transaction, or per session of it, with the last refund order; each part of a session has its own. account: the masked one it goes to. */
    public record Returned(String providerTxn, long amount, OffsetDateTime paidAt, String status, String reason, OffsetDateTime updatedAt,
                           String kind, UUID sessionId, String account) {}
    /** Money waiting for an admin; the invoice fields are empty when nobody knows what it pays. sessionId: only that session's part waits. */
    public record Waiting(UUID id, UUID sessionId, String provider, String providerTxn, long amount, OffsetDateTime paidAt, String content, String reviewReason,
                          String chargeCode, UUID planId, UUID learnerId, String refundReason) {}
    record Stuck(long amount, String status, boolean partial) {}
    record Part(UUID id, long amount) {}
    record Payer(UUID chargeId, String code, UUID planId, UUID learnerId) {}

    private static final String SELECT = """
            SELECT f.id, f.receipt_id, f.session_id, r.provider, r.provider_txn, f.amount, f.reason, f.status, f.partial, f.bank_code, f.account_no, f.holder, f.paypal_batch
            FROM refunds f JOIN receipts r ON r.id = f.receipt_id""";

    /** s = session_funds: the partner refused this session's refund and nobody ordered a new one. */
    private static final String STUCK = """
            (s.status = 'REVIEW' OR s.returned_at IS NOT NULL AND (SELECT f.status FROM refunds f WHERE f.receipt_id = s.receipt_id
                AND f.session_id = s.session_id AND NOT f.partial ORDER BY f.created_at DESC, f.sent_at DESC LIMIT 1) = 'FAILED')""";
    /** Parts of a session's money (a price drop, missing minutes) the partner refused and nobody ordered again, added up per session. */
    public static final String STUCK_PARTS = """
            SELECT receipt_id, session_id, sum(amount)::bigint AS amount FROM refunds
            WHERE partial AND status = 'FAILED' AND retried_by IS NULL GROUP BY receipt_id, session_id""";

    private final JdbcClient jdbc;
    private final Ledger ledger;
    private final Outbox outbox;
    private final Notifier notifier;
    private final PaypalClient paypal;

    Refunds(JdbcClient jdbc, Ledger ledger, Outbox outbox, Notifier notifier, PaypalClient paypal) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.outbox = outbox;
        this.notifier = notifier;
        this.paypal = paypal;
    }

    /** The order for money just marked REFUNDING: a whole transaction, or one session of it. actor: the admin, null when the system decided. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID order(UUID receiptId, UUID sessionId, long amount, String reason, UUID actor, String note) {
        return order(receiptId, sessionId, amount, reason, actor, note, false);
    }

    /** partial: the rest of the session's money stays where it is. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID order(UUID receiptId, UUID sessionId, long amount, String reason, UUID actor, String note, boolean partial) {
        UUID id = UUID.randomUUID();
        Optional<Payer> payer = payer(receiptId);
        PartnerClient.Account to = payer.flatMap(p -> jdbc.sql("SELECT bank_code, account_no, holder FROM learner_refund_accounts WHERE learner_id = ?")
                        .param(p.learnerId()).query(PartnerClient.Account.class).optional())
                .filter(a -> !PaypalClient.BANK.equals(a.bankCode()) || paypal.configured()).orElse(new PartnerClient.Account(null, null, null));
        jdbc.sql("""
                INSERT INTO refunds (id, receipt_id, session_id, amount, reason, status, requested_by, note, partial, bank_code, account_no, holder)
                VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?, ?)""")
                .params(id, receiptId, sessionId, amount, reason, actor, note, partial, to.bankCode(), to.accountNo(), to.holder()).update();
        long ordered = jdbc.sql("SELECT sum(amount) FROM refunds WHERE receipt_id = ? AND status <> 'FAILED'").param(receiptId).query(Long.class).single();
        long received = jdbc.sql("SELECT amount FROM receipts WHERE id = ?").param(receiptId).query(Long.class).single();
        if (ordered > received) throw new IllegalStateException("Refunds " + ordered + " of receipt " + receiptId + " exceed " + received);
        payer.ifPresent(p -> notifier.send(p.learnerId(), "PAYMENT_REFUNDING", "Đang hoàn " + money(amount),
                "Hóa đơn " + p.code() + ": " + explain(reason), p.planId()));
        return id;
    }

    /** The partner's final answer (webhook or lookup). The same answer twice changes nothing. */
    @Transactional
    public void answered(UUID refundId, String result) {
        if (!List.of("OK", "REJECTED").contains(result)) return;
        Refund f = jdbc.sql(SELECT + " WHERE f.id = ? FOR UPDATE OF f").param(refundId).query(Refund.class).optional().orElse(null);
        if (f == null) {
            log.warn("Result for unknown order {}", refundId);
            return;
        }
        if (!List.of("PENDING", "SENT").contains(f.status())) return;
        boolean done = "OK".equals(result);
        jdbc.sql("UPDATE refunds SET status = ?, updated_at = app_now() WHERE id = ?").params(done ? "DONE" : "FAILED", f.id()).update();
        State to = done ? State.REFUNDED : State.REVIEW;
        if (!done) log.warn("Partner refused refund {} of transaction {} {}", f.id(), f.provider(), f.providerTxn());
        if (f.sessionId() == null) {
            ledger.wholeRefund(State.REFUNDING, to, f.amount(), f.receiptId(), f.id(), null, f.reason());
            jdbc.sql("UPDATE receipts SET status = ?, review_reason = ?, updated_at = app_now() WHERE id = ?")
                    .params(to.name(), done ? null : "REFUND_FAILED", f.receiptId()).update();
            if (done) jdbc.sql("UPDATE session_funds SET status = 'REFUNDED', updated_at = app_now() WHERE receipt_id = ?").param(f.receiptId()).update();
        } else {
            ledger.moveFund(State.REFUNDING, to, f.amount(), f.receiptId(), f.sessionId(), f.id(), f.reason(), AppTime.now());
            // A session refunded after its payout stays PAID_OUT.
            if (!f.partial()) {
                jdbc.sql("UPDATE session_funds SET status = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ? AND status = 'REFUNDING'")
                        .params(to.name(), f.receiptId(), f.sessionId()).update();
            }
        }
        if (!done) {
            // Only the learner can correct the account; the admin's next order then takes the new one.
            if (f.bankCode() != null) {
                payer(f.receiptId()).ifPresent(p -> notifier.send(p.learnerId(), "REFUND_FAILED", "Chưa hoàn được " + money(f.amount()) + " vào tài khoản của bạn",
                        "Tiền không mất, quản trị viên sẽ hoàn lại. Kiểm tra tài khoản nhận tiền hoàn trong Hồ sơ.", "PROFILE", null));
            }
            return;
        }
        payer(f.receiptId()).ifPresent(p -> {
            outbox.add(TOPIC, p.planId().toString(), "PaymentRefunded",
                    Map.of("chargeId", p.chargeId(), "planId", p.planId(), "amount", f.amount(), "reason", f.reason()));
            notifier.send(p.learnerId(), "PAYMENT_REFUNDED", "Đã hoàn " + money(f.amount()),
                    "Hóa đơn " + p.code() + ": đã hoàn " + (f.bankCode() == null ? "theo giao dịch gốc " + f.providerTxn() : "vào tài khoản nhận tiền hoàn của bạn") + ".", p.planId());
        });
    }

    /** Admin sends waiting money back by hand: the whole transaction, or the part of one session. */
    @Transactional
    public void byHand(UUID receiptId, UUID sessionId, UUID admin, String note) {
        String row = sessionId == null ? "SELECT amount, status, false AS partial FROM receipts WHERE id = :receipt"
                : "SELECT amount, CASE WHEN " + STUCK + " THEN 'REVIEW' ELSE status END AS status, false AS partial FROM session_funds s"
                        + " WHERE receipt_id = :receipt AND session_id = :session";
        Stuck r = jdbc.sql(row + " FOR UPDATE").param("receipt", receiptId).param("session", sessionId)
                .query(Stuck.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RECEIPT_NOT_FOUND", "Không tìm thấy giao dịch"));
        List<Part> refused = List.of();
        if (sessionId != null && !"REVIEW".equals(r.status())) { // locked above: two admins at once order one refund
            // Exactly these parts: one the partner refuses from here on waits for the next order.
            refused = jdbc.sql("SELECT id, amount FROM refunds WHERE receipt_id = ? AND session_id = ? AND partial AND status = 'FAILED' AND retried_by IS NULL FOR UPDATE")
                    .params(receiptId, sessionId).query(Part.class).list();
            if (!refused.isEmpty()) r = new Stuck(refused.stream().mapToLong(Part::amount).sum(), "REVIEW", true);
        }
        if (!"REVIEW".equals(r.status())) throw new ApiException(HttpStatus.CONFLICT, "RECEIPT_NOT_WAITING", "Giao dịch này đã được xử lý");
        if (sessionId == null) {
            jdbc.sql("UPDATE receipts SET status = 'REFUNDING', review_reason = NULL, updated_at = app_now() WHERE id = ?").param(receiptId).update();
        } else if (!r.partial()) {
            jdbc.sql("UPDATE session_funds SET status = 'REFUNDING', updated_at = app_now() WHERE receipt_id = ? AND session_id = ? AND status = 'REVIEW'")
                    .params(receiptId, sessionId).update();
        }
        UUID refund = order(receiptId, sessionId, r.amount(), "MANUAL", admin, note, r.partial());
        if (r.partial()) {
            jdbc.sql("UPDATE refunds SET retried_by = :refund WHERE id IN (:ids)").param("refund", refund)
                    .param("ids", refused.stream().map(Part::id).toList()).update();
        }
        if (sessionId == null) ledger.wholeRefund(State.REVIEW, State.REFUNDING, r.amount(), receiptId, refund, admin, "MANUAL");
        else ledger.byAdmin(State.REVIEW, State.REFUNDING, r.amount(), receiptId, sessionId, refund, admin, "MANUAL");
    }

    public List<Waiting> waiting() {
        return jdbc.sql("""
                SELECT w.id, w.session_id, r.provider, r.provider_txn, w.amount, r.paid_at, r.content, w.review_reason, c.code AS charge_code, c.plan_id,
                       c.learner_id, (SELECT f.reason FROM refunds f WHERE f.receipt_id = w.id AND f.session_id IS NOT DISTINCT FROM w.session_id
                                      AND f.partial = w.partial ORDER BY f.created_at DESC LIMIT 1) AS refund_reason
                FROM (SELECT id, NULL::uuid AS session_id, amount, review_reason, false AS partial FROM receipts WHERE status = 'REVIEW'
                      UNION ALL SELECT receipt_id, session_id, amount, 'REFUND_FAILED', false FROM session_funds s WHERE %s
                      UNION ALL SELECT receipt_id, session_id, amount, 'REFUND_FAILED', true FROM (%s) p) w
                JOIN receipts r ON r.id = w.id LEFT JOIN charges c ON c.id = r.charge_id ORDER BY r.paid_at, r.id, w.session_id""".formatted(STUCK, STUCK_PARTS))
                .query(Waiting.class).list();
    }

    /** Over all invoices of the plan: a late or double payment may belong to an earlier one. penalty: only those of this penalty. */
    public List<Returned> ofPlan(UUID planId, UUID penalty) {
        return jdbc.sql("""
                SELECT * FROM (
                    SELECT DISTINCT ON (f.receipt_id, f.session_id, CASE WHEN f.partial THEN f.id END) r.provider_txn, f.amount, r.paid_at,
                           CASE f.status WHEN 'DONE' THEN 'REFUNDED' WHEN 'FAILED' THEN 'REVIEW' ELSE 'REFUNDING' END AS status,
                           f.reason, f.updated_at, c.kind, f.session_id, %s AS account
                    FROM refunds f JOIN receipts r ON r.id = f.receipt_id JOIN charges c ON c.id = r.charge_id
                    WHERE f.retried_by IS NULL AND c.plan_id = :plan AND (:penalty::text IS NULL OR c.plan_version = :penalty)
                    ORDER BY f.receipt_id, f.session_id, CASE WHEN f.partial THEN f.id END, f.created_at DESC) last
                ORDER BY updated_at DESC, provider_txn, session_id""".formatted(Accounts.NAMED))
                .param("plan", planId).param("penalty", penalty == null ? null : penalty.toString()).query(Returned.class).list();
    }

    /** Orders not sent yet, or sent and still unanswered. where is fixed SQL of the caller: f = refunds, r = receipts. */
    public List<Refund> find(String where, Object... params) {
        return jdbc.sql(SELECT + " WHERE " + where + " ORDER BY f.updated_at LIMIT 50").params(params).query(Refund.class).list();
    }

    public void sent(UUID id) {
        jdbc.sql("UPDATE refunds SET status = 'SENT', sent_at = app_now(), updated_at = app_now() WHERE id = ? AND status = 'PENDING'").param(id).update();
    }

    public void sentByPaypal(UUID id, PaypalClient.Order order) {
        jdbc.sql("UPDATE refunds SET status = 'SENT', paypal_batch = ?, usd = ?, sent_at = app_now(), updated_at = app_now() WHERE id = ? AND status = 'PENDING'")
                .params(order.batchId(), order.usd(), id).update();
    }

    /** Asked the partner and got no final answer: ask again in a minute, or send again if it never received the order. */
    public void stillOpen(UUID id, boolean received) {
        jdbc.sql("UPDATE refunds SET status = ?, updated_at = app_now() WHERE id = ? AND status = 'SENT'").params(received ? "SENT" : "PENDING", id).update();
    }

    private Optional<Payer> payer(UUID receiptId) {
        return jdbc.sql("SELECT c.id AS charge_id, c.code, c.plan_id, c.learner_id FROM receipts r JOIN charges c ON c.id = r.charge_id WHERE r.id = ?")
                .param(receiptId).query(Payer.class).optional();
    }

    private static String explain(String reason) {
        return switch (reason) {
            case "LATE" -> "thanh toán sau hạn.";
            case "MISMATCH" -> "số tiền nhận được khác số tiền hóa đơn.";
            case "DUPLICATE" -> "kỳ học đã được thanh toán bằng giao dịch khác.";
            case "PLAN_EXPIRED" -> "không chốt được lịch học.";
            case "SESSION" -> "buổi học không diễn ra.";
            case "PRICE_DROP" -> "hoàn phần chênh do đổi hình thức học.";
            case "SHORT" -> "hoàn phần thời lượng buổi học bị thiếu.";
            case "PENALTY" -> "hoàn tiền phạt, bạn không phải đóng khoản này.";
            default -> "hoàn theo xử lý của quản trị viên.";
        };
    }

    public static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + "đ"; }
}
