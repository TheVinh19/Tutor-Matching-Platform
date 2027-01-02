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
import java.util.function.Function;
import java.util.stream.Collectors;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.exams.AnswerFiles.Files;
import vn.giasu.assessment.exams.AttemptEvents.Event;
import vn.giasu.assessment.exams.AttemptTimes.Times;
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
import vn.giasu.assessment.exams.Grading.Grade;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Releases.Change;
import vn.giasu.assessment.exams.Releases.Seen;
import vn.giasu.assessment.exams.Retakes.Right;
import vn.giasu.assessment.exams.ScoreReviews.Changed;
import vn.giasu.assessment.exams.ScoreReviews.Review;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Criterion;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.web.ApiException;

/**
 * P16 levels 1–2: exams assigned from a draft (DraftController). The learner (on the hirer's account) takes each once, or as often as
 * the tutor allows (Retakes), with a time limit (Attempts). Results are per topic; the gradebook covers the renewal chain.
 */
@RestController
class ExamController {
    /** answers may only be empty when there are times to keep. */
    record SaveRequest(@NotNull @Size(max = 50) List<@Valid @NotNull Answer> answers, @Valid Times times) {}
    record SubmitRequest(@NotNull @Size(max = 50) List<@Valid @NotNull Answer> answers, @Valid Times times) {}
    record EventsRequest(@NotNull @Size(min = 1, max = 50) List<@Valid @NotNull Event> events) {}
    record FilesRequest(@NotNull @Size(max = AnswerFiles.MAX) List<@Valid @NotNull FileRef> files, @NotNull @Min(0) Integer version) {}
    /** no: which attempt is to start; may be left out for the first. */
    record StartRequest(@Min(1) Integer no) {}
    record ReleaseRequest(Change score, Change answers, Change explanations) {}
    /** officialId: empty while there is none or the caller may not see its score. */
    record AttemptList(List<AttemptSummary> attempts, UUID officialId, Right right) {}
    /** A field left out keeps its value. */
    record UpdateRequest(OffsetDateTime dueAt, Boolean answersReleased, @Size(max = 2000) String tutorComment) {}
    record GradeRequest(@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, @Size(max = 2000) String comment,
                        @Min(0) int version, @Size(max = 26) Map<String, Double> criteria, @Size(max = Grading.MAX_FILES) List<@NotNull UUID> fileIds, @Size(max = 1000) String reason) {}
    record GradeVersion(int version) {}
    /**
     * An essay has text and comment instead of options and letters. maxPoints: what the question is worth; points: what it brought. Before the attempt is handed
     * back the learner gets an essay as waiting and nothing of what the tutor did. rubric, criteria: what an essay is marked by and the points for each. accepted: what counts as right for a short answer.
     */
    record ResultItem(int position, String topic, QuestionType type, String content, List<String> options, String chosen, String correctOption,
                      Boolean correct, String explanation, Double maxPoints, String text, Double points, String comment, Outcome outcome, UUID sectionId, UUID stimulusId, Format format,
                      List<UsedFile> files, List<Accepted> accepted, Spot paper, List<Criterion> rubric, Map<String, Double> criteria, List<UsedFile> marked, int gradeVersion, Review review, List<Changed> changes) {}
    /** byTopic, items, sections, stimuli and pages are empty while the caller may not see the answers, percent while an essay waits for the tutor. */
    record Result(Exam exam, AttemptSummary attempt, Double percent, List<TopicScore> byTopic, boolean answersVisible, boolean explanationsVisible, List<ResultItem> items,
                  List<Section> sections, List<Stimulus> stimuli, List<UUID> pages) {}
    /** attempt: the official one, else the latest. percent: of the official one. grading: an attempt waits for the tutor, so the score may still change. */
    record GradebookEntry(Exam exam, AttemptSummary attempt, Double percent, int used, boolean grading) {}
    record Gradebook(List<UUID> planChain, List<GradebookEntry> exams) {}

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Attempts attempts;
    private final Releases releases;
    private final AnswerFiles answerFiles;
    private final BookingClient booking;
    private final Outbox outbox;
    private final Grading grading;
    private final ScoreReviews reviews;
    private final AttemptEvents events;
    private final ExamExport export;

