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
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;

/**
 * Refund orders by original transaction (spec 2026-12-10, mục 4.1). An order is saved before it is sent (PaymentJobs) and keeps its
 * id: the partner refunds once however often it arrives. A refused order leaves the money to the admin, who orders a new one.
 */
@Service
public class Refunds {
    private static final Logger log = LoggerFactory.getLogger(Refunds.class);
    public static final String TOPIC = "payment.events";

    public record Refund(UUID id, UUID receiptId, String provider, String providerTxn, long amount, String reason, String status) {}
    /** What the learner sees of money that did not pay for the schedule: one row per transaction, with its last refund order. */
    public record Returned(String providerTxn, long amount, OffsetDateTime paidAt, String status, String reason, OffsetDateTime updatedAt) {}
    /** Money waiting for an admin; the invoice fields are empty when nobody knows what it pays. */
    public record Waiting(UUID id, String provider, String providerTxn, long amount, OffsetDateTime paidAt, String content, String reviewReason,
                          String chargeCode, UUID planId, UUID learnerId, String refundReason) {}
    record Receipt(UUID id, long amount, String status) {}
    record Payer(UUID chargeId, String code, UUID planId, UUID learnerId) {}

    private static final String SELECT = """
            SELECT f.id, f.receipt_id, r.provider, r.provider_txn, f.amount, f.reason, f.status
            FROM refunds f JOIN receipts r ON r.id = f.receipt_id""";

    private final JdbcClient jdbc;
    private final Ledger ledger;
    private final Outbox outbox;
    private final Notifier notifier;

