package vn.giasu.assessment.homework;

import com.fasterxml.jackson.annotation.JsonRawValue;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.Question;
import vn.giasu.assessment.homework.HomeworkContent.Reference;
import vn.giasu.assessment.homework.Results.Result;
import vn.giasu.common.web.ApiException;

/** What each side gets to see. The learner's records have no place for a solution that is not released or for marks that were not returned. */
@Component
class Views {
    /** score: the official one. */
    record TutorRow(Homework homework, Progress progress, int latestNo, OffsetDateTime latestAt, boolean latestLate, BigDecimal score, OffsetDateTime redoDueAt, int unread) {}
    record LearnerRow(UUID id, UUID planId, UUID courseId, UUID sessionId, String title, Homework.Status status, Progress progress, SubmitRight right, OffsetDateTime dueAt, boolean dueWaiting,
                      OffsetDateTime lateUntil, boolean acceptsLate, OffsetDateTime redoDueAt, int latestNo, OffsetDateTime latestAt, boolean latestLate, BigDecimal score, BigDecimal maxPoints,
                      OffsetDateTime openedAt, int unread) {}

    record Files(List<UsedFile> question, List<UsedFile> reference, List<UsedFile> solution) {}
    /** A correction and the version that came with it. */
    record Note(int version, String note, OffsetDateTime createdAt) {}
    record Event(UUID actorId, String kind, @JsonRawValue String detail, OffsetDateTime createdAt) {}
    record Line(int no, int versionNo, OffsetDateTime submittedAt, boolean late, SubmissionState state, OffsetDateTime returnedAt, boolean correction, BigDecimal score, OffsetDateTime correctedAt) {}

    /** sessionStopped: the lesson it belongs to was cancelled. */
    record TutorDetail(Homework homework, HomeworkContent content, Files files, Progress progress, boolean canSubmit, boolean sessionStopped, Redo redo, List<Note> notes, List<Event> events,
                       List<Line> submissions, int unread) {}

    /** correct, explanation, points of each: see LearnerContent. */
    record LearnerQuestion(UUID id, String type, String content, List<String> options, BigDecimal points, String correct, String explanation) {}
    /** solution, correct and explanation are null until the solution is released. */
    record LearnerContent(String instructions, HomeworkContent.AnswerMode mode, HomeworkContent.Grading grading, BigDecimal maxPoints, List<LearnerQuestion> questions, List<UsedFile> files,
                          List<Reference> references, List<UsedFile> referenceFiles, String solution, List<UsedFile> solutionFiles) {}
    record LearnerDetail(LearnerRow homework, int version, int maxSubmissions, int attemptsLeft, LearnerContent content, boolean solutionShown, Redo redo, List<Note> notes, List<Line> submissions) {}

    /** What was handed in, with the questions as they were. */
    record Submission(UUID id, UUID homeworkId, int no, int versionNo, Map<UUID, String> answers, String text, UUID actorId, OffsetDateTime submittedAt, boolean late, SubmissionState state,
                      AutoMarks autoMarks, OffsetDateTime returnedAt, UUID redoId, List<UsedFile> files) {}
    record GradeDraft(int revision, Marks marks, List<UsedFile> files, OffsetDateTime savedAt) {}
    record TutorSubmission(Homework homework, Submission submission, HomeworkContent content, Files contentFiles, GradeDraft draft, List<Result> results, Redo redo, int latestNo) {}
    record LearnerSubmission(int no, int versionNo, Map<UUID, String> answers, String text, OffsetDateTime submittedAt, boolean late, SubmissionState state, OffsetDateTime returnedAt,
                             List<UsedFile> files, LearnerContent content, Map<UUID, Boolean> right, List<Result> results, Redo redo, int latestNo) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Homeworks homeworks;
    private final Results results;
    private final Blobs blobs;
    private final Classes classes;

