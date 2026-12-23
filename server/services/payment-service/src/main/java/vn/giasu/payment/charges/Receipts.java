package vn.giasu.payment.charges;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.time.AppTime;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/**
 * Money that came in (spec 2026-12-10, mục 4.1): each transaction is recorded once, with what was really received, and decided in the
 * same database transaction: it pays its invoice and is held per session, it is refunded, or it waits for an admin.
 */
@Service
public class Receipts {
    private static final Logger log = LoggerFactory.getLogger(Receipts.class);

    /** chargeId is null when the transaction names no known invoice. reference: the bank's own, may be empty. payload: the report as received. */
    public record Incoming(String provider, String providerTxn, UUID chargeId, long amount, OffsetDateTime paidAt, String content, String reference,
                           String payload) {}

    private final JdbcClient jdbc;
    private final Charges charges;
    private final Refunds refunds;
    private final Settlement settlement;
    private final JsonMapper json;
    private final Ledger ledger;
    private final Outbox outbox;
    private final ProcessedEvents processed;
    private final Notifier notifier;

    Receipts(JdbcClient jdbc, Charges charges, Refunds refunds, Settlement settlement, JsonMapper json, Ledger ledger, Outbox outbox,
             ProcessedEvents processed, Notifier notifier) {
        this.jdbc = jdbc;
        this.charges = charges;
        this.refunds = refunds;
        this.settlement = settlement;
        this.json = json;
        this.ledger = ledger;
        this.outbox = outbox;
        this.processed = processed;
        this.notifier = notifier;
    }

    /** The partner's report on one of its payment pages (webhook, or the answer to "Kiểm tra trạng thái"). */
    @Transactional
    public void onPartnerReport(PartnerClient.PaymentReport r, String payload) {
        if ("FAILED".equals(r.status())) {
            charges.fail(r.chargeId(), r.reason());
        } else if ("PAID".equals(r.status()) && r.providerRef() != null && r.paidAmount() != null) {
            record(new Incoming(Charges.PARTNER_MOCK, r.providerRef(), r.chargeId(), r.paidAmount(), r.paidAt() == null ? AppTime.now() : r.paidAt(),
                    "", "", payload));
        }
    }

    /**
     * The invoice row is locked first, so two transactions for one invoice are decided one after the other. Returns false when this
     * transaction was already recorded.
     */
    @Transactional
    public boolean record(Incoming in) {
        Charges.Charge c = in.chargeId() == null ? null
                : charges.forUpdate(in.chargeId()).filter(found -> found.provider().equals(in.provider())).orElse(null);
        if (reportedUnderItsOtherId(in)) return false;
        String refund = c == null ? null : refundReason(c, in);
        State state = c == null ? State.REVIEW : refund == null ? State.HELD : State.REFUNDING;
        UUID id = UUID.randomUUID();
        int added = jdbc.sql("""
                INSERT INTO receipts (id, provider, provider_txn, charge_id, amount, paid_at, content, reference, payload, status, review_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (provider, provider_txn) DO NOTHING""")
                .params(id, in.provider(), in.providerTxn(), c == null ? null : c.id(), in.amount(), in.paidAt(), in.content(), in.reference(), in.payload(),
                        state == State.HELD ? "ALLOCATED" : state.name(), c == null ? "NO_INVOICE" : null)
                .update();
        if (added == 0) return false; // the same transaction reported again
        switch (state) {
            case HELD -> hold(c, id, in.amount(), in.paidAt());
            case REFUNDING -> {
                ledger.move(State.EXTERNAL, state, in.amount(), id, refunds.order(id, null, in.amount(), refund, null, ""), refund);
                // The partner's page takes one payment only, so after a wrong amount the learner needs a new request.
                if ("MISMATCH".equals(refund) && Charges.PARTNER_MOCK.equals(c.provider())) charges.fail(c.id(), null);
            }
            default -> {
                log.warn("Transaction {} {} of {} VND matches no invoice, waiting for an admin", in.provider(), in.providerTxn(), in.amount());
                ledger.move(State.EXTERNAL, state, in.amount(), id, null, "NO_INVOICE");
            }
        }
        return true;
    }