    ExamController(JdbcClient jdbc, Exams exams, Attempts attempts, Releases releases, AnswerFiles answerFiles, BookingClient booking, Outbox outbox, Grading grading, ScoreReviews reviews, AttemptEvents events, ExamExport export) {
        this.export = export;
        this.events = events;
        this.grading = grading;
        this.reviews = reviews;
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
        return new ExamDetail(v.exam(), v.attempt(), v.state(), v.official(), v.used(), v.grading(), v.right(), exams.parts(id));
    }

    @PatchMapping("/api/v1/assessments/exams/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        Exam e = own(jwt, id);
        if (r.dueAt() != null) {
            if (!exams.attempts(id).isEmpty()) {
                if (e.maxAttempts() == 1) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_STARTED", "Học sinh đã bắt đầu làm, không đổi hạn nộp được nữa");
                if (e.endedAt() != null || e.answersOpened()) throw new ApiException(HttpStatus.CONFLICT, "EXAM_ENDED", "Bài đã kết thúc hoặc đã mở đáp án, không đổi hạn nộp được nữa");
                if (e.dueAt() == null || r.dueAt().isBefore(e.dueAt())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_STARTED", "Học sinh đã bắt đầu làm, chỉ dời hạn nộp muộn hơn được");
            }
            if (e.cancelledAt() != null) throw new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Bài đã được thu hồi");
            Exams.requireWindow(e.openAt(), r.dueAt());
        }
        jdbc.sql("""
                UPDATE exams SET due_at = coalesce(cast(:due AS timestamptz), due_at), tutor_comment = coalesce(cast(:comment AS text), tutor_comment)
                WHERE id = :id""")
                .param("due", r.dueAt()).param("comment", r.tutorComment() == null ? null : r.tutorComment().strip())
                .param("id", id).update();
        if (r.answersReleased() != null) { // from before the three could be opened apart
            Change change = r.answersReleased() ? Change.OPEN : Change.CLOSED;
            releases.change(id, null, change, change == Change.OPEN ? change : null);
        }
        return exams.view(exams.get(id), false);
    }

    /** Every attempt, the first one first, without what the caller may not see yet. */
    @GetMapping("/api/v1/assessments/exams/{id}/attempts")
    AttemptList attempts(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw Exams.notFound();
        ExamView v = exams.view(e, learner(jwt, e));
        return new AttemptList(exams.attempts(id).stream().map(a -> a.seen(Releases.seen(e, a, learner(jwt, e)))).toList(), v.official() == null ? null : v.official().id(), v.right());
    }

    /** Opens or closes the score, the answers and the explanations, each on its own. */
    @PostMapping("/api/v1/assessments/exams/{id}/release")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView release(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReleaseRequest r) {
        own(jwt, id);
        releases.change(id, r.score(), r.answers(), r.explanations());
        return exams.view(exams.get(id), false);
    }

    /** No attempt after the last one; cannot be taken back, because the answers may open at once. */
    @PostMapping("/api/v1/assessments/exams/{id}/end")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView end(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        own(jwt, id);
        releases.end(id);
        return exams.view(exams.get(id), false);
    }

    /** The same by the learner, who does not want another attempt. */
    @PostMapping("/api/v1/assessments/exams/{id}/no-retake")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    ExamView noRetake(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!caller(jwt).equals(exams.lock(id).learnerId())) throw Exams.notFound();
        releases.end(id);
        return exams.view(exams.get(id), true);
    }

