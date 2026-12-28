package vn.giasu.booking.sessions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;

/** P06: an admin cancels listed sessions of a tutor at risk, renewal periods already paid included; the learners are refunded in full. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class RiskCancelController {
    record CancelRequest(@NotNull @Size(min = 1, max = 200) List<@NotNull UUID> sessionIds, @NotBlank @Size(max = 1000) String reason) {}

    private static final Logger log = LoggerFactory.getLogger(RiskCancelController.class);
    /** Paid and not taught yet. */
    private static final Set<String> NOT_TAUGHT = Set.of("SCHEDULED", "CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED");

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Incidents incidents;

    RiskCancelController(JdbcClient jdbc, Plans plans, Incidents incidents) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.incidents = incidents;
    }

    @GetMapping("/api/v1/bookings/admin/tutors/{tutorId}/sessions")
    List<Session> notTaught(@PathVariable UUID tutorId) {
        return jdbc.sql(Plans.SESSION_SELECT + " WHERE tutor_id = :tutor AND status IN (:statuses) ORDER BY start_at")
                .param("tutor", tutorId).param("statuses", NOT_TAUGHT).query(Session.class).list();
    }

    /** All of them or none: the admin sees which one no longer qualifies and sends the list again. */
    @PostMapping("/api/v1/bookings/admin/tutors/{tutorId}/cancel-sessions")
    @Transactional
    List<Session> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID tutorId, @Valid @RequestBody CancelRequest r) {
        UUID admin = Plans.caller(jwt);
        List<UUID> ids = r.sessionIds().stream().distinct().sorted().toList();
        for (UUID id : ids) {
            Session s = plans.session(id, true);
            Plans.require(s.tutorId().equals(tutorId), "NOT_SESSION_TUTOR", "Buổi " + Schedule.text(s.startAt()) + " không phải của gia sư này");
            Plans.requireStatus(NOT_TAUGHT.contains(s.status()), "Buổi " + Schedule.text(s.startAt()) + " không còn ở trạng thái chưa dạy");
            incidents.requireNoCase(id);
            jdbc.sql("UPDATE sessions SET cancel_reason = ?, cancelled_at = app_now() WHERE id = ?").params(r.reason().strip(), id).update();
            incidents.cancel(s, admin, r.reason().strip(), AppTime.now());
        }
        log.info("Admin {} cancelled {} sessions of tutor {}", admin, ids.size(), tutorId);
        return ids.stream().map(id -> plans.session(id, false)).toList();
    }
}