    Views(JdbcClient jdbc, JsonMapper json, Homeworks homeworks, Results results, Blobs blobs, Classes classes) {
        this.jdbc = jdbc;
        this.json = json;
        this.homeworks = homeworks;
        this.results = results;
        this.blobs = blobs;
        this.classes = classes;
    }

    List<TutorRow> ofTutor(UUID tutor, UUID course, UUID session) {
        List<Homework> all = homeworks.list(tutor, true, course, session);
        List<UUID> ids = all.stream().map(Homework::id).toList();
        Map<UUID, Tries> tries = homeworks.tries(ids);
        Set<UUID> begun = homeworks.begun(ids);
        Map<UUID, BigDecimal> scores = results.official(ids);
        Map<UUID, Integer> unread = unread(ids, tutor);
        OffsetDateTime now = Homeworks.moment();
        return all.stream().map(h -> {
            Tries t = tries.getOrDefault(h.id(), Tries.NONE);
            return new TutorRow(h, Progress.of(h, t, begun.contains(h.id()), now), t.latestNo(), t.latestAt(), t.latestLate(), scores.get(h.id()), t.redo() == null ? null : t.redo().dueAt(),
                    unread.getOrDefault(h.id(), 0));
        }).toList();
    }

    List<LearnerRow> ofLearner(UUID learner, UUID course, UUID session) { return rows(homeworks.list(learner, false, course, session), learner); }

    // shortcut: homeworks.list stops at the 500 newest, so these counts do too. Count in SQL when somebody gets that far.
    Overview counts(UUID caller, boolean tutor) {
        List<Homework> all = homeworks.list(caller, tutor, null, null);
        List<UUID> ids = all.stream().map(Homework::id).toList();
        Map<UUID, Tries> tries = homeworks.tries(ids);
        Set<UUID> begun = homeworks.begun(ids);
        Map<UUID, BigDecimal> scores = results.official(ids);
        return Overview.of(all.stream().map(h -> new Overview.Row(h, tries.getOrDefault(h.id(), Tries.NONE), begun.contains(h.id()), scores.get(h.id()))).toList(), Homeworks.moment());
    }

