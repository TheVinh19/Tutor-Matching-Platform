package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** P13: an admin marks the periods made for testing. They go on as they are, money too, but earn no EXP and count in no figure (ExpSourcesController). */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class TestPlans {
    record Mark(boolean test, String reason, UUID markedBy, OffsetDateTime markedAt) {}
    record PaidPlan(UUID id, UUID learnerId, String subjectCode, String levelCode, String status, OffsetDateTime confirmedAt, OffsetDateTime closedAt,
                    UUID renewedFrom, boolean test, List<Mark> marks) {}
    record MarkRequest(@NotNull Boolean test, @NotBlank @Size(max = 1000) String reason) {}

    private record Row(UUID id, UUID learnerId, String subjectCode, String levelCode, String status, OffsetDateTime confirmedAt, OffsetDateTime closedAt,
                       UUID renewedFrom, boolean isTest) {}
    private record MarkRow(UUID planId, boolean isTest, String reason, UUID markedBy, OffsetDateTime markedAt) {}

    private final JdbcClient jdbc;

    TestPlans(JdbcClient jdbc) { this.jdbc = jdbc; }

    // shortcut: latest 200 only, add paging when a tutor has more paid periods.
    @GetMapping("/api/v1/bookings/admin/tutors/{tutorId}/plans")
    List<PaidPlan> paid(@PathVariable UUID tutorId) {
        Map<UUID, List<Mark>> marks = jdbc.sql("""
                SELECT m.plan_id, m.is_test, m.reason, m.marked_by, m.marked_at FROM plan_test_marks m JOIN plans p ON p.id = m.plan_id
                WHERE p.tutor_id = ? ORDER BY m.marked_at DESC""").param(tutorId).query(MarkRow.class).list().stream()
                .collect(Collectors.groupingBy(MarkRow::planId, Collectors.mapping(m -> new Mark(m.isTest(), m.reason(), m.markedBy(), m.markedAt()), Collectors.toList())));
        return jdbc.sql("""
                SELECT id, learner_id, subject_code, level_code, status, confirmed_at, closed_at, renewed_from, is_test FROM plans
                WHERE tutor_id = :tutor AND status IN (:agreed) ORDER BY confirmed_at DESC LIMIT 200""")
                .param("tutor", tutorId).param("agreed", Plans.AGREED).query(Row.class).list().stream()
                .map(p -> new PaidPlan(p.id(), p.learnerId(), p.subjectCode(), p.levelCode(), p.status(), p.confirmedAt(), p.closedAt(), p.renewedFrom(), p.isTest(),
                        marks.getOrDefault(p.id(), List.of()))).toList();
    }

    @PostMapping("/api/v1/bookings/admin/plans/{id}/test")
    @Transactional
    List<PaidPlan> mark(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody MarkRequest r) {
        UUID tutorId = jdbc.sql("SELECT tutor_id FROM plans WHERE id = ?").param(id).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kỳ học"));
        if (jdbc.sql("UPDATE plans SET is_test = :test, updated_at = app_now() WHERE id = :id AND is_test <> :test").param("test", r.test()).param("id", id).update() == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "SAME_MARK", r.test() ? "Kỳ này đã là kỳ thử" : "Kỳ này không phải kỳ thử");
        }
        jdbc.sql("INSERT INTO plan_test_marks (plan_id, is_test, reason, marked_by) VALUES (?, ?, ?, ?)").params(id, r.test(), r.reason().strip(), Plans.caller(jwt)).update();
        return paid(tutorId);
    }
}