    Refunds(JdbcClient jdbc, Ledger ledger, Outbox outbox, Notifier notifier) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.outbox = outbox;
        this.notifier = notifier;
    }

    /** The order for a transaction just marked REFUNDING. actor: the admin, null when the system decided. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID order(UUID receiptId, long amount, String reason, UUID actor, String note) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO refunds (id, receipt_id, amount, reason, status, requested_by, note) VALUES (?, ?, ?, ?, 'PENDING', ?, ?)")
                .params(id, receiptId, amount, reason, actor, note).update();
        long ordered = jdbc.sql("SELECT sum(amount) FROM refunds WHERE receipt_id = ? AND status <> 'FAILED'").param(receiptId).query(Long.class).single();
        long received = jdbc.sql("SELECT amount FROM receipts WHERE id = ?").param(receiptId).query(Long.class).single();
        if (ordered > received) throw new IllegalStateException("Refunds " + ordered + " of receipt " + receiptId + " exceed " + received);
        payer(receiptId).ifPresent(p -> notifier.send(p.learnerId(), "PAYMENT_REFUNDING", "Đang hoàn " + money(amount),
                "Hóa đơn " + p.code() + ": " + explain(reason), p.planId()));
        return id;
    }

    /** The partner's final answer (webhook or lookup). The same answer twice changes nothing. */
    @Transactional
    public void answered(UUID refundId, String result) {
        if (!List.of("OK", "REJECTED").contains(result)) return;
        Refund f = jdbc.sql(SELECT + " WHERE f.id = ? FOR UPDATE").param(refundId).query(Refund.class).optional().orElse(null);
        if (f == null) {
            log.warn("Result for unknown order {}", refundId);
            return;
        }
        if (!List.of("PENDING", "SENT").contains(f.status())) return;
        boolean done = "OK".equals(result);
        jdbc.sql("UPDATE refunds SET status = ?, updated_at = app_now() WHERE id = ?").params(done ? "DONE" : "FAILED", f.id()).update();
        ledger.move(State.REFUNDING, done ? State.REFUNDED : State.REVIEW, f.amount(), f.receiptId(), f.id(), null, f.reason());
        if (!done) {
            log.warn("Partner refused refund {} of transaction {} {}", f.id(), f.provider(), f.providerTxn());
            jdbc.sql("UPDATE receipts SET status = 'REVIEW', review_reason = 'REFUND_FAILED', updated_at = app_now() WHERE id = ?")
                    .param(f.receiptId()).update();
            return;
        }
        jdbc.sql("UPDATE receipts SET status = 'REFUNDED', updated_at = app_now() WHERE id = ?").param(f.receiptId()).update();
        jdbc.sql("UPDATE session_funds SET status = 'REFUNDED', updated_at = app_now() WHERE receipt_id = ?").param(f.receiptId()).update();
        payer(f.receiptId()).ifPresent(p -> {
            outbox.add(TOPIC, p.planId().toString(), "PaymentRefunded",
                    Map.of("chargeId", p.chargeId(), "planId", p.planId(), "amount", f.amount(), "reason", f.reason()));
            notifier.send(p.learnerId(), "PAYMENT_REFUNDED", "Đã hoàn " + money(f.amount()),
                    "Hóa đơn " + p.code() + ": đã hoàn theo giao dịch gốc " + f.providerTxn() + ".", p.planId());
        });
    }

    /** Admin sends waiting money back by hand. */
    @Transactional
    public void byHand(UUID receiptId, UUID admin, String note) {
        Receipt r = jdbc.sql("SELECT id, amount, status FROM receipts WHERE id = ? FOR UPDATE").param(receiptId).query(Receipt.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RECEIPT_NOT_FOUND", "Không tìm thấy giao dịch"));
        if (!"REVIEW".equals(r.status())) throw new ApiException(HttpStatus.CONFLICT, "RECEIPT_NOT_WAITING", "Giao dịch này đã được xử lý");
        jdbc.sql("UPDATE receipts SET status = 'REFUNDING', review_reason = NULL, updated_at = app_now() WHERE id = ?").param(r.id()).update();
        UUID refund = order(r.id(), r.amount(), "MANUAL", admin, note);
        ledger.move(State.REVIEW, State.REFUNDING, r.amount(), r.id(), refund, admin, "MANUAL");
    }

    public List<Waiting> waiting() {
        return jdbc.sql("""
                SELECT r.id, r.provider, r.provider_txn, r.amount, r.paid_at, r.content, r.review_reason, c.code AS charge_code, c.plan_id, c.learner_id,
                       (SELECT f.reason FROM refunds f WHERE f.receipt_id = r.id ORDER BY f.created_at DESC LIMIT 1) AS refund_reason
                FROM receipts r LEFT JOIN charges c ON c.id = r.charge_id WHERE r.status = 'REVIEW' ORDER BY r.paid_at, r.id""")
                .query(Waiting.class).list();
    }

    /** Over all invoices of the plan: a late or double payment may belong to an earlier one. */
    public List<Returned> ofPlan(UUID planId) {
        return jdbc.sql("""
                SELECT r.provider_txn, r.amount, r.paid_at, r.status, f.reason, r.updated_at
                FROM receipts r JOIN charges c ON c.id = r.charge_id
                JOIN LATERAL (SELECT reason FROM refunds WHERE receipt_id = r.id ORDER BY created_at DESC LIMIT 1) f ON true
                WHERE c.plan_id = ? ORDER BY r.paid_at DESC, r.id""").param(planId).query(Returned.class).list();
    }

    /** Orders not sent yet, or sent and still unanswered. where is fixed SQL of the caller: f = refunds, r = receipts. */
    public List<Refund> find(String where, Object... params) {
        return jdbc.sql(SELECT + " WHERE " + where + " ORDER BY f.updated_at LIMIT 50").params(params).query(Refund.class).list();
    }

    public void sent(UUID id) {
        jdbc.sql("UPDATE refunds SET status = 'SENT', sent_at = app_now(), updated_at = app_now() WHERE id = ? AND status = 'PENDING'").param(id).update();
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
            default -> "hoàn theo xử lý của quản trị viên.";
        };
    }

    public static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + "đ"; }
}