    /** What the learner can work on: corrections first, then by deadline, those without one last. */
    List<LearnerRow> todo(UUID learner) {
        return ofLearner(learner, null, null).stream()
                .filter(r -> r.right() != SubmitRight.NONE && (r.progress() == Progress.NOT_STARTED || r.progress() == Progress.IN_PROGRESS || r.progress() == Progress.REDO))
                .sorted(Comparator.comparing((LearnerRow r) -> r.right() != SubmitRight.REDO)
                        .thenComparing(r -> r.right() == SubmitRight.REDO ? r.redoDueAt() : r.dueWaiting() ? null : r.dueAt(), Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(5).toList();
    }

    private List<LearnerRow> rows(List<Homework> all, UUID learner) {
        List<UUID> ids = all.stream().map(Homework::id).toList();
        Map<UUID, Tries> tries = homeworks.tries(ids);
        Set<UUID> begun = homeworks.begun(ids);
        Map<UUID, BigDecimal> scores = results.official(ids);
        Map<UUID, Integer> unread = unread(ids, learner);
        OffsetDateTime now = Homeworks.moment();
        return all.stream().map(h -> {
            Tries t = tries.getOrDefault(h.id(), Tries.NONE);
            return new LearnerRow(h.id(), h.planId(), h.courseId(), h.sessionId(), h.title(), h.status(), Progress.of(h, t, begun.contains(h.id()), now), SubmitRight.of(h, t, now), h.dueAt(),
                    h.dueWaiting(), h.lateUntil(), h.latePolicy() == Homework.LatePolicy.ACCEPT, t.redo() == null ? null : t.redo().dueAt(), t.latestNo(), t.latestAt(), t.latestLate(),
                    scores.get(h.id()), h.maxPoints(), h.openedAt(), unread.getOrDefault(h.id(), 0));
        }).toList();
    }

    TutorDetail forTutor(UUID id, UUID tutor) {
        Homework h = homeworks.ofTutor(id, tutor);
        Tries t = homeworks.tries(id);
        OffsetDateTime now = Homeworks.moment();
        List<Event> events = jdbc.sql("SELECT actor_id, kind, detail::text AS detail, created_at FROM homework_events WHERE homework_id = ? ORDER BY id").param(id).query(Event.class).list();
        boolean stopped = h.sessionId() != null && classes.lesson(h.sessionId()).filter(l -> l.phase() == SessionPhase.STOPPED).isPresent();
        return new TutorDetail(h, homeworks.content(id, h.version()), files(homeworks.versionId(id, h.version())), Progress.of(h, t, homeworks.begun(List.of(id)).contains(id), now),
                SubmitRight.of(h, t, now) != SubmitRight.NONE, stopped, t.redo(), notes(id), events, lines(id), unread(List.of(id), tutor).getOrDefault(id, 0));
    }

    LearnerDetail forLearner(UUID id, UUID learner) {
        Homework h = homeworks.ofLearner(id, learner);
        Tries t = homeworks.tries(id);
        if (h.status() == Homework.Status.OPEN && h.solutionReleasedAt() == null && SubmitRight.of(h, t, Homeworks.moment()) == SubmitRight.NONE) {
            try {
                homeworks.askWhenLate(h); // otherwise the page is locked and the learner never gets to ask
                h = homeworks.ofLearner(id, learner);
            } catch (ApiException e) { /* booking is silent: what is known has to do for reading */ }
        }
        return new LearnerDetail(rows(List.of(h), learner).getFirst(), h.version(), h.maxSubmissions(), Math.max(0, h.maxSubmissions() - t.used()), learnerContent(h, h.version()),
                h.solutionReleasedAt() != null, t.redo(), notes(id), lines(id));
    }

    /** The one way a learner gets the questions. */
    private LearnerContent learnerContent(Homework h, int version) {
        boolean shown = h.solutionReleasedAt() != null;
        HomeworkContent c = homeworks.content(h.id(), version);
        Files f = files(homeworks.versionId(h.id(), version));
        List<LearnerQuestion> questions = c.questions().stream().map(q -> new LearnerQuestion(q.id(), q.type(), q.content(), q.options(), q.points(), shown ? q.correct() : null,
                shown ? q.explanation() : null)).toList();
        return new LearnerContent(c.instructions(), c.mode(), c.grading(), c.maxPoints(), questions, f.question(), c.references(), f.reference(), shown ? c.solution() : null,
                shown ? f.solution() : List.of());
    }

    TutorSubmission submissionForTutor(UUID id, UUID tutor, int no) {
        Homework h = homeworks.ofTutor(id, tutor);
        Submission s = submission(id, no);
        GradeDraft draft = jdbc.sql("SELECT * FROM grade_drafts WHERE submission_id = ?").param(s.id()).query((rs, n) -> new GradeDraft(rs.getInt("revision"),
                json.readValue(rs.getString("marks"), Marks.class), blobs.list(Use.GRADE_DRAFT, s.id()), rs.getObject("saved_at", OffsetDateTime.class))).optional().orElse(null);
        return new TutorSubmission(h, s, homeworks.content(id, s.versionNo()), files(homeworks.versionId(id, s.versionNo())), draft, results.of(s.id()), redoOf(s), homeworks.tries(id).latestNo());
    }

    LearnerSubmission submissionForLearner(UUID id, UUID learner, int no) {
        Homework h = homeworks.ofLearner(id, learner);
        Submission s = submission(id, no);
        boolean shown = h.solutionReleasedAt() != null;
        LearnerContent c = learnerContent(h, s.versionNo());
        HomeworkContent full = homeworks.content(id, s.versionNo());
        // Points of a multiple-choice question say whether it was right.
        List<Result> returned = results.of(s.id()).stream().map(r -> shown ? r : new Result(r.no(), r.score(), new Marks(r.marks().total(), open(full, r.marks().points()), r.marks().notes(),
                r.marks().comment()), r.actorId(), r.reason(), r.createdAt(), r.files())).toList();
        return new LearnerSubmission(s.no(), s.versionNo(), s.answers(), s.text(), s.submittedAt(), s.late(), s.state(), s.returnedAt(), s.files(), c,
                shown && s.autoMarks() != null ? s.autoMarks().right() : null, returned, redoOf(s), homeworks.tries(id).latestNo());
    }

    private static Map<UUID, BigDecimal> open(HomeworkContent c, Map<UUID, BigDecimal> points) {
        Map<UUID, BigDecimal> some = new HashMap<>(points);
        some.keySet().removeIf(id -> {
            Question q = c.question(id);
            return q == null || q.choice();
        });
        return some;
    }

    Submission submission(UUID homework, int no) {
        return jdbc.sql("SELECT * FROM submissions WHERE homework_id = ? AND no = ?").params(homework, no).query((rs, n) -> {
            String auto = rs.getString("auto_marks");
            UUID id = rs.getObject("id", UUID.class);
            return new Submission(id, homework, no, rs.getInt("version_no"), json.readValue(rs.getString("answers"), new TypeReference<Map<UUID, String>>() {}), rs.getString("text"),
                    rs.getObject("actor_id", UUID.class), rs.getObject("submitted_at", OffsetDateTime.class), rs.getBoolean("late"), SubmissionState.valueOf(rs.getString("state")),
                    auto == null ? null : json.readValue(auto, AutoMarks.class), rs.getObject("returned_at", OffsetDateTime.class), rs.getObject("redo_id", UUID.class), blobs.list(Use.SUBMISSION, id));
        }).optional().orElseThrow(Homeworks::notFound);
    }

    /** The request for corrections this submission got, used or not. */
    private Redo redoOf(Submission s) {
        return jdbc.sql("SELECT r.*, " + s.no() + " AS no FROM redo_requests r WHERE r.submission_id = ? AND r.withdrawn_at IS NULL").param(s.id()).query((rs, n) -> homeworks.redo(rs)).optional().orElse(null);
    }

    private List<Line> lines(UUID id) {
        return jdbc.sql("""
                SELECT s.no, s.version_no, s.submitted_at, s.late, s.state, s.returned_at, s.redo_id IS NOT NULL AS correction, g.score, CASE WHEN g.no > 1 THEN g.created_at END AS corrected_at
                FROM submissions s LEFT JOIN LATERAL (SELECT no, score, created_at FROM grade_versions WHERE submission_id = s.id ORDER BY no DESC LIMIT 1) g ON true
                WHERE s.homework_id = ? ORDER BY s.no DESC""").param(id).query(Line.class).list();
    }

    private List<Note> notes(UUID id) {
        return jdbc.sql("SELECT no AS version, note, created_at FROM homework_versions WHERE homework_id = ? AND note <> '' ORDER BY no").param(id).query(Note.class).list();
    }

    private Files files(UUID version) {
        return new Files(blobs.list(Use.HOMEWORK_QUESTION, version), blobs.list(Use.HOMEWORK_REFERENCE, version), blobs.list(Use.HOMEWORK_SOLUTION, version));
    }

    /** Messages of the other side since the caller last read them. */
    private Map<UUID, Integer> unread(List<UUID> ids, UUID caller) {
        Map<UUID, Integer> all = new HashMap<>();
        if (ids.isEmpty()) return all;
        jdbc.sql("""
                SELECT c.homework_id, count(*) FROM homework_comments c LEFT JOIN homework_comment_reads r ON r.homework_id = c.homework_id AND r.account_id = :caller
                WHERE c.homework_id IN (:ids) AND c.author_id <> :caller AND (r.read_at IS NULL OR c.created_at > r.read_at) GROUP BY c.homework_id""").param("ids", new HashSet<>(ids))
                .param("caller", caller).query(rs -> { all.put(rs.getObject(1, UUID.class), rs.getInt(2)); });
        return all;
    }
}
