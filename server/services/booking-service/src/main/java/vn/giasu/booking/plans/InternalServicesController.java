package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.cases.Cases;

/**
 * Read-only facts for assessment-service (P16) and care-service (P18), plus opening a case from a support ticket.
 * Booking stays the owner of plans, sessions and cases; callers never write its database.
 */
@RestController
class InternalServicesController {
    record PlanSummary(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, UUID renewedFrom) {}
    /** Per learner who has studied: inputs of the 4 care tiers (P18). Windows are the last 30 days. */
    record CareSignal(UUID learnerId, long cancels30d, long absences30d, long disputes30d, long openCases, boolean restricted,
                      boolean endingWithoutRenewal, boolean lastTwoAbsent) {}
    record TicketCaseRequest(@NotNull UUID ticketId, @NotNull UUID authorId, @NotNull UUID sessionId, @NotBlank @Size(max = 2000) String reason) {}
    record CaseRef(UUID caseId) {}
    record QuoteSession(UUID id, OffsetDateTime startAt) {}
    /** What payment-service prices: the held sessions of one proposal version, the tutor's rank when it was sent (P15). */
    record PaymentQuote(UUID planId, UUID learnerId, UUID tutorId, String status, String version, OffsetDateTime holdExpiresAt, String mode,
                        Integer rank, UUID renewedFrom, List<QuoteSession> sessions) {}
    record TopUpSession(UUID id, OffsetDateTime startAt, long amount) {}
    /** What payment-service asks the learner to pay for an agreed slot change; sessions with their new times. */
    record TopUpQuote(UUID id, UUID planId, UUID learnerId, UUID tutorId, String status, OffsetDateTime expiresAt, String mode, long amount,
                      List<TopUpSession> sessions) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Cases cases;
    private final TutorClient tutors;
    private final SlotChanges changes;

    InternalServicesController(JdbcClient jdbc, Plans plans, Cases cases, TutorClient tutors, SlotChanges changes) {
        this.tutors = tutors;
        this.changes = changes;
        this.jdbc = jdbc;
        this.plans = plans;
        this.cases = cases;
    }

    @GetMapping("/api/v1/bookings/internal/plans/{id}/summary")
    PlanSummary summary(@PathVariable UUID id) {
        Plans.Plan p = plans.get(id);
        return new PlanSummary(p.id(), p.learnerId(), p.tutorId(), p.subjectCode(), p.levelCode(), p.status(), p.renewedFrom());
    }

    /** The period with every period before and after it by renewal, oldest first. A renewal that was refused is in the list too. */
    @GetMapping("/api/v1/bookings/internal/plans/{id}/chain")
    List<PlanSummary> chain(@PathVariable UUID id) {
        plans.get(id); // 404 for an unknown period
        return jdbc.sql("""
                WITH RECURSIVE chain AS (
                    SELECT id, renewed_from FROM plans WHERE id = ?
                    UNION
                    SELECT p.id, p.renewed_from FROM plans p JOIN chain c ON p.id = c.renewed_from OR p.renewed_from = c.id)
                SELECT p.id, p.learner_id, p.tutor_id, p.subject_code, p.level_code, p.status, p.renewed_from
                FROM plans p JOIN chain c ON c.id = p.id ORDER BY p.renewed_from IS NOT NULL, p.created_at, p.id""").param(id).query(PlanSummary.class).list();
    }

    @GetMapping("/api/v1/bookings/internal/plans/{id}/payment-quote")
    PaymentQuote paymentQuote(@PathVariable UUID id) {
        Plans.Plan p = plans.get(id);
        int rank = jdbc.sql("SELECT coalesce(tutor_rank, 0) FROM plans WHERE id = ?").param(id).query(Integer.class).single();
        if (rank == 0 && "PROPOSED".equals(p.status())) rank = tutors.requireApproved(p.tutorId()).rank(); // proposed before ranks were kept
        List<QuoteSession> sessions = jdbc.sql("SELECT id, start_at FROM sessions WHERE plan_id = ? AND status = 'HELD' ORDER BY start_at")
                .param(id).query(QuoteSession.class).list();
        return new PaymentQuote(p.id(), p.learnerId(), p.tutorId(), p.status(), PlanPayments.version(p), p.holdExpiresAt(), p.mode(),
                rank == 0 ? null : rank, p.renewedFrom(), sessions);
    }

    @GetMapping("/api/v1/bookings/internal/slot-changes/{id}/payment-quote")
    @Transactional(readOnly = true)
    TopUpQuote topUpQuote(@PathVariable UUID id) {
        SlotChangeController.SlotChange c = changes.get(id);
        Plans.Plan p = plans.get(c.planId());
        return new TopUpQuote(c.id(), p.id(), p.learnerId(), p.tutorId(), c.status(), c.expiresAt(), c.toMode(), c.amount(),
                changes.items(id).stream().map(i -> new TopUpSession(i.sessionId(), i.newStart(), i.amount())).toList());
    }

