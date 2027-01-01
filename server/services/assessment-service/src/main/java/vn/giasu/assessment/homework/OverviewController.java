package vn.giasu.assessment.homework;

import static vn.giasu.assessment.homework.HomeworkController.caller;
import static vn.giasu.assessment.homework.HomeworkController.tutor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.homework.Views.LearnerRow;

/** The coursework part of the first page of both sides. */
@RestController
class OverviewController {
    record Returned(UUID homeworkId, int no, String title, OffsetDateTime returnedAt) {}
    record Material(UUID id, UUID courseId, UUID sessionId, String title, OffsetDateTime releasedAt) {}
    /** The lists are for the learner, five at most; empty for a tutor. */
    record Page(Overview counts, List<LearnerRow> todo, List<Returned> returned, List<Material> materials) {}

    private final Views views;
    private final JdbcClient jdbc;

    OverviewController(Views views, JdbcClient jdbc) {
        this.views = views;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/coursework/overview")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    Page overview(@AuthenticationPrincipal Jwt jwt) {
        UUID me = caller(jwt);
        if (tutor(jwt)) return new Page(views.counts(me, true), List.of(), List.of(), List.of());
        List<Returned> returned = jdbc.sql("""
                SELECT h.id AS homework_id, s.no, h.title, s.returned_at FROM submissions s JOIN homework h ON h.id = s.homework_id
                WHERE h.learner_id = ? AND h.status <> 'CANCELLED' AND s.state = 'RETURNED' ORDER BY s.returned_at DESC, s.id LIMIT 5""").param(me).query(Returned.class).list();
        List<Material> materials = jdbc.sql("""
                SELECT s.id, s.course_id, s.session_id, i.title, s.released_at FROM material_shares s JOIN library_items i ON i.id = s.item_id
                WHERE s.learner_id = ? AND s.released_at IS NOT NULL AND s.revoked_at IS NULL ORDER BY s.released_at DESC, s.id LIMIT 5""").param(me).query(Material.class).list();
        return new Page(views.counts(me, false), views.todo(me), returned, materials);
    }
}
