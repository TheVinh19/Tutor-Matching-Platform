package vn.giasu.assessment.exams;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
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
import vn.giasu.assessment.exams.AnswerFiles.Files;
import vn.giasu.assessment.exams.Attempts.Answer;
import vn.giasu.assessment.exams.Attempts.AttemptView;
import vn.giasu.assessment.exams.Attempts.SaveResult;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Compared;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.ExamDetail;
import vn.giasu.assessment.exams.Exams.ExamView;
import vn.giasu.assessment.exams.Exams.Marked;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.exams.Exams.Spot;
import vn.giasu.assessment.exams.Exams.TopicScore;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Releases.Seen;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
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
    record FilesRequest(@NotNull @Size(max = AnswerFiles.MAX) List<@Valid @NotNull FileRef> files, @NotNull @Min(0) Integer version) {}
    /** A field left out keeps its value. */
    record UpdateRequest(OffsetDateTime dueAt, Boolean answersReleased, @Size(max = 2000) String tutorComment) {}
    record GradeRequest(@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, @Size(max = 2000) String comment) {}
    /**
     * An essay has text and comment instead of options and letters. maxPoints: what the question is worth; points: what it brought. Of an essay the learner
     * gets points, outcome and comment once all essays are graded. accepted: what counts as right for a short answer.
     */
    record ResultItem(int position, String topic, QuestionType type, String content, List<String> options, String chosen, String correctOption,
                      Boolean correct, String explanation, Double maxPoints, String text, Double points, String comment, Outcome outcome, UUID sectionId, UUID stimulusId, Format format,
                      List<UsedFile> files, List<Accepted> accepted, Spot paper) {}
    /** byTopic, items, sections, stimuli and pages are empty while the caller may not see the answers, percent while an essay waits for the tutor. */
    record Result(Exam exam, AttemptSummary attempt, Double percent, List<TopicScore> byTopic, boolean answersVisible, boolean explanationsVisible, List<ResultItem> items,
                  List<Section> sections, List<Stimulus> stimuli, List<UUID> pages) {}
    record GradebookEntry(Exam exam, AttemptSummary attempt, Double percent) {}
    record Gradebook(List<UUID> planChain, List<GradebookEntry> exams) {}

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Attempts attempts;
    private final Releases releases;
    private final AnswerFiles answerFiles;
    private final BookingClient booking;
    private final Outbox outbox;

    ExamController(JdbcClient jdbc, Exams exams, Attempts attempts, Releases releases, AnswerFiles answerFiles, BookingClient booking, Outbox outbox) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.attempts = attempts;
        this.releases = releases;
        this.answerFiles = answerFiles;
        this.booking = booking;
        this.outbox = outbox;
    }

    @GetMapping("/api/v1/assessments/exams")
    List<ExamView> list(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID planId) {
        requirePlanReader(jwt, booking.plan(planId));
        return exams.ofPlans(List.of(planId)).stream().map(e -> exams.view(e, learner(jwt, e))).toList();
    }

    /** Every exam given to the caller, in any period, the newest first. */
    @GetMapping("/api/v1/assessments/exams/me")
    @PreAuthorize("hasRole('LEARNER')")
    List<ExamView> mine(@AuthenticationPrincipal Jwt jwt) {
        return exams.ofLearner(caller(jwt)).stream().map(e -> exams.view(e, true)).toList();
    }

    @GetMapping("/api/v1/assessments/exams/{id}")
    ExamDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw Exams.notFound();
        ExamView v = exams.view(e, learner(jwt, e));
        return new ExamDetail(v.exam(), v.attempt(), v.state(), exams.parts(id));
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
                UPDATE exams SET due_at = coalesce(cast(:due AS timestamptz), due_at), tutor_comment = coalesce(cast(:comment AS text), tutor_comment)
                WHERE id = :id""")
                .param("due", r.dueAt()).param("comment", r.tutorComment() == null ? null : r.tutorComment().strip())
                .param("id", id).update();
        if (r.answersReleased() != null) releases.answers(id, r.answersReleased());
        return exams.view(exams.get(id), false);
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
        return exams.view(exams.get(id), false);
    }

    @PostMapping("/api/v1/assessments/exams/{id}/start")
    @PreAuthorize("hasRole('LEARNER')")
    AttemptView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        requireLearner(jwt, id);
        return attempts.start(id);
    }

    /** Only the answers changed since the last call. An attempt of somebody else, or at another exam, looks the same as none. */
    @PutMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/answers")
    @PreAuthorize("hasRole('LEARNER')")
    SaveResult saveAttempt(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @Valid @RequestBody SaveRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        return attempts.save(attemptId, r.answers());
    }

    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/submit")
    @PreAuthorize("hasRole('LEARNER')")
    Result submitAttempt(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @Valid @RequestBody SubmitRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        attempts.submit(attemptId, r.answers());
        return result(exams.get(id), true);
    }

    /** Photos of the working for one essay question: the whole list each time. */
    @PutMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/files")
    @PreAuthorize("hasRole('LEARNER')")
    Files attach(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @PathVariable int position, @Valid @RequestBody FilesRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        return answerFiles.attach(attemptId, caller(jwt), position, r.files(), r.version());
    }

    /** For a tab opened before requests named the attempt, like the submission below. */
    @PutMapping("/api/v1/assessments/exams/{id}/answers")
    @PreAuthorize("hasRole('LEARNER')")
    SaveResult save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SaveRequest r) {
        if (!caller(jwt).equals(exams.get(id).learnerId())) throw Exams.notFound();
        return attempts.save(attempts.only(id), r.answers());
    }

    @PostMapping("/api/v1/assessments/exams/{id}/submit")
    @PreAuthorize("hasRole('LEARNER')")
    Result submit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SubmitRequest r) {
        requireLearner(jwt, id);
        attempts.submit(attempts.only(id), r.answers());
        return result(exams.get(id), true);
    }

    @GetMapping("/api/v1/assessments/exams/{id}/result")
    Result result(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền xem kết quả này");
        return result(e, learner(jwt, e));
    }

    @GetMapping("/api/v1/assessments/plans/{planId}/gradebook")
    Gradebook gradebook(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        PlanSummary plan = booking.plan(planId);
        requirePlanReader(jwt, plan);
        List<UUID> chain = booking.chain(planId).stream().map(PlanSummary::id).toList();
        return new Gradebook(chain, exams.ofPlans(chain).stream().map(e -> {
            AttemptSummary a = exams.view(e, learner(jwt, e)).attempt();
            return new GradebookEntry(e, a, a == null ? null : a.percent());
        }).toList());
    }

    /** Numbers only: no question, no answer. Outsiders get the same reply as for a period that does not exist. */
    @GetMapping("/api/v1/assessments/plans/{planId}/compare")
    Compared compare(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId, @RequestParam List<UUID> examIds) {
        if (!mayRead(jwt, booking.plan(planId))) throw BookingClient.notFound();
        Compared c = exams.compare(booking.chain(planId).stream().map(PlanSummary::id).toList(), examIds, 2);
        if (c.exams().stream().noneMatch(t -> learner(jwt, t.exam()))) return c;
        Compared seen = exams.forLearner(c);
        if (seen.exams().stream().anyMatch(t -> t.percent() == null)) throw Exams.notFound();
        return seen;
    }

    // ---- helpers ----

    private Result result(Exam e, boolean learner) {
        AttemptSummary a = exams.attempt(e.id()).filter(AttemptSummary::submitted)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_SUBMITTED", "Học sinh chưa nộp bài"));
        List<Marked> questions = exams.marked(a.id());
        Seen seen = Releases.seen(e, a, learner);
        AttemptSummary shown = a.seen(seen);
        if (!seen.answers()) return new Result(e, shown, shown.percent(), List.of(), false, false, List.of(), List.of(), List.of(), List.of());
        List<UUID> pages = exams.pages(e.id());
        List<ResultItem> items = questions.stream().map(m -> item(m, seen, a.graded() && seen.score(), learner, pages)).toList();
        Layout layout = exams.layout(e.id());
        return new Result(e, shown, shown.percent(), Exams.byTopic(questions, a.graded()), true, seen.explanations(), items, layout.sections(), layout.stimuli(), pages);
    }

    private ResultItem item(Marked m, Seen seen, boolean scored, boolean learner, List<UUID> pages) {
        Row r = m.row();
        ItemResult result = ItemResult.shown(m.result(), r.essay(), scored, learner);
        return new ResultItem(r.position(), r.topic(), r.type(), r.content(), r.displayed(), r.shown(r.answer()), r.shown(r.body().correct()),
                r.essay() ? null : result.outcome() == Outcome.RIGHT, seen.explanations() ? r.explanation() : null, Scoring.score(result.max()), r.answerText(),
                result.earned() == null ? null : Scoring.score(result.earned()), scored || !learner ? r.essayComment() : null, result.outcome(), r.sectionId(), r.stimulusId(), r.body().format(), exams.files(r),
                r.body().accepted(), Exams.spot(r, pages));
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

    private static boolean learner(Jwt jwt, Exam e) { return caller(jwt).equals(e.learnerId()); }

    private static boolean admin(Jwt jwt) { return "ADMIN".equals(jwt.getClaimAsString("role")); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
