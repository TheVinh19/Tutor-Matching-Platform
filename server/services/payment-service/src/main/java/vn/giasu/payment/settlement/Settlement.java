package vn.giasu.payment.settlement;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.fees.Fees;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;
import vn.giasu.payment.refunds.Refunds;

/**
 * Moves the money of a session, or of a penalty, to where booking's last outcome puts it (spec 2026-12-10, mục 4.2). Outcomes are
 * numbered per subject, so an old event that arrives late changes nothing. Times are booking's, not those of the event's arrival.
 */
@Service
public class Settlement {
    private static final Logger log = LoggerFactory.getLogger(Settlement.class);
    /** How many subjects booking answers for in one call. */
    private static final int CHUNK = 2000;

    /** One paid amount of one session. subjectId: whose outcome decides about it. */
    public record Fund(UUID receiptId, UUID sessionId, UUID chargeId, String kind, UUID subjectId, UUID tutorId, long amount, int feePercent, State status,
                       LocalDate serviceDate, OffsetDateTime eligibleAt) {}

    record Paid(UUID penaltyId, UUID sessionId, UUID chargeId, OffsetDateTime paidAt, UUID planId) {}

    public static final String SELECT = """
            SELECT receipt_id, session_id, charge_id, kind, subject_id, tutor_id, amount, fee_percent, status, service_date, eligible_at
            FROM session_funds""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final BookingClient booking;
    private final Ledger ledger;
    private final Refunds refunds;
    private final Outbox outbox;

    Settlement(JdbcClient jdbc, TransactionTemplate tx, BookingClient booking, Ledger ledger, Refunds refunds, Outbox outbox) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.booking = booking;
        this.ledger = ledger;
        this.refunds = refunds;
        this.outbox = outbox;
    }

    /** True when this outcome is newer than the one known. */
    public boolean apply(BookingClient.Outcome o) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            boolean penalty = "PENALTY".equals(o.subject());
            // Same order of locks as a payment: first the invoices, then the outcome.
            if (penalty) lockInvoices(o);
            int newer = jdbc.sql("""
                    INSERT INTO outcomes (subject_id, version, subject, session_id, plan_id, learner_id, tutor_id, outcome, at, service_date, deadline, case_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (subject_id) DO UPDATE SET version = excluded.version, outcome = excluded.outcome, at = excluded.at,
                        service_date = excluded.service_date, deadline = excluded.deadline, case_id = excluded.case_id
                    WHERE outcomes.version < excluded.version""")
                    .params(o.subjectId(), o.version(), o.subject(), o.sessionId(), o.planId(), o.learnerId(), o.tutorId(), o.outcome(), o.at(),
                            o.serviceDate(), o.deadline(), o.caseId()).update();
            if (newer == 0) return false;
            if (penalty && !"DUE".equals(o.outcome())) closeInvoices(o);
            funds(o.subjectId()).forEach(f -> settle(f, o));
            if (penalty && "DUE".equals(o.outcome())) reportPaid(o.subjectId()); // paid during a case, when booking could not take it
            return true;
        }));
    }

    public Optional<BookingClient.Outcome> outcome(UUID subject, boolean lock) {
        return jdbc.sql("""
                SELECT subject_id, version, subject, session_id, plan_id, learner_id, tutor_id, outcome, at, service_date, deadline, case_id
                FROM outcomes WHERE subject_id = ?""" + (lock ? " FOR UPDATE" : "")).param(subject).query(BookingClient.Outcome.class).optional();
    }

    /** Asks booking for what is missing about these subjects, instead of waiting for its events. Throws when booking does not answer. */
    public void pull(List<UUID> subjects) {
        for (int from = 0; from < subjects.size(); from += CHUNK) {
            List<BookingClient.Known> known = subjects.subList(from, Math.min(from + CHUNK, subjects.size())).stream()
                    .map(id -> new BookingClient.Known(id, outcome(id, false).map(BookingClient.Outcome::version).orElse(0))).toList();
            booking.outcomes(known).forEach(this::apply);
        }
    }

    /** A penalty just came in, in time: its money goes where the known outcome puts it, and booking unlocks the session, even one already given up. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void penaltyPaid(UUID penalty) {
        BookingClient.Outcome o = outcome(penalty, true).orElseThrow();
        funds(penalty).forEach(f -> settle(f, o));
        reportPaid(penalty);
    }

    private void reportPaid(UUID penalty) {
        jdbc.sql("""
                SELECT f.subject_id AS penalty_id, f.session_id, f.charge_id, r.paid_at, c.plan_id
                FROM session_funds f JOIN receipts r ON r.id = f.receipt_id JOIN charges c ON c.id = f.charge_id
                WHERE f.subject_id = ? AND f.status IN ('HELD', 'LOCKED', 'ELIGIBLE')""").param(penalty).query(Paid.class).optional()
                .ifPresent(p -> outbox.add(Refunds.TOPIC, p.planId().toString(), "PenaltyPaid", Map.of("penaltyId", p.penaltyId(),
                        "sessionId", p.sessionId(), "paidAt", p.paidAt().toInstant().toString(), "chargeId", p.chargeId())));
    }

    private List<Fund> funds(UUID subject) {
        return jdbc.sql(SELECT + " WHERE subject_id = ? ORDER BY receipt_id FOR UPDATE").param(subject).query(Fund.class).list();
    }

    private void settle(Fund f, BookingClient.Outcome o) {
        boolean penalty = "PENALTY".equals(f.kind());
        State target = switch (o.outcome()) {
            case "ACCEPTED", "ABSENCE_CONFIRMED", "FORFEITED", "DUE", "KEEP", "CLOSED" -> State.ELIGIBLE;
            case "LOCKED" -> State.LOCKED;
            case "REOPENED" -> State.HELD;
            case "REFUND" -> State.REFUNDING;
            default -> throw new IllegalArgumentException("Unknown outcome " + o.outcome() + " of " + o.subjectId());
        };
        switch (f.status()) {
            case HELD, LOCKED, ELIGIBLE, REVIEW -> {
                if (target == State.REFUNDING) {
                    if (f.status() != State.REVIEW) refund(f, o); // already refused once: the admin has it
                } else if (f.status() != target) {
                    move(f, target, o);
                } else if (target == State.ELIGIBLE && !penalty) {
                    // Earned again without seeing what came between: the 72 hours start over.
                    move(f, State.HELD, o);
                    move(new Fund(f.receiptId(), f.sessionId(), f.chargeId(), f.kind(), f.subjectId(), f.tutorId(), f.amount(), f.feePercent(),
                            State.HELD, null, null), target, o);
                }
            }
            case REFUNDING, REFUNDED -> { if (target == State.ELIGIBLE) owedToTutor(f); }
            default -> throw new IllegalStateException("Fund of session " + f.sessionId() + " is " + f.status());
        }
    }

    /** A penalty belongs to the month it was paid in; a session to the month it was held in. */
    private void move(Fund f, State to, BookingClient.Outcome o) {
        boolean earned = to == State.ELIGIBLE;
        OffsetDateTime paidAt = !earned || !"PENALTY".equals(f.kind()) ? null
                : jdbc.sql("SELECT paid_at FROM receipts WHERE id = ?").param(f.receiptId()).query(OffsetDateTime.class).single();
        OffsetDateTime at = paidAt != null && paidAt.isAfter(o.at()) ? paidAt : o.at();
        jdbc.sql("UPDATE session_funds SET status = ?, service_date = ?, eligible_at = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                .params(to.name(), !earned ? null : paidAt != null ? paidAt.atZoneSameInstant(AppTime.VN).toLocalDate() : o.serviceDate(),
                        earned ? at : null, f.receiptId(), f.sessionId()).update();
        ledger.moveFund(f.status(), to, f.amount(), f.receiptId(), f.sessionId(), null, o.outcome(), at);
    }

    private void refund(Fund f, BookingClient.Outcome o) {
        String reason = "PENALTY".equals(f.kind()) ? "PENALTY" : "SESSION";
        jdbc.sql("""
                UPDATE session_funds SET status = 'REFUNDING', service_date = NULL, eligible_at = NULL, updated_at = app_now()
                WHERE receipt_id = ? AND session_id = ?""").params(f.receiptId(), f.sessionId()).update();
        UUID order = refunds.order(f.receiptId(), f.sessionId(), f.amount(), reason, null, "");
        ledger.moveFund(f.status(), State.REFUNDING, f.amount(), f.receiptId(), f.sessionId(), order, reason, o.at());
    }

    /** The learner has the money back, then the tutor won the appeal: nothing is taken from the learner, an admin decides. */
    private void owedToTutor(Fund f) {
        long share = Fees.tutorShare(f.amount(), f.feePercent());
        if (share == 0) return;
        log.warn("Session {} was refunded but the tutor won it afterwards: {} VND left to an admin", f.sessionId(), share);
        jdbc.sql("""
                INSERT INTO recoveries (receipt_id, session_id, tutor_id, direction, amount) VALUES (?, ?, ?, 'TO_TUTOR', ?) ON CONFLICT DO NOTHING""")
                .params(f.receiptId(), f.sessionId(), f.tutorId(), share).update();
    }

    private void lockInvoices(BookingClient.Outcome o) {
        jdbc.sql("SELECT id FROM charges WHERE plan_id = ? AND plan_version = ? FOR UPDATE").params(o.planId(), o.subjectId().toString())
                .query(UUID.class).list();
    }

    /** The penalty can no longer be paid from that moment; a payment made before it still counts. */
    private void closeInvoices(BookingClient.Outcome o) {
        jdbc.sql("""
                UPDATE charges SET status = CASE status WHEN 'PENDING' THEN 'EXPIRED' ELSE status END, expires_at = least(expires_at, ?), updated_at = app_now()
                WHERE plan_id = ? AND plan_version = ? AND status IN ('PENDING', 'EXPIRED', 'FAILED')""")
                .params(o.at(), o.planId(), o.subjectId().toString()).update();
    }
}
