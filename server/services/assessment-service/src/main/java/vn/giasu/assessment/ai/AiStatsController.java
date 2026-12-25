package vn.giasu.assessment.ai;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** How much of what AI proposes for exams the tutors keep. ai-service cannot know: it never hears what becomes of its answers. */
@RestController
class AiStatsController {
    /**
     * accepted, rejected and pending count proposals, one for each question. rejected: dropped for a newer proposal too. acceptedPercent: of the
     * decided ones, null when there are none.
     */
    record Line(String kind, long tasks, long failedTasks, long accepted, long rejected, long pending, Double acceptedPercent) {}
    record Stats(LocalDate from, LocalDate to, Line total, List<Line> byKind) {}

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int DAYS = 14;
    private static final int MAX_DAYS = 92;
    private static final String LINES = """
            SELECT coalesce(kind, 'TOTAL') AS kind, count(*) AS tasks, count(*) FILTER (WHERE status = 'FAILED') AS failed_tasks,
                   coalesce(sum(accepted), 0) AS accepted, coalesce(sum(rejected), 0) AS rejected, coalesce(sum(pending), 0) AS pending,
                   (sum(accepted) * 100.0 / nullif(sum(accepted) + sum(rejected), 0))::float8 AS accepted_percent
            FROM (SELECT t.kind, t.status, p.* FROM ai_tasks t CROSS JOIN LATERAL (
                      SELECT count(*) FILTER (WHERE status = 'ACCEPTED') AS accepted, count(*) FILTER (WHERE status = 'REJECTED') AS rejected,
                             count(*) FILTER (WHERE status = 'PENDING') AS pending FROM ai_proposals WHERE task_id = t.id) p
                  WHERE t.draft_id IS NOT NULL AND t.kind <> 'REVIEW' AND t.created_at >= :start AND t.created_at < :end) x
            GROUP BY GROUPING SETS ((kind), ()) ORDER BY grouping(kind) DESC, kind""";

    private final JdbcClient jdbc;

    AiStatsController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Real days in Vietnam, both included, as ai-service counts them: the last 14 unless given, 92 at most. */
    @GetMapping("/api/v1/assessments/admin/ai-stats")
    @PreAuthorize("hasRole('ADMIN')")
    Stats stats(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate end = to != null ? to : jdbc.sql("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date").query(LocalDate.class).single();
        LocalDate start = from != null ? from : end.minusDays(DAYS - 1);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Khoảng ngày phải từ 1 đến " + MAX_DAYS + " ngày");
        }
        List<Line> lines = jdbc.sql(LINES).param("start", start.atStartOfDay(ZONE).toOffsetDateTime()).param("end", end.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime())
                .query(Line.class).list();
        return new Stats(start, end, lines.getFirst(), lines.subList(1, lines.size()));
    }
}
