package vn.giasu.assessment.practice;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.web.ApiException;

/** Questions learners say are wrong. An admin sees the question and the reason, never who practised it. */
@RestController
@RequestMapping("/api/v1/assessments/admin/practice-reports")
@PreAuthorize("hasRole('ADMIN')")
class PracticeReportController {
    /** bankQuestionId: empty for a question of AI, which is in nobody's bank. */
    record Report(UUID id, String source, UUID bankQuestionId, String subjectCode, String levelCode, Integer grade, String topic, int difficulty, QuestionType type,
                  String content, QuestionBody body, String passage, String passageFormat, String explanation, String reason, OffsetDateTime reportedAt,
                  OffsetDateTime resolvedAt) {}
    /** withdraw: take the question out of the shared bank as well. */
    record ResolveRequest(Boolean withdraw) {}

    private final JdbcClient jdbc;

    PracticeReportController(JdbcClient jdbc) { this.jdbc = jdbc; }

    // shortcut: the 200 oldest only; page it when so many wait at once.
    @GetMapping
    List<Report> list(@RequestParam(defaultValue = "false") boolean resolved) {
        return jdbc.sql("""
                SELECT q.id, q.source, CASE WHEN q.source = 'BANK' THEN q.source_question_id END AS bank_question_id, s.subject_code, s.level_code, s.grade, q.topic,
                       q.difficulty, q.type, q.content, q.body, q.passage, q.passage_format, q.explanation, q.reported_reason AS reason, q.reported_at,
                       q.report_resolved_at AS resolved_at
                FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id
                WHERE q.reported_reason IS NOT NULL AND (q.report_resolved_at IS NOT NULL) = ? ORDER BY q.reported_at LIMIT 200""").param(resolved).query(QuestionBody.rows(Report.class)).list();
    }

    /** Settles every open report about the same question. */
    @PostMapping("/{id}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required = false) ResolveRequest r) {
        UUID question = jdbc.sql("SELECT coalesce(source_question_id, id) FROM practice_questions WHERE id = ? AND reported_reason IS NOT NULL").param(id)
                .query(UUID.class).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Không tìm thấy báo cáo câu sai này"));
        jdbc.sql("""
                UPDATE practice_questions SET report_resolved_at = app_now()
                WHERE coalesce(source_question_id, id) = ? AND reported_reason IS NOT NULL AND report_resolved_at IS NULL""").param(question).update();
        if (r != null && Boolean.TRUE.equals(r.withdraw())) {
            jdbc.sql("""
                    UPDATE questions SET status = 'REJECTED', reviewed_by = ?, reviewed_at = app_now(), review_note = 'Gỡ khỏi ngân hàng vì học sinh báo sai'
                    WHERE id = ? AND status = 'APPROVED' AND owner_tutor_id IS NULL""").params(UUID.fromString(jwt.getSubject()), question).update();
        }
    }
}