    /** Attempts at exams of the caller with essays still to grade. */
    /** The exam for a file or for paper, in the order of a code if one is named. */
    @GetMapping("/api/v1/assessments/exams/{id}/export")
    @PreAuthorize("hasRole('TUTOR')")
    ExamExport.Export export(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam ExamExport.Kind kind, @RequestParam(required = false) String code) { return export.of(id, caller(jwt), kind, code); }

    @GetMapping("/api/v1/assessments/exams/to-grade")
    @PreAuthorize("hasRole('TUTOR')")
    List<ExamView> toGrade(@AuthenticationPrincipal Jwt jwt) { return exams.toGrade(caller(jwt)); }

    /** Points, comment and marked files for one question: a draft until the attempt is handed back, a change with a reason after that. */
    @PutMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/grade")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    GradeVersion grade(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @PathVariable int position, @Valid @RequestBody GradeRequest r) {
        return new GradeVersion(grading.grade(own(jwt, id), attemptId, position, new Grade(r.version(), r.points().doubleValue(), r.criteria(), r.comment(), r.fileIds(), r.reason())));
    }

    /** For a tab opened before grades were handed back: it cannot do that, so it has to be loaded again. */
    @PutMapping("/api/v1/assessments/exams/{id}/questions/{position}/grade")
    @PreAuthorize("hasRole('TUTOR')")
    void grade(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!caller(jwt).equals(exams.get(id).tutorId())) throw Exams.notFound();
        throw new ApiException(HttpStatus.CONFLICT, "RELOAD_NEEDED", "Cách chấm bài đã đổi. Tải lại trang rồi chấm tiếp");
    }

    /** Hands the attempt back: from now on the learner gets the score, the points and the comments. */
    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/return")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Result handBack(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId) {
        grading.handBack(own(jwt, id), attemptId);
        return result(exams.get(id), exams.attempt(id, attemptId), false);
    }

    /** Takes back an exam nobody has started. */
    @PostMapping("/api/v1/assessments/exams/{id}/cancel")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    ExamView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = own(jwt, id);
        if (!exams.attempts(id).isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_STARTED", "Học sinh đã bắt đầu làm, không thu hồi được nữa");
        if (e.cancelledAt() == null) {
            jdbc.sql("UPDATE exams SET cancelled_at = app_now() WHERE id = ?").param(id).update();
            outbox.add("assessment.events", id.toString(), "EXAM_CANCELLED", Map.of("examId", id, "planId", e.planId(), "learnerId", e.learnerId(),
                    "tutorId", e.tutorId(), "kind", e.kind(), "title", e.title()));
        }
        return exams.view(exams.get(id), false);
    }

    @PostMapping("/api/v1/assessments/exams/{id}/start")
    @PreAuthorize("hasRole('LEARNER')")
    AttemptView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody(required = false) StartRequest r) {
        requireLearner(jwt, id);
        return attempts.start(id, r == null ? null : r.no());
    }

    /** Only the answers changed since the last call. An attempt of somebody else, or at another exam, looks the same as none. */
    @PutMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/answers")
    @PreAuthorize("hasRole('LEARNER')")
    SaveResult saveAttempt(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @Valid @RequestBody SaveRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        return save(attemptId, r);
    }

    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/submit")
    @PreAuthorize("hasRole('LEARNER')")
    Result submitAttempt(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @Valid @RequestBody SubmitRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        attempts.submit(attemptId, r.answers(), r.times());
        return result(exams.get(id), exams.attempt(id, attemptId), true);
    }

    /** When the page was left, only for an exam that says so beforehand. */
    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/events")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void events(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @Valid @RequestBody EventsRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        events.add(attemptId, r.events());
    }

    @GetMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/events")
    @PreAuthorize("hasRole('TUTOR')")
    List<AttemptEvents.Seen> events(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId) {
        if (!caller(jwt).equals(exams.get(id).tutorId())) throw Exams.notFound();
        return events.of(exams.attempt(id, attemptId).id());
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
        return save(attempts.only(id), r);
    }

    @PostMapping("/api/v1/assessments/exams/{id}/submit")
    @PreAuthorize("hasRole('LEARNER')")
    Result submit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SubmitRequest r) {
        requireLearner(jwt, id);
        return submitAttempt(jwt, id, attempts.only(id), r);
    }

    @GetMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/result")
    Result result(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw Exams.notFound();
        return result(e, exams.attempt(id, attemptId), learner(jwt, e));
    }

    /** Of an exam that is taken once. */
    @GetMapping("/api/v1/assessments/exams/{id}/result")
    Result result(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Exam e = exams.get(id);
        if (!mayRead(jwt, e)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền xem kết quả này");
        return result(e, exams.only(e).orElse(null), learner(jwt, e));
    }

    @GetMapping("/api/v1/assessments/plans/{planId}/gradebook")
    Gradebook gradebook(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        PlanSummary plan = booking.plan(planId);
        requirePlanReader(jwt, plan);
        List<UUID> chain = booking.chain(planId).stream().map(PlanSummary::id).toList();
        return new Gradebook(chain, exams.ofPlans(chain).stream().map(e -> {
            ExamView v = exams.view(e, learner(jwt, e));
            AttemptSummary a = v.official();
            return new GradebookEntry(e, a == null ? v.attempt() : a, a == null ? null : a.percent(), v.used(), v.grading());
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

    private SaveResult save(UUID attempt, SaveRequest r) {
        if (r.answers().isEmpty() && r.times() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Không có câu trả lời nào để lưu");
        return attempts.save(attempt, r.answers(), r.times());
    }

    private Result result(Exam e, AttemptSummary a, boolean learner) {
        if (a == null || !a.submitted()) throw new ApiException(HttpStatus.CONFLICT, "NOT_SUBMITTED", "Học sinh chưa nộp bài");
        Seen seen = Releases.seen(e, a, learner);
        AttemptSummary shown = a.seen(seen);
        if (!seen.answers()) return new Result(e, shown, shown.percent(), List.of(), false, false, List.of(), List.of(), List.of(), List.of());
        List<UUID> pages = exams.pages(e.id());
        boolean scored = a.graded() && seen.score();
        List<Marked> questions = learner && !scored ? exams.ungraded(a.id()) : exams.marked(a.id());
        Map<Integer, Review> asked = reviews.of(a.id()).stream().collect(Collectors.toMap(Review::position, Function.identity()));
        Map<Integer, List<Changed>> changes = scored ? reviews.changes(a.id()).stream().collect(Collectors.groupingBy(Changed::position)) : Map.of();
        List<ResultItem> items = questions.stream().map(m -> item(m, seen, scored || !learner, pages, asked.get(m.row().position()), changes.getOrDefault(m.row().position(), List.of()))).toList();
        Layout layout = exams.layout(e.id());
        return new Result(e, shown, shown.percent(), Exams.byTopic(questions, scored), true, seen.explanations(), items, layout.sections(), layout.stimuli(), pages);
    }

    /** marks: the reader may know how it was marked. */
    private ResultItem item(Marked m, Seen seen, boolean marks, List<UUID> pages, Review review, List<Changed> changes) {
        Row r = m.row();
        ItemResult result = m.result();
        return new ResultItem(r.position(), r.topic(), r.type(), r.content(), r.displayed(), r.shown(r.answer()), r.shown(r.body().correct()),
                r.essay() ? null : result.outcome() == Outcome.RIGHT, seen.explanations() ? r.explanation() : null, Scoring.score(result.max()), r.answerText(),
                result.earned() == null ? null : Scoring.score(result.earned()), r.essayComment(), result.outcome(), r.sectionId(), r.stimulusId(), r.body().format(), exams.files(r),
                r.body().accepted(), Exams.spot(r, pages), marks ? r.body().rubric() : List.of(), QuestionBody.criteria(r.criteria()), exams.markedFiles(r), r.gradeVersion(), review, changes);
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