    /**
     * SePay's webhook calls a transfer by number, its API by UUID. The same bank reference, amount and second under the other kind of id
     * is the same money; under the same kind of id it is another transfer.
     */
    private boolean reportedUnderItsOtherId(Incoming in) {
        return !in.reference().isEmpty() && jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM receipts WHERE provider = ? AND reference = ? AND amount = ? AND paid_at = ?
                    AND (position('-' IN provider_txn) > 0) <> ?)""")
                .params(in.provider(), in.reference(), in.amount(), in.paidAt(), in.providerTxn().contains("-")).query(Boolean.class).single();
    }

    /** The deadline is judged by when the learner paid, not by when the report arrived. Payments are never added up. */
    private String refundReason(Charges.Charge c, Incoming in) {
        if ("PAID".equals(c.status()) || "VOID".equals(c.status())) return "DUPLICATE";
        if (Charges.PENALTY.equals(c.kind())) {
            // Locked: two invoices of one penalty are decided one after the other, and booking's next outcome waits.
            if ("REFUND".equals(settlement.outcome(penalty(c), true).orElseThrow().outcome())) return "PENALTY";
            if (charges.latest(c.planId(), penalty(c)).filter(p -> "PAID".equals(p.status())).isPresent()) return "DUPLICATE";
        }
        if (in.paidAt().isAfter(c.expiresAt())) return "LATE";
        return in.amount() != c.amount() ? "MISMATCH" : null;
    }

    private void hold(Charges.Charge c, UUID receipt, long amount, OffsetDateTime paidAt) {
        jdbc.sql("UPDATE charges SET status = 'PAID', updated_at = app_now() WHERE id = ?").param(c.id()).update();
        jdbc.sql("""
                INSERT INTO session_funds (receipt_id, session_id, charge_id, amount, status, kind, subject_id, tutor_id, fee_percent)
                SELECT ?, i.session_id, i.charge_id, i.amount, 'HELD', CASE WHEN c.kind IN ('PLAN', 'RENEWAL') THEN 'SESSION' ELSE c.kind END,
                       CASE c.kind WHEN 'PENALTY' THEN c.plan_version::uuid ELSE i.session_id END, c.tutor_id, c.fee_percent
                FROM charge_items i JOIN charges c ON c.id = i.charge_id WHERE i.charge_id = ?""").params(receipt, c.id()).update();
        ledger.moveSessions(State.EXTERNAL, State.HELD, receipt, c.kind());
        if (Charges.PENALTY.equals(c.kind())) {
            settlement.penaltyPaid(penalty(c));
            notifier.send(c.learnerId(), "PAYMENT_RECEIVED", "Đã nhận " + Refunds.money(amount), "Hóa đơn " + c.code() + ": đang mở khóa buổi học.", c.planId());
            return;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("chargeId", c.id());
        event.put("planId", c.planId());
        boolean topUp = Charges.TOP_UP.equals(c.kind());
        event.put(topUp ? "changeId" : "planVersion", c.planVersion());
        event.put("kind", c.kind());
        event.put("amount", amount);
        event.put("paidAt", paidAt.toInstant().toString()); // booking judges its hold by this, not by when the event arrives
        event.put("sessionIds", charges.items(c.id()).stream().map(Charges.Item::sessionId).toList());
        outbox.add(Refunds.TOPIC, c.planId().toString(), topUp ? "TopUpPaid" : "PaymentSucceeded", event);
        notifier.send(c.learnerId(), "PAYMENT_RECEIVED", "Đã nhận " + Refunds.money(amount), "Hóa đơn " + c.code() + ": đang xác nhận lịch học.", c.planId());
    }

    private static UUID penalty(Charges.Charge c) { return UUID.fromString(c.planVersion()); }

    /**
     * booking.events: PlanConfirmed stamps the invoice of a period or of a slot change; PlanConfirmFailed sends back everything it held;
     * PriceDropped sends back the difference; outcomes move the money. Repeats are ignored.
     */
    @Transactional
    public void onBookingEvent(ProcessedEvents.Event e) {
        if (!processed.firstTime(e.eventId())) return;
        if (List.of("SessionOutcome", "PenaltyOutcome").contains(e.type())) settlement.apply(json.treeToValue(e.payload(), BookingClient.Outcome.class));
        if ("PriceDropped".equals(e.type())) settlement.priceDropped(json.treeToValue(e.payload(), Settlement.PriceDrop.class));
        if (!List.of("PlanConfirmed", "PlanConfirmFailed").contains(e.type()) || e.payload().get("chargeId") == null) return;
        UUID chargeId = UUID.fromString(e.payload().get("chargeId").asString());
        if ("PlanConfirmed".equals(e.type())) {
            jdbc.sql("UPDATE charges SET plan_confirmed_at = coalesce(plan_confirmed_at, app_now()), updated_at = app_now() WHERE id = ?")
                    .param(chargeId).update();
            settlement.topUpConfirmed(chargeId);
            return;
        }
        Charges.Charge c = charges.forUpdate(chargeId).orElse(null);
        if (c == null || !"PAID".equals(c.status())) return;
        if (c.planConfirmedAt() != null) {
            log.error("Booking refused charge {} after confirming its plan; the money stays held", chargeId);
            return;
        }
        UUID receipt = jdbc.sql("SELECT id FROM receipts WHERE charge_id = ? AND status = 'ALLOCATED' FOR UPDATE").param(c.id()).query(UUID.class).single();
        String reason = "ALREADY_CONFIRMED".equals(e.payload().path("reason").asString("")) ? "DUPLICATE" : "PLAN_EXPIRED";
        long held = jdbc.sql("SELECT sum(amount) FROM session_funds WHERE receipt_id = ? AND status = 'HELD'").param(receipt).query(Long.class).single();
        jdbc.sql("UPDATE charges SET status = 'VOID', updated_at = app_now() WHERE id = ?").param(c.id()).update();
        jdbc.sql("UPDATE receipts SET status = 'REFUNDING', updated_at = app_now() WHERE id = ?").param(receipt).update();
        jdbc.sql("UPDATE session_funds SET status = 'REFUNDING', updated_at = app_now() WHERE receipt_id = ?").param(receipt).update();
        ledger.moveSessions(State.HELD, State.REFUNDING, receipt, reason);
        refunds.order(receipt, null, held, reason, null, "");
    }
}
