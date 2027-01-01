package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * For tutor-service EXP and rank review (P09/P10). Booking decides which facts qualify; tutor-service owns the ledger and
 * inserts each event once by its key, so repeated reads are harmless. Test periods (P13) are left out of everything.
 */
@RestController
class ExpSourcesController {
    /** excluded: periods an admin found to be cheating, left out like test ones. reviewing: still being looked into, see Sources.frozen. */
    record SourcesRequest(@NotNull List<@NotNull UUID> excluded, @NotNull List<@NotNull UUID> reviewing) {}
    record Event(String key, String type, int points, String refType, UUID refId, OffsetDateTime occurredAt) {}
    /**
     * tutorFaultFailed: sessions a case concluded as the tutor's fault (FAILED_TUTOR), or as short by it (PARTIAL_REFUND).
     * recentLearners: learners with a confirmed session in the last 90 days (the "popular" order of the tutor search).
     */
    record Stats(long taughtSessions, long tutorFaultFailed, long distinctLearners, long renewals, long openIssues, long recentLearners) {}
    /** A paid period, for finding signs of cheating. */
    record PaidPlan(UUID id, UUID learnerId, boolean renewal, OffsetDateTime confirmedAt) {}
    /** frozen: the keys of every fact of the periods under review, whether it qualifies now or not; a test period never counts, so it is not in there. testPlans: their reviews are not public. */
    record Sources(List<Event> events, Stats stats, List<String> frozen, List<PaidPlan> plans, List<UUID> testPlans) {}

    /** The periods that count, of one tutor. A renewal counts only when both of its ends do. */
    private static final String COUNTED = """
            WITH counted AS (SELECT * FROM plans WHERE tutor_id = :t AND NOT is_test AND id <> ALL (cast(:excluded AS uuid[]))),
                 renewed AS (SELECT n.* FROM counted n JOIN counted o ON o.id = n.renewed_from WHERE n.renewal_qualified_at IS NOT NULL),
                 taught AS (SELECT s.* FROM sessions s JOIN counted p ON p.id = s.plan_id)
            """;

    private final JdbcClient jdbc;

    ExpSourcesController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @PostMapping("/api/v1/bookings/internal/tutors/{tutorId}/exp-sources")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Sources sources(@PathVariable UUID tutorId, @Valid @RequestBody SourcesRequest r) {
        // +10: accepted and started in the planned minute, Vietnam time (P09). Late start still counts as taught, just no bonus.
        List<Event> events = counted("""
                SELECT 'session:' || id AS key, 'SESSION_ON_TIME' AS type, 10 AS points, 'SESSION' AS ref_type, id AS ref_id, confirmed_at AS occurred_at
                FROM taught WHERE status = 'CONFIRMED' AND started_at IS NOT NULL AND date_trunc('minute', started_at) = date_trunc('minute', start_at)
                UNION ALL SELECT 'period:' || id, 'PERIOD_COMPLETED', 30, 'PLAN', id, closed_at FROM counted WHERE status = 'HOAN_TAT_NGHIA_VU'
                UNION ALL SELECT 'renewal:' || id, 'RENEWAL', 50, 'PLAN', id, renewal_qualified_at FROM renewed""", tutorId, r).query(Event.class).list();
        Stats stats = counted("""
                SELECT (SELECT count(*) FROM taught WHERE status = 'CONFIRMED') AS taught_sessions,
                       (SELECT count(*) FROM taught WHERE status IN ('FAILED_TUTOR', 'PARTIAL_REFUND')) AS tutor_fault_failed,
                       (SELECT count(DISTINCT learner_id) FROM counted WHERE status = 'HOAN_TAT_NGHIA_VU') AS distinct_learners,
                       (SELECT count(*) FROM renewed) AS renewals,
                       (SELECT count(*) FROM taught WHERE status IN ('DISPUTED', 'TUTOR_ABSENT_REPORTED')
                          OR EXISTS (SELECT 1 FROM cases c WHERE c.session_id = taught.id AND c.status <> 'DECIDED')) AS open_issues,
                       (SELECT count(DISTINCT learner_id) FROM taught WHERE status = 'CONFIRMED' AND start_at >= app_now() - interval '90 days') AS recent_learners""",
                tutorId, r).query(Stats.class).single();
        List<String> frozen = jdbc.sql("""
                WITH real AS (SELECT id, renewed_from, id = ANY (cast(:reviewing AS uuid[])) AS held FROM plans WHERE tutor_id = :t AND NOT is_test)
                SELECT 'session:' || s.id FROM sessions s JOIN real p ON p.id = s.plan_id WHERE p.held
                UNION ALL SELECT 'period:' || id FROM real WHERE held
                UNION ALL SELECT 'renewal:' || n.id FROM real n JOIN real o ON o.id = n.renewed_from WHERE n.held OR o.held""")
                .param("t", tutorId).param("reviewing", array(r.reviewing())).query(String.class).list();
        List<PaidPlan> plans = jdbc.sql("""
                SELECT id, learner_id, EXISTS (SELECT 1 FROM plans o WHERE o.id = plans.renewed_from AND NOT o.is_test) AS renewal, confirmed_at FROM plans
                WHERE tutor_id = :t AND NOT is_test AND status IN (:agreed) ORDER BY confirmed_at, id""")
                .param("t", tutorId).param("agreed", Plans.AGREED).query(PaidPlan.class).list();
        List<UUID> tests = jdbc.sql("SELECT id FROM plans WHERE tutor_id = ? AND is_test").param(tutorId).query(UUID.class).list();
        return new Sources(events, stats, frozen, plans, tests);
    }

    /** Tutors with a period, lesson or case written since then: the only ones whose facts can differ. */
    @GetMapping("/api/v1/bookings/internal/tutors/changed")
    List<UUID> changed(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime since) {
        return jdbc.sql("""
                SELECT tutor_id FROM plans WHERE updated_at >= :since
                UNION SELECT tutor_id FROM sessions WHERE plan_id IS NOT NULL AND updated_at >= :since
                UNION SELECT p.tutor_id FROM cases c JOIN plans p ON p.id = c.plan_id WHERE c.updated_at >= :since""")
                .param("since", since).query(UUID.class).list();
    }

    private JdbcClient.StatementSpec counted(String select, UUID tutorId, SourcesRequest r) {
        return jdbc.sql(COUNTED + select).param("t", tutorId).param("excluded", array(r.excluded()));
    }

    private static String array(Collection<UUID> ids) { return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}")); }
}