    // shortcut: one row per learner who ever had a confirmed period; page it when learners number in the tens of thousands.
    @GetMapping("/api/v1/bookings/internal/care/signals")
    List<CareSignal> careSignals() {
        return jdbc.sql("""
                WITH learners AS (
                    SELECT DISTINCT learner_id FROM plans
                    WHERE status IN ('CONFIRMED', 'HOAN_TAT_NGHIA_VU', 'KET_THUC_CO_HOAN_MOT_PHAN', 'HET_KY_CON_NGHIA_VU'))
                SELECT l.learner_id,
                    (SELECT count(*) FROM session_incidents i WHERE i.learner_id = l.learner_id AND i.kind IN ('LEARNER_EARLY', 'LEARNER_LATE', 'LEARNER_REPEAT')
                        AND i.created_at > app_now() - interval '30 days') AS cancels30d,
                    (SELECT count(*) FROM session_incidents i WHERE i.learner_id = l.learner_id AND i.kind = 'LEARNER_ABSENT'
                        AND i.result IS DISTINCT FROM 'WITHDRAWN' AND i.created_at > app_now() - interval '30 days') AS absences30d,
                    (SELECT count(*) FROM cases c WHERE c.learner_id = l.learner_id AND c.kind = 'DISPUTE'
                        AND c.created_at > app_now() - interval '30 days') AS disputes30d,
                    (SELECT count(*) FROM cases c WHERE c.learner_id = l.learner_id AND c.status <> 'DECIDED') AS open_cases,
                    EXISTS (SELECT 1 FROM learner_strikes k WHERE k.learner_id = l.learner_id AND k.revoked_at IS NULL
                        AND k.restricted_until > app_now()) AS restricted,
                    EXISTS (SELECT 1 FROM plans p WHERE p.learner_id = l.learner_id AND p.status = 'CONFIRMED' AND p.end_date <= :limit
                        AND NOT EXISTS (SELECT 1 FROM plans r WHERE r.renewed_from = p.id
                            AND r.status IN ('REQUESTED', 'PROPOSED', 'CONFIRMED'))) AS ending_without_renewal,
                    coalesce((SELECT bool_and(x.absent) AND count(*) = 2 FROM (
                        SELECT s.start_at AS t, s.status = 'LEARNER_ABSENT' AS absent FROM sessions s WHERE s.learner_id = l.learner_id AND s.start_at < app_now()
                            AND s.status IN ('CONFIRMED', 'LEARNER_ABSENT', 'FAILED_TUTOR', 'COMPLETED_PENDING_CONFIRM', 'DISPUTED')
                            AND NOT EXISTS (SELECT 1 FROM session_incidents i WHERE i.session_id = s.id AND i.slot_start = s.start_at
                                AND i.kind = 'LEARNER_ABSENT' AND i.result IS DISTINCT FROM 'WITHDRAWN')
                        UNION ALL
                        SELECT i.slot_start, i.penalty <> 'NONE' OR i.result = 'FORFEITED' FROM session_incidents i
                        WHERE i.learner_id = l.learner_id AND i.kind = 'LEARNER_ABSENT' AND i.result IS DISTINCT FROM 'WITHDRAWN'
                        ORDER BY t DESC LIMIT 2) x), false) AS last_two_absent
                FROM learners l""")
                .param("limit", Schedule.today().plusDays(Schedule.RENEWAL_REMINDER_DAYS))
                .query(CareSignal.class).list();
    }

    /** P18: a support ticket that is really a complaint about a session becomes that session's case (P14). The author must be in the session. */
    @PostMapping("/api/v1/bookings/internal/cases/from-ticket")
    @Transactional
    CaseRef caseFromTicket(@Valid @RequestBody TicketCaseRequest r) {
        Plans.Session s = plans.session(r.sessionId(), true);
        Plans.require(r.authorId().equals(s.learnerId()) || r.authorId().equals(s.tutorId()), "NOT_SESSION_PARTY", "Người gửi phiếu không thuộc buổi học này");
        Plans.requireStatus(!"HELD".equals(s.status()) && !"RELEASED".equals(s.status()), "Buổi chưa được thanh toán nên không có gì để khiếu nại");
        CaseRef ref = new CaseRef(cases.fromTicket(r.ticketId(), r.authorId(), s, r.reason().strip()));
        plans.closeIfDone(s.planId());
        return ref;
    }
}
