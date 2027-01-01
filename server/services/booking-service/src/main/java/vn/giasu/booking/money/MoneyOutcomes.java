package vn.giasu.booking.money;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Schedule;
import vn.giasu.common.events.Outbox;

/**
 * Tells payment-service what each session (and each penalty) means for the money, as a numbered history with business times
 * (spec 2026-12-10, mục 6). The session's answer is always derived from its state and its case, so no transition can forget one.
 * Callers hold the session row lock, which also keeps the versions in order.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MoneyOutcomes {
    public static final String TOPIC = "booking.events";

    /** ACCEPTED, ABSENCE_CONFIRMED, FORFEITED: the tutor has earned it. REOPENED: held again. REFUND: back to the learner. PARTIAL: only for minutes of 120. */
    public enum Session { ACCEPTED, ABSENCE_CONFIRMED, FORFEITED, LOCKED, REOPENED, REFUND, PARTIAL }
    /** DUE: payable until the deadline. CLOSED: no longer payable. KEEP: paid and it stands. */
    public enum Penalty { DUE, CLOSED, LOCKED, KEEP, REFUND }

    /** One version of one subject: the session itself, or the incident whose penalty this is. */
    public record Outcome(UUID subjectId, int version, String subject, UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, String outcome,
                          OffsetDateTime at, LocalDate serviceDate, OffsetDateTime deadline, UUID caseId, Integer minutes, Long price) {}
    record State(String status, OffsetDateTime startAt, UUID learnerId, UUID cancelledBy, UUID openCase, boolean openCheck, Integer refundMinutes, Long price) {}
    record Missing(UUID id, OffsetDateTime at) {}

    static final String SELECT = """
            SELECT o.subject_id, o.version, o.subject, o.session_id, s.plan_id, s.learner_id, s.tutor_id, o.outcome, o.at, o.service_date, o.deadline, o.case_id, o.minutes, o.price
            FROM money_outcomes o JOIN sessions s ON s.id = o.session_id""";

    private final JdbcClient jdbc;
    private final Outbox outbox;

    MoneyOutcomes(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    /** Publishes what the session means now, if that changed. at: when it happened, not when a job found out. */
    public void session(UUID id, OffsetDateTime at) {
        State s = jdbc.sql("""
                SELECT status, start_at, learner_id, cancelled_by, refund_minutes, price,
                       (SELECT c.id FROM cases c WHERE c.session_id = sessions.id AND c.status <> 'DECIDED') AS open_case,
                       EXISTS (SELECT 1 FROM session_checks k WHERE k.session_id = sessions.id AND k.closed_at IS NULL) AS open_check FROM sessions WHERE id = ?""")
                .param(id).query(State.class).single();
        Session now = of(s);
        Optional<Outcome> last = last(id);
        if (last.isEmpty() ? now == Session.REOPENED : last.get().outcome().equals(now.name())) return;
        add(id, last, "SESSION", id, now.name(), at, date(s.startAt()), null, s.openCase(), now == Session.PARTIAL ? s.refundMinutes() : null,
                now == Session.PARTIAL ? s.price() : null);
    }

    public void penalty(UUID incidentId, UUID sessionId, Penalty outcome, OffsetDateTime at, OffsetDateTime deadline) {
        Optional<Outcome> last = last(incidentId);
        if (last.isPresent() && last.get().outcome().equals(outcome.name()) && outcome != Penalty.DUE) return;
        add(incidentId, last, "PENALTY", sessionId, outcome.name(), at, date(at), deadline, null, null, null);
    }

    /** The learner already got this session's money back once: it cannot be taught again without a new payment. */
    public boolean refunded(UUID sessionId) {
        return jdbc.sql("SELECT count(*) FROM money_outcomes WHERE subject_id = ? AND outcome = 'REFUND'").param(sessionId).query(Long.class).single() > 0;
    }

    private static Session of(State s) {
        if (s.openCase() != null || s.openCheck()) return Session.LOCKED;
        return switch (s.status()) {
            case "CONFIRMED" -> Session.ACCEPTED;
            case "LEARNER_ABSENT" -> Session.ABSENCE_CONFIRMED;
            case "FORFEITED" -> Session.FORFEITED;
            // P06: what the learner called off is not refunded (only old rows: today that ends in FORFEITED).
            case "CANCELLED" -> s.learnerId().equals(s.cancelledBy()) ? Session.FORFEITED : Session.REFUND;
            case "FAILED_TUTOR" -> Session.REFUND;
            case "PARTIAL_REFUND" -> Session.PARTIAL;
            case "LOCKED", "LEARNER_ABSENT_PENDING", "DISPUTED", "TUTOR_ABSENT_REPORTED" -> Session.LOCKED;
            default -> Session.REOPENED;
        };
    }

    private void add(UUID subject, Optional<Outcome> last, String kind, UUID session, String outcome, OffsetDateTime at, LocalDate serviceDate,
                     OffsetDateTime deadline, UUID caseId, Integer minutes, Long price) {
        jdbc.sql("""
                INSERT INTO money_outcomes (subject_id, version, subject, session_id, outcome, at, service_date, deadline, case_id, minutes, price)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(subject, last.map(Outcome::version).orElse(0) + 1, kind, session, outcome, at, serviceDate, deadline, caseId, minutes, price).update();
        Outcome o = last(subject).orElseThrow();
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("subjectId", o.subjectId());
        event.put("version", o.version());
        event.put("subject", o.subject());
        event.put("sessionId", o.sessionId());
        event.put("planId", o.planId());
        event.put("learnerId", o.learnerId());
        event.put("tutorId", o.tutorId());
        event.put("outcome", o.outcome());
        event.put("at", o.at().toInstant().toString());
        event.put("serviceDate", o.serviceDate().toString());
        event.put("deadline", o.deadline() == null ? null : o.deadline().toInstant().toString());
        event.put("caseId", o.caseId());
        event.put("minutes", o.minutes());
        event.put("price", o.price());
        outbox.add(TOPIC, o.planId().toString(), "SESSION".equals(kind) ? "SessionOutcome" : "PenaltyOutcome", event);
    }

    private Optional<Outcome> last(UUID subject) {
        return jdbc.sql(SELECT + " WHERE o.subject_id = ? ORDER BY o.version DESC LIMIT 1").param(subject).query(Outcome.class).optional();
    }

    /** Everything after the version payment already has, oldest first. */
    public List<Outcome> after(UUID subject, int version) {
        return jdbc.sql(SELECT + " WHERE o.subject_id = ? AND o.version > ? ORDER BY o.version").params(subject, version).query(Outcome.class).list();
    }

    /** Sessions settled before outcomes were kept, or seeded: publishes each once, with the time on the session. */
    public int publishMissing() {
        List<Missing> missing = jdbc.sql("""
                SELECT s.id, coalesce((SELECT max(c.decided_at) FROM cases c WHERE c.session_id = s.id),
                                      CASE s.status WHEN 'CONFIRMED' THEN s.confirmed_at WHEN 'LEARNER_ABSENT' THEN s.absent_deadline
                                                    WHEN 'CANCELLED' THEN s.cancel_deadline END, s.updated_at) AS at
                FROM sessions s
                WHERE s.plan_id IS NOT NULL AND s.status NOT IN ('HELD', 'RELEASED', 'CHANGE_HELD', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED_PENDING_CONFIRM', 'CANCEL_REPORTED', 'MAKEUP_PENDING')
                  AND NOT EXISTS (SELECT 1 FROM money_outcomes o WHERE o.subject_id = s.id)
                ORDER BY s.start_at LIMIT 500 FOR UPDATE OF s""").query(Missing.class).list();
        missing.forEach(m -> session(m.id(), m.at()));
        return missing.size();
    }

    private static LocalDate date(OffsetDateTime t) { return t.atZoneSameInstant(Schedule.ZONE).toLocalDate(); }
}
