package vn.giasu.booking.deadlines;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.deadlines.Checks.Result;
import vn.giasu.booking.deadlines.Deadlines.Purpose;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** The admin's side of the queue: accept the session, or open a case about it. */
@RestController
@RequestMapping("/api/v1/bookings/admin/checks")
@PreAuthorize("hasRole('ADMIN')")
class CheckController {
    /** contactChannel, contactedAt: how the tutor tried to reach an absent learner. */
    record Row(UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, OffsetDateTime startAt, OffsetDateTime endAt, String status,
               OffsetDateTime startedAt, OffsetDateTime completedAt, String absentNote, String contactChannel, OffsetDateTime contactedAt,
               List<String> reasons, OffsetDateTime openedAt) {}
    enum Decision { ACCEPT, CASE }
    record CloseRequest(@NotNull Decision decision, @NotBlank @Size(max = 1000) String note) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Checks checks;
    private final Deadlines deadlines;
    private final Incidents incidents;
    private final Cases cases;
    private final MoneyOutcomes money;
    private final Notifier notifier;

    CheckController(JdbcClient jdbc, Plans plans, Checks checks, Deadlines deadlines, Incidents incidents, Cases cases, MoneyOutcomes money, Notifier notifier) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.checks = checks;
        this.deadlines = deadlines;
        this.incidents = incidents;
        this.cases = cases;
        this.money = money;
        this.notifier = notifier;
    }

    @GetMapping
    List<Row> open() {
        return jdbc.sql("""
                SELECT s.id AS session_id, s.plan_id, s.learner_id, s.tutor_id, s.start_at, s.end_at, s.status, s.started_at, s.completed_at, s.absent_note,
                       i.contact_channel, i.contacted_at, k.reasons, k.opened_at
                FROM (SELECT session_id, array_agg(reason::text ORDER BY opened_at) AS reasons, min(opened_at) AS opened_at
                      FROM session_checks WHERE closed_at IS NULL GROUP BY session_id) k
                JOIN sessions s ON s.id = k.session_id
                LEFT JOIN LATERAL (SELECT contact_channel, contacted_at FROM session_incidents WHERE session_id = s.id ORDER BY created_at DESC LIMIT 1) i ON true
                ORDER BY k.opened_at LIMIT 200""").query((rs, n) -> new Row(rs.getObject("session_id", UUID.class), rs.getObject("plan_id", UUID.class),
                rs.getObject("learner_id", UUID.class), rs.getObject("tutor_id", UUID.class), rs.getObject("start_at", OffsetDateTime.class),
                rs.getObject("end_at", OffsetDateTime.class), rs.getString("status"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("completed_at", OffsetDateTime.class), rs.getString("absent_note"), rs.getString("contact_channel"),
                rs.getObject("contacted_at", OffsetDateTime.class), List.of((String[]) rs.getArray("reasons").getArray()),
                rs.getObject("opened_at", OffsetDateTime.class))).list();
    }

    @PostMapping("/{sessionId}/close")
    @Transactional
    Session close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId, @Valid @RequestBody CloseRequest r) {
        Session s = plans.session(sessionId, true);
        UUID admin = Plans.caller(jwt);
        String note = r.note().strip();
        if (!checks.open(sessionId)) throw new ApiException(HttpStatus.CONFLICT, "NO_OPEN_CHECK", "Buổi này không còn chờ xác minh");
        if (r.decision() == Decision.CASE) {
            cases.open(s, "DISPUTE", note, admin); // closes the checks
            plans.closeIfDone(s.planId());
            return plans.session(sessionId, false);
        }
        incidents.requireNoCase(sessionId);
        checks.close(sessionId, Result.ACCEPTED, admin, note);
        OffsetDateTime now = AppTime.now();
        switch (s.status()) {
            case "COMPLETED_PENDING_CONFIRM" -> {
                deadlines.close(Purpose.CONFIRM, sessionId);
                jdbc.sql("UPDATE sessions SET status = 'CONFIRMED', confirmed_at = app_now(), updated_at = app_now() WHERE id = ?").param(sessionId).update();
            }
            case "LEARNER_ABSENT_PENDING" -> {
                deadlines.close(Purpose.ABSENT, sessionId);
                incidents.absenceStands(s, now);
            }
            default -> { // it was settled already: that stands, and the clocks go on
                incidents.keepPenalties(sessionId, now);
                incidents.resume(s, now);
            }
        }
        money.session(sessionId, now);
        for (UUID party : List.of(s.learnerId(), s.tutorId())) {
            notifier.send(party, "SESSION_CHECKED", "Đã xác minh buổi học", "Quản trị viên đã xem buổi " + Schedule.text(s.startAt())
                    + " và giữ kết quả của buổi. Nếu không đồng ý, bạn có thể gửi yêu cầu hỗ trợ.", "SESSION", sessionId);
        }
        plans.closeIfDone(s.planId());
        return plans.session(sessionId, false);
    }
}
