package vn.giasu.care.tickets;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;

/** What the admin reads about customer care: figures, who looked up what, and complaints about staff (D-13). */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class ReportController {
    private record Sample(String status, String category, OffsetDateTime createdAt, OffsetDateTime firstResponseAt, OffsetDateTime firstDueAt, OffsetDateTime resolvedAt,
                          int reopenCount, boolean toAdmin, Integer stars) {}
    /** Rates are 0..1, null when there is nothing to divide by. First response in support hours, resolving in clock hours. */
    record Stats(LocalDate from, LocalDate to, long total, Map<String, Long> byStatus, Map<String, Long> byCategory, Double avgFirstResponseHours, Double lateRate,
                 Double avgResolveHours, Double reopenRate, long toAdmin, Double avgStars, long ratings, long storageUsedBytes, long storageMaxBytes) {}
    record Access(long id, UUID staffId, String staffName, String staffRole, UUID ticketId, String code, String resource, String target, boolean allowed, OffsetDateTime createdAt) {}
    record RatingLine(UUID ticketId, String code, String subject, int stars, String comment, boolean badAttitude, boolean unresolved, String staffName, OffsetDateTime updatedAt) {}

    private final JdbcClient jdbc;
    private final Files files;

    ReportController(JdbcClient jdbc, Files files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    /** Requests created from from to to, both included; the last 30 days when left out. */
    @GetMapping("/api/v1/care/admin/stats")
    Stats stats(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate last = to == null ? AppTime.today() : to;
        LocalDate first = from == null ? last.minusDays(29) : from;
        List<Sample> all = jdbc.sql("""
                SELECT t.status, t.category, t.created_at, t.first_response_at, t.first_due_at, t.resolved_at, t.reopen_count, r.stars,
                       EXISTS (SELECT 1 FROM ticket_events e WHERE e.ticket_id = t.id AND e.action IN ('ESCALATED', 'CASE_CONFIRMED')) AS to_admin
                FROM tickets t LEFT JOIN ticket_ratings r ON r.ticket_id = t.id AND t.resolved_at IS NOT NULL
                WHERE t.created_at >= ? AND t.created_at < ?""")
                .params(first.atStartOfDay(AppTime.VN).toOffsetDateTime(), last.plusDays(1).atStartOfDay(AppTime.VN).toOffsetDateTime()).query(Sample.class).list();
        OffsetDateTime now = AppTime.now();
        List<Sample> due = all.stream().filter(s -> s.firstDueAt() != null).toList();
        long late = due.stream().filter(s -> (s.firstResponseAt() == null ? now : s.firstResponseAt()).isAfter(s.firstDueAt())).count();
        List<Sample> resolved = all.stream().filter(s -> s.resolvedAt() != null || s.reopenCount() > 0).toList();
        List<Integer> stars = all.stream().map(Sample::stars).filter(s -> s != null).toList();
        return new Stats(first, last, all.size(), count(all, Sample::status), count(all, Sample::category),
                hours(all.stream().filter(s -> s.firstResponseAt() != null).map(s -> SupportHours.between(s.createdAt(), s.firstResponseAt())).toList()),
                rate(late, due.size()),
                hours(all.stream().filter(s -> s.resolvedAt() != null).map(s -> Duration.between(s.createdAt(), s.resolvedAt())).toList()),
                rate(resolved.stream().filter(s -> s.reopenCount() > 0).count(), resolved.size()), all.stream().filter(Sample::toAdmin).count(),
                stars.isEmpty() ? null : stars.stream().mapToInt(Integer::intValue).average().getAsDouble(), stars.size(), files.usedBytes(), files.maxTotalBytes());
    }

    /** 100 a page, newest first. */
    @GetMapping("/api/v1/care/admin/access-log")
    List<Access> accessLog(@RequestParam(required = false) UUID ticketId, @RequestParam(required = false) UUID staffId, @RequestParam(required = false) Long before) {
        return jdbc.sql("""
                SELECT l.id, l.staff_id, s.name AS staff_name, l.staff_role, l.ticket_id, 'HT-' || lpad(t.no::text, greatest(6, length(t.no::text)), '0') AS code,
                       l.resource, l.target, l.allowed, l.created_at
                FROM support_access_log l JOIN tickets t ON t.id = l.ticket_id LEFT JOIN support_staff s ON s.account_id = l.staff_id
                WHERE (cast(:ticket AS uuid) IS NULL OR l.ticket_id = :ticket) AND (cast(:staff AS uuid) IS NULL OR l.staff_id = :staff) AND l.id < :before
                ORDER BY l.id DESC LIMIT 100""").param("ticket", ticketId).param("staff", staffId).param("before", before == null ? Long.MAX_VALUE : before)
                .query(Access.class).list();
    }

    /** Ratings that need the admin: a report about the attitude of staff, or a problem the author says is not solved. */
    @GetMapping("/api/v1/care/admin/ratings")
    List<RatingLine> ratings() {
        return jdbc.sql("""
                SELECT r.ticket_id, 'HT-' || lpad(t.no::text, greatest(6, length(t.no::text)), '0') AS code, t.subject, r.stars, r.comment, r.bad_attitude, r.unresolved,
                       s.name AS staff_name, r.updated_at
                FROM ticket_ratings r JOIN tickets t ON t.id = r.ticket_id LEFT JOIN support_staff s ON s.account_id = coalesce(t.resolved_by, t.assignee_id)
                WHERE r.bad_attitude OR r.unresolved ORDER BY r.updated_at DESC LIMIT 100""").query(RatingLine.class).list();
    }

    private static Map<String, Long> count(List<Sample> all, Function<Sample, String> by) { return all.stream().collect(Collectors.groupingBy(by, TreeMap::new, Collectors.counting())); }

    private static Double rate(long part, long whole) { return whole == 0 ? null : (double) part / whole; }

    private static Double hours(List<Duration> spans) { return spans.isEmpty() ? null : spans.stream().mapToLong(Duration::toSeconds).average().getAsDouble() / 3600; }
}
