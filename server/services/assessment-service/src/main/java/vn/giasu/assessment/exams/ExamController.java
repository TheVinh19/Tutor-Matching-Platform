package vn.giasu.assessment.exams;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.exams.Attempts.Answer;
import vn.giasu.assessment.exams.Attempts.AttemptView;
import vn.giasu.assessment.exams.Attempts.SaveResult;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Compared;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.ExamView;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.exams.Exams.TopicScore;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.web.ApiException;

/**
 * P16 levels 1–2: exams assigned from a draft (DraftController). The learner (on the hirer's account) takes each once with a time
 * limit (Attempts). Results are per topic; the gradebook covers the renewal chain.
 */
@RestController
class ExamController {
    record SaveRequest(@NotNull @Size(min = 1, max = 50) List<@Valid @NotNull Answer> answers) {}
    record SubmitRequest(@NotNull @Size(max = 50) List<@Valid @NotNull Answer> answers) {}
    /** A field left out keeps its value. */
    record UpdateRequest(OffsetDateTime dueAt, Boolean answersReleased, @Size(max = 2000) String tutorComment) {}
    record GradeRequest(@NotNull @DecimalMin("0") @DecimalMax("10") @Digits(integer = 2, fraction = 2) BigDecimal points, @Size(max = 2000) String comment) {}
    /** An essay has maxPoints, text, points and comment instead of options and letters; the learner gets the last two once all essays are graded. */
    record ResultItem(int position, String topic, String type, String content, List<String> options, String chosen, String correctOption,
                      Boolean correct, String explanation, Double maxPoints, String text, Double points, String comment) {}
    /** items is empty while the caller may not see the answers, percent while an essay waits for the tutor. */
    record Result(Exam exam, AttemptSummary attempt, Double percent, List<TopicScore> byTopic, boolean answersVisible, List<ResultItem> items) {}
    record GradebookEntry(Exam exam, AttemptSummary attempt, Double percent) {}
    record Gradebook(List<UUID> planChain, List<GradebookEntry> exams) {}
    record Signal(UUID learnerId, Double placementPercent, Double previousPercent, Double latestPercent) {}

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Attempts attempts;
    private final BookingClient booking;
    private final Outbox outbox;

