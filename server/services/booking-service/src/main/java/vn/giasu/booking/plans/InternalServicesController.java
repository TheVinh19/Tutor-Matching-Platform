package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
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
 * Read-only facts for assessment-service (P16), plus opening a case from a support ticket (P18).
 * Booking stays the owner of plans, sessions and cases; callers never write its database.
 */
@RestController
class InternalServicesController {
    record PlanSummary(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, UUID renewedFrom) {}
    record TicketCaseRequest(@NotNull UUID ticketId, @NotNull UUID authorId, @NotNull UUID sessionId, @NotBlank @Size(max = 2000) String reason) {}
    record CaseRef(UUID caseId, String status) {}
    record QuoteSession(UUID id, OffsetDateTime startAt) {}
    /** What payment-service prices: the held sessions of one proposal version, the tutor's rank when it was sent (P15). */
    record PaymentQuote(UUID planId, UUID learnerId, UUID tutorId, String status, String version, OffsetDateTime holdExpiresAt, String mode,
                        Integer rank, UUID renewedFrom, List<QuoteSession> sessions) {}
    record TopUpSession(UUID id, OffsetDateTime startAt, long amount) {}
    /** What payment-service asks the learner to pay for an agreed slot change; sessions with their new times. */
    record TopUpQuote(UUID id, UUID planId, UUID learnerId, UUID tutorId, String status, OffsetDateTime expiresAt, String mode, long amount,
                      List<TopUpSession> sessions) {}

    /** taught: the tutor reported this lesson at its present time, whatever was disputed later. Not told by started_at: a tutor may start and then not find the address. */
    record ClassSession(UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, boolean taught) {}
    /** A period as coursework needs it. courseId: the first period of its renewals. caseOpen: an admin still has to judge a lesson of it. */
    record ClassView(UUID planId, UUID courseId, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, LocalDate startDate,
                     LocalDate endDate, OffsetDateTime closedAt, boolean caseOpen, List<ClassSession> sessions) {}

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
        return summaryOf(plans.get(id));
    }

    /** The period with every period before and after it by renewal, oldest first. A renewal that was refused is in the list too. */
    @GetMapping("/api/v1/bookings/internal/plans/{id}/chain")
    List<PlanSummary> chain(@PathVariable UUID id) {
        plans.get(id); // 404 for an unknown period
        return plans.chain(id).stream().map(InternalServicesController::summaryOf).toList();
    }

    /** What assessment-service keeps a copy of for materials and homework; the topic booking.classes says when to ask again. */
    @GetMapping("/api/v1/bookings/internal/plans/{id}/class")
    @Transactional(readOnly = true)
    ClassView classView(@PathVariable UUID id) {
        Plans.Plan p = plans.get(id);
        List<Plans.Plan> chain = plans.chain(id);
        Plans.Plan first = p;
        while (first.renewedFrom() != null) {
            UUID before = first.renewedFrom();
            first = chain.stream().filter(x -> x.id().equals(before)).findFirst().orElseThrow();
        }
        boolean caseOpen = jdbc.sql("SELECT count(*) FROM cases WHERE plan_id = ? AND status <> 'DECIDED'").param(id).query(Long.class).single() > 0;
        // A makeup keeps the completed_at of the lesson it replaces, so it only counts when it fits the present time.
        List<ClassSession> sessions = jdbc.sql("""
                SELECT id, start_at, end_at, status, status IN ('COMPLETED_PENDING_CONFIRM', 'CONFIRMED', 'PARTIAL_REFUND')
                       OR status = 'DISPUTED' AND coalesce(completed_at >= start_at - ? * interval '1 second', false) AS taught
                FROM sessions WHERE plan_id = ? AND status NOT IN ('HELD', 'RELEASED', 'CHANGE_HELD') ORDER BY start_at, id""")
                .params(Schedule.START_EARLY.toSeconds(), id).query(ClassSession.class).list();
        return new ClassView(p.id(), first.id(), p.learnerId(), p.tutorId(), p.subjectCode(), p.levelCode(), p.status(), p.startDate(), p.endDate(),
                p.closedAt(), caseOpen, sessions);
    }

    private static PlanSummary summaryOf(Plans.Plan p) {
        return new PlanSummary(p.id(), p.learnerId(), p.tutorId(), p.subjectCode(), p.levelCode(), p.status(), p.renewedFrom());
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

    /** P18: a support ticket that is really a complaint about a session becomes that session's case (P14). The author must be in the session. */
    @PostMapping("/api/v1/bookings/internal/cases/from-ticket")
    @Transactional
    CaseRef caseFromTicket(@Valid @RequestBody TicketCaseRequest r) {
        Plans.Session s = plans.session(r.sessionId(), true);
        Plans.require(r.authorId().equals(s.learnerId()) || r.authorId().equals(s.tutorId()), "NOT_SESSION_PARTY", "Người gửi phiếu không thuộc buổi học này");
        Plans.requireStatus(!"HELD".equals(s.status()) && !"RELEASED".equals(s.status()), "Buổi chưa được thanh toán nên không có gì để khiếu nại");
        UUID id = cases.fromTicket(r.ticketId(), r.authorId(), s, r.reason().strip());
        plans.closeIfDone(s.planId());
        return new CaseRef(id, cases.status(id));
    }
}
