package vn.giasu.assessment.stats;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.stats.ExamStats.Stats;
import vn.giasu.common.web.ApiException;

/** For the tutor whose exam it is. Somebody else's looks the same as none. */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class StatsController {
    private final JdbcClient jdbc;
    private final ExamStats stats;

    StatsController(JdbcClient jdbc, ExamStats stats) {
        this.jdbc = jdbc;
        this.stats = stats;
    }

    /** Over every class the exam was given to. */
    @GetMapping("/api/v1/assessments/drafts/{id}/stats")
    Stats ofDraft(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!owns(jwt, "exam_drafts", id)) throw new ApiException(HttpStatus.NOT_FOUND, "DRAFT_NOT_FOUND", "Không tìm thấy đề");
        return stats.of(ExamStats.OF_DRAFT, id);
    }

    @GetMapping("/api/v1/assessments/exams/{id}/stats")
    Stats ofExam(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!owns(jwt, "exams", id)) throw new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy bài kiểm tra");
        return stats.of(ExamStats.OF_EXAM, id);
    }

    private boolean owns(Jwt jwt, String table, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE id = ? AND tutor_id = ?").params(id, UUID.fromString(jwt.getSubject())).query(Integer.class).single() > 0;
    }
}