    ExamController(JdbcClient jdbc, Exams exams, Attempts attempts, BookingClient booking, Outbox outbox) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.attempts = attempts;
        this.booking = booking;
        this.outbox = outbox;
    }

    @GetMapping("/api/v1/assessments/exams")
    List<ExamView> list(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID planId) {
        requirePlanReader(jwt, booking.plan(planId));
        return exams.ofPlans(List.of(planId)).stream().map(exams::view).toList();
    }

    /** Every exam given to the caller, in any period, the newest first. */
    @GetMapping("/api/v1/assessments/exams/me")
    @PreAuthorize("hasRole('LEARNER')")
    List<ExamView> mine(@AuthenticationPrincipal Jwt jwt) {
        return exams.ofLearner(caller(jwt)).stream().map(exams::view).toList();
    }

    @GetMapping("/api/v1/assessments/exams/{id}")
    ExamView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw Exams.notFound();
        return exams.view(e);
    }

    @PatchMapping("/api/v1/assessments/exams/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        Exam e = own(jwt, id);
        if (r.dueAt() != null) {
            if (exams.attempt(id).isPresent()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_STARTED", "Học sinh đã bắt đầu làm, không đổi hạn nộp được nữa");
            if (e.cancelledAt() != null) throw new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Bài đã được thu hồi");
            Exams.requireWindow(e.openAt(), r.dueAt());
        }
        jdbc.sql("""
                UPDATE exams SET due_at = coalesce(cast(:due AS timestamptz), due_at), tutor_comment = coalesce(cast(:comment AS text), tutor_comment),
                    answers_released_at = CASE cast(:released AS boolean) WHEN true THEN coalesce(answers_released_at, app_now()) WHEN false THEN NULL
                        ELSE answers_released_at END WHERE id = :id""")
                .param("due", r.dueAt()).param("comment", r.tutorComment() == null ? null : r.tutorComment().strip()).param("released", r.answersReleased())
                .param("id", id).update();
        return exams.view(exams.get(id));
    }

    /** Exams of the caller with essays still to grade. */
    @GetMapping("/api/v1/assessments/exams/to-grade")
    @PreAuthorize("hasRole('TUTOR')")
    List<ExamView> toGrade(@AuthenticationPrincipal Jwt jwt) { return exams.toGrade(caller(jwt)); }

    /** Points and comment for one essay; sending again corrects them. */
    @PutMapping("/api/v1/assessments/exams/{id}/questions/{position}/grade")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Result grade(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int position, @Valid @RequestBody GradeRequest r) {
        Exam e = own(jwt, id);
        attempts.grade(e, position, r.points().doubleValue(), r.comment());
        return result(e, false);
    }

    /** Takes back an exam nobody has started. */
    @PostMapping("/api/v1/assessments/exams/{id}/cancel")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = own(jwt, id);
        if (exams.attempt(id).isPresent()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_STARTED", "Học sinh đã bắt đầu làm, không thu hồi được nữa");
        if (e.cancelledAt() == null) {
            jdbc.sql("UPDATE exams SET cancelled_at = app_now() WHERE id = ?").param(id).update();
            outbox.add("assessment.events", id.toString(), "EXAM_CANCELLED", Map.of("examId", id, "planId", e.planId(), "learnerId", e.learnerId(),
                    "tutorId", e.tutorId(), "kind", e.kind(), "title", e.title()));
        }
        return exams.view(exams.get(id));
    }

    @PostMapping("/api/v1/assessments/exams/{id}/start")
    @PreAuthorize("hasRole('LEARNER')")
    AttemptView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        requireLearner(jwt, id);
        return attempts.start(id);
    }

    /** Only the answers changed since the last call. An exam of somebody else looks the same as none. */
    @PutMapping("/api/v1/assessments/exams/{id}/answers")
    @PreAuthorize("hasRole('LEARNER')")
    SaveResult save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SaveRequest r) {
        if (!caller(jwt).equals(exams.get(id).learnerId())) throw Exams.notFound();
        return attempts.save(id, r.answers());
    }

    @PostMapping("/api/v1/assessments/exams/{id}/submit")
    @PreAuthorize("hasRole('LEARNER')")
    Result submit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SubmitRequest r) {
        requireLearner(jwt, id);
        attempts.submit(id, r.answers());
        return result(exams.get(id), true);
    }

    @GetMapping("/api/v1/assessments/exams/{id}/result")
    Result result(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền xem kết quả này");
        return result(e, caller(jwt).equals(e.learnerId()));
    }

    @GetMapping("/api/v1/assessments/plans/{planId}/gradebook")
    Gradebook gradebook(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        PlanSummary plan = booking.plan(planId);
        requirePlanReader(jwt, plan);
        List<UUID> chain = booking.chain(planId).stream().map(PlanSummary::id).toList();
        return new Gradebook(chain, exams.ofPlans(chain).stream().map(e -> {
            AttemptSummary a = exams.attempt(e.id()).orElse(null);
            return new GradebookEntry(e, a, a == null ? null : a.percent());
        }).toList());
    }

    /** Numbers only: no question, no answer. Outsiders get the same reply as for a period that does not exist. */
    @GetMapping("/api/v1/assessments/plans/{planId}/compare")
    Compared compare(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId, @RequestParam List<UUID> examIds) {
        if (!mayRead(jwt, booking.plan(planId))) throw BookingClient.notFound();
        return exams.compare(booking.chain(planId).stream().map(PlanSummary::id).toList(), examIds, 2);
    }

    // ---- internal: care-service (tier signals) ----

    /**
     * Latest placement score, previous and latest submitted scores per learner (percent), for P18 tiers. Exams that wait for the tutor are left
     * out. Without essays the share of right answers is taken, which is exact; the score is rounded.
     */
    @GetMapping("/api/v1/assessments/internal/learners/signals")
    List<Signal> signals() {
        return jdbc.sql("""
                WITH s AS (
                    SELECT a.learner_id, e.kind, a.submitted_at, (CASE a.total WHEN e.question_count THEN a.correct_count * 100.0 / a.total ELSE a.score * 10 END)::float8 AS pct,
                           row_number() OVER (PARTITION BY a.learner_id ORDER BY a.submitted_at DESC) AS rn
                    FROM attempts a JOIN exams e ON e.id = a.exam_id WHERE a.score IS NOT NULL)
                SELECT l.learner_id,
                       (SELECT p.pct FROM s p WHERE p.learner_id = l.learner_id AND p.kind = 'PLACEMENT' ORDER BY p.submitted_at DESC LIMIT 1)
                           AS placement_percent,
                       max(l.pct) FILTER (WHERE l.rn = 2) AS previous_percent,
                       max(l.pct) FILTER (WHERE l.rn = 1) AS latest_percent
                FROM s l GROUP BY l.learner_id""").query(Signal.class).list();
    }

    // ---- helpers ----

    private Result result(Exam e, boolean learner) {
        AttemptSummary a = exams.attempt(e.id()).filter(AttemptSummary::submitted)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_SUBMITTED", "Học sinh chưa nộp bài"));
        List<Row> rows = exams.rows(a.id());
        boolean visible = Exams.answersVisible(e, a, learner);
        boolean graded = !learner || a.graded();
        List<ResultItem> items = visible ? rows.stream().map(r -> new ResultItem(r.position(), r.topic(), r.type(), r.content(), r.displayed(), r.shown(r.answer()),
                r.shown(r.rightAnswer()), r.correct(), r.explanation(), r.maxPoints(), r.answerText(), graded ? r.essayPoints() : null,
                graded ? r.essayComment() : null)).toList() : List.of();
        return new Result(e, a, a.percent(), Exams.byTopic(rows, a.graded()), visible, items);
    }

    /** The exam if it is the caller's, locked. Somebody else's looks the same as none. */
    private Exam own(Jwt jwt, UUID id) {
        Exam e = exams.lock(id);
        if (!caller(jwt).equals(e.tutorId())) throw Exams.notFound();
        return e;
    }

    private void requireLearner(Jwt jwt, UUID id) {
        if (!caller(jwt).equals(exams.get(id).learnerId())) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_EXAM_LEARNER", "Bài này không giao cho bạn");
    }

    private static void requirePlanReader(Jwt jwt, PlanSummary plan) {
        if (!mayRead(jwt, plan)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền với kỳ học này");
    }

    static boolean mayRead(Jwt jwt, PlanSummary plan) {
        return admin(jwt) || caller(jwt).equals(plan.learnerId()) || caller(jwt).equals(plan.tutorId());
    }

    /** Scores and answers are for the two sides and the admin. Customer care staff have no access to them. */
    private static boolean mayRead(Jwt jwt, Exam e) {
        return admin(jwt) || caller(jwt).equals(e.learnerId()) || caller(jwt).equals(e.tutorId());
    }

    private static boolean admin(Jwt jwt) { return "ADMIN".equals(jwt.getClaimAsString("role")); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
