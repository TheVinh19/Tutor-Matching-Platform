package vn.giasu.booking.cases;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/**
 * What care-service asks about the author of a support request (P18). Every query starts from the author's account, so a request never
 * leads staff to somebody else's period.
 */
@RestController
class SupportLookupController {
    record LinkRequest(@NotNull UUID accountId, UUID planId, UUID sessionId) {}
    record Links(UUID planId, UUID sessionId) {}
    record PlanHead(UUID id, String subjectCode, String levelCode, String mode, String status, LocalDate startDate, LocalDate endDate,
                    OffsetDateTime createdAt, long sessions) {}
    record Incident(UUID sessionId, String kind, String reason, OffsetDateTime slotStart, String penalty, String result, OffsetDateTime createdAt) {}
    record SessionRow(UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, UUID caseId, String caseStatus) {}
    record PlanView(PlanHead plan, List<SessionRow> sessions, List<Incident> incidents) {}
    record StatusRequest(@NotNull @Size(max = 100) List<@NotNull UUID> caseIds) {}
    record CaseState(UUID id, String status) {}
    record PlansRequest(@NotNull @Size(max = 100) List<@NotNull UUID> planIds) {}
    record Settled(UUID planId, OffsetDateTime settledAt) {}
    record Waiting(long waiting) {}

    private final JdbcClient jdbc;

    SupportLookupController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The period and the lesson a request is about: both the author's own, the lesson in that period. A lesson alone gives its period. */
    @PostMapping("/api/v1/bookings/internal/support/links/check")
    Links check(@Valid @RequestBody LinkRequest r) {
        if (r.sessionId() != null) {
            return jdbc.sql("""
                    SELECT plan_id, id AS session_id FROM sessions WHERE id = :session AND plan_id IS NOT NULL AND :account IN (learner_id, tutor_id)
                    AND (cast(:plan AS uuid) IS NULL OR plan_id = :plan)""")
                    .param("session", r.sessionId()).param("account", r.accountId()).param("plan", r.planId()).query(Links.class).optional()
                    .orElseThrow(SupportLookupController::notFound);
        }
        return jdbc.sql("SELECT id AS plan_id, cast(NULL AS uuid) AS session_id FROM plans WHERE id = ? AND ? IN (learner_id, tutor_id)")
                .params(r.planId(), r.accountId()).query(Links.class).optional().orElseThrow(SupportLookupController::notFound);
    }

    /** Without planId: the periods only, for staff to pick one. With it: that period, its lessons, cancellations, absences and cases. */
    @GetMapping("/api/v1/bookings/internal/support/plans")
    List<PlanView> plans(@RequestParam UUID accountId, @RequestParam(required = false) UUID planId) {
        return jdbc.sql("""
                SELECT p.id, p.subject_code, p.level_code, p.mode, p.status, p.start_date, p.end_date, p.created_at,
                       (SELECT count(*) FROM sessions s WHERE s.plan_id = p.id AND s.status NOT IN ('RELEASED', 'CHANGE_HELD')) AS sessions
                FROM plans p WHERE :account IN (p.learner_id, p.tutor_id) AND (cast(:plan AS uuid) IS NULL OR p.id = :plan)
                ORDER BY p.created_at DESC LIMIT 50""").param("account", accountId).param("plan", planId).query(PlanHead.class).list().stream()
                .map(p -> planId == null ? new PlanView(p, List.of(), List.of()) : new PlanView(p, sessions(planId), incidents(planId))).toList();
    }

    @PostMapping("/api/v1/bookings/internal/cases/statuses")
    List<CaseState> statuses(@Valid @RequestBody StatusRequest r) {
        if (r.caseIds().isEmpty()) return List.of();
        return jdbc.sql("SELECT id, status FROM cases WHERE id IN (:ids)").param("ids", r.caseIds()).query(CaseState.class).list();
    }

    /** For how long care keeps files (P14): since when a period and every case about it are over. One still running or with an undecided case is left out. */
    @PostMapping("/api/v1/bookings/internal/support/plans/settled")
    List<Settled> settled(@Valid @RequestBody PlansRequest r) {
        if (r.planIds().isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT p.id AS plan_id, greatest(p.closed_at, (SELECT max(c.decided_at) FROM cases c WHERE c.plan_id = p.id)) AS settled_at
                FROM plans p WHERE p.id IN (:ids) AND p.closed_at IS NOT NULL AND p.status NOT IN ('REQUESTED', 'PROPOSED', 'CONFIRMED', 'HET_KY_CON_NGHIA_VU')
                  AND NOT EXISTS (SELECT 1 FROM cases c WHERE c.plan_id = p.id AND c.status <> 'DECIDED')""").param("ids", r.planIds()).query(Settled.class).list();
    }

    /** Undecided cases staff did nothing about since they were opened, joined by a request or appealed. */
    @GetMapping("/api/v1/bookings/support/cases/count")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    Waiting waiting() {
        return new Waiting(jdbc.sql("""
                SELECT count(*) FROM cases c CROSS JOIN LATERAL (
                    SELECT coalesce(max(e.created_at), c.created_at) AS at FROM case_events e
                    WHERE e.case_id = c.id AND e.action IN ('OPENED', 'TICKET', 'APPEALED')) asked
                WHERE c.status <> 'DECIDED'
                  AND NOT EXISTS (SELECT 1 FROM case_events e WHERE e.case_id = c.id AND e.action = 'PROPOSED' AND e.created_at >= asked.at)
                  AND NOT EXISTS (SELECT 1 FROM case_contacts k WHERE k.case_id = c.id AND k.created_at >= asked.at)""").query(Long.class).single());
    }

    private List<SessionRow> sessions(UUID planId) {
        return jdbc.sql("""
                SELECT s.id, s.start_at, s.end_at, s.status, c.id AS case_id, c.status AS case_status FROM sessions s
                LEFT JOIN LATERAL (SELECT id, status FROM cases WHERE session_id = s.id ORDER BY created_at DESC LIMIT 1) c ON true
                WHERE s.plan_id = ? AND s.status NOT IN ('RELEASED', 'CHANGE_HELD') ORDER BY s.start_at""").param(planId).query(SessionRow.class).list();
    }

    private List<Incident> incidents(UUID planId) {
        return jdbc.sql("""
                SELECT session_id, kind, reason, slot_start, penalty, result, created_at FROM session_incidents
                WHERE plan_id = ? ORDER BY created_at DESC LIMIT 50""").param(planId).query(Incident.class).list();
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LINK_NOT_FOUND", "Không tìm thấy kỳ học hoặc buổi học");
    }
}
