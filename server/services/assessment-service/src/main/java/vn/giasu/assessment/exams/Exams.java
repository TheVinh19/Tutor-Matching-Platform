package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.Comparison.Change;
import vn.giasu.assessment.exams.Comparison.Line;
import vn.giasu.assessment.exams.Comparison.Standing;
import vn.giasu.assessment.exams.Comparison.Trend;
import vn.giasu.assessment.exams.Comparison.Warning;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.exams.Parts.Part;
import vn.giasu.assessment.exams.Releases.Seen;
import vn.giasu.assessment.exams.Retakes.Right;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Exams given to learners, read together with the attempts at them. */
@Component
public class Exams {
    /** answersOpen, explanationsOpen: the learner may read them now; see Releases. answersOpened: they were open once. */
    record Exam(UUID id, UUID planId, UUID tutorId, UUID learnerId, String kind, String subjectCode, String levelCode, String title,
                String topics, int questionCount, int durationMinutes, String instructions, boolean shuffleOptions, OffsetDateTime openAt,
                OffsetDateTime dueAt, String answerPolicy, OffsetDateTime answersVisibleAt, boolean answersOpen, boolean explanationsOpen, OffsetDateTime cancelledAt, String tutorComment,
                OffsetDateTime createdAt, int maxAttempts, String retakeRule, Double retakeBelow, int retakeWaitMinutes, String officialRule, OffsetDateTime endedAt, boolean answersOpened,
                String scorePolicy, String explanationPolicy, boolean watch) {
        ExamRules rules() {
            return new ExamRules(openAt, dueAt, cancelledAt, endedAt, answersOpened, maxAttempts, retakeRule, retakeBelow, retakeWaitMinutes, officialRule, scorePolicy, answerPolicy, explanationPolicy);
        }
    }
    /** no: counts from 1 in the exam. correctCount, total: questions marked by themselves only. score: out of 10, empty until the tutor has handed the attempt back, which one without essays needs not; waiting tells that from a score the reader may not see. */
    record AttemptSummary(UUID id, int no, String variantCode, OffsetDateTime startedAt, OffsetDateTime deadlineAt, OffsetDateTime submittedAt, boolean late,
                          Integer correctCount, int total, String submitKind, Double score, boolean waiting, boolean scoreOpen, OffsetDateTime returnedAt, OffsetDateTime reviewUntil) {
        boolean submitted() { return submittedAt != null; }
        boolean graded() { return score != null; }
        /** Without what the reader may not see yet. */
        AttemptSummary seen(Seen s) {
            return new AttemptSummary(id, no, variantCode, startedAt, deadlineAt, submittedAt, late, s.answers() ? correctCount : null, total, submitKind, s.score() ? score : null, waiting, scoreOpen, returnedAt, scoreOpen ? reviewUntil : null);
        }
        /** Percent of the 10 points; for an exam without essays the share of right answers. */
        Double percent() { return score == null ? null : Scoring.percent(score, Scoring.FULL); }
    }
    /** GRADING: submitted, but an essay still waits for the tutor, so there is no score yet and the exam counts nowhere. */
    enum State { SCHEDULED, OPEN, IN_PROGRESS, GRADING, SUBMITTED, MISSED, CANCELLED }
    /**
     * attempt: the one being taken, else the latest; state is about it. official: the one that counts, empty while there is none or the reader may not see its score.
     * used: attempts so far. grading: one of them waits for the tutor.
     */
    record ExamView(Exam exam, AttemptSummary attempt, State state, AttemptSummary official, int used, boolean grading, Right right) {}
    record ExamDetail(Exam exam, AttemptSummary attempt, State state, AttemptSummary official, int used, boolean grading, Right right, List<Part> parts) {}
    /** correct, total: questions marked by themselves. points, percent: all questions of the topic, empty while one of its essays is not graded. */
    record TopicScore(String topic, int correct, int total, Double points, double maxPoints, Double percent) {}
    record Compared(List<Taken> exams, Change overall, List<Line> topics, List<Warning> warnings) {}
    record Taken(Exam exam, AttemptSummary attempt, Double percent, double averageDifficulty) {}
    /**
     * One question of a graded attempt under the topic it counts for today: a merged topic counts as the one that replaced it. correct is empty
     * where an answer can be partly right.
     */
    record Graded(UUID topicId, String topic, Integer grade, int difficulty, Boolean correct, double points, double maxPoints) {}
    private record Mark(UUID topicId, String topic, Integer grade) {}
    /** page counts from 1, no is the number printed there, box the place as in QuestionBody.Paper. */
    public record Spot(int page, int no, List<Double> box) {}
    /** A question with what it is worth and what it brought. */
    record Marked(Row row, ItemResult result) {}
    /**
     * One question of an attempt. answer and body.correct are in original letters; the learner sees them through optionOrder. An essay has a
     * text, photos of the working or both instead of an answer. maxPoints: what the tutor set for it alone; what it is worth is in {@link Marked}.
     */
    record Row(int position, UUID questionId, UUID sectionId, UUID stimulusId, String optionOrder, String answer, int answerVersion, String answerId, Double credit,
               String topic, int difficulty, String content, QuestionBody body, String explanation, QuestionType type, Double maxPoints, String answerText,
               Double essayPoints, Double overridePoints, String essayComment, UUID itemId, int filesVersion, boolean hasFiles, String criteria, int gradeVersion, boolean hasMarked) {
        boolean essay() { return type.essay(); }
        /** As the learner may see it before the attempt is handed back: without a trace of what the tutor did so far. */
        Row ungraded() {
            return new Row(position, questionId, sectionId, stimulusId, optionOrder, answer, answerVersion, answerId, credit, topic, difficulty, content, body, explanation, type, maxPoints, answerText,
                    null, null, null, itemId, filesVersion, hasFiles, null, 0, false);
        }
        boolean answered() { return essay() ? answerText != null || hasFiles : answer != null; }
        List<String> displayed() { return type.lettered() ? optionOrder.chars().mapToObj(c -> body.text((char) c)).toList() : List.of(); }
        String shown(String original) { return AnswerCode.shown(type, original, optionOrder); }
        String original(String shown) { return AnswerCode.original(type, shown, optionOrder); }
    }

    /** SQL: until when answers to an attempt are taken, because the last ones may still be on their way at the deadline. */
    public static final String CUT_OFF = "deadline_at + make_interval(secs => 60)";
    /** SQL: the learner of exam e may see its right answers now. */
    public static final String ANSWERS_OPEN = "coalesce(e.answers_visible_at <= app_now(), false)";
    /** SQL: and the explanations. */
    public static final String EXPLANATIONS_OPEN = "(" + ANSWERS_OPEN + " AND coalesce(e.explanations_visible_at <= app_now(), false))";
    private static final String EXAM = """
            SELECT id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, topics, question_count, duration_minutes, instructions,
                   shuffle_options, open_at, due_at, answer_policy, answers_visible_at, coalesce(answers_visible_at <= app_now(), false) AS answers_open,
                   coalesce(explanations_visible_at <= app_now(), false) AS explanations_open, cancelled_at, tutor_comment, created_at,
                   max_attempts, retake_rule, retake_below, retake_wait_minutes, official_rule, ended_at, answers_opened_once_at IS NOT NULL AS answers_opened, score_policy, explanation_policy, watch FROM exams""";
    private static final String ATTEMPT = """
            SELECT id, no, variant_code, started_at, deadline_at, submitted_at, late, correct_count, total, submit_kind, score, submitted_at IS NOT NULL AND score IS NULL AS waiting, coalesce(score_visible_at <= app_now(), false) AS score_open,
                   returned_at, score_visible_at + interval '7 days' AS review_until FROM attempts""";
    private static final String ROWS = """
            SELECT i.position, q.id AS question_id, q.section_id, q.stimulus_id, i.option_order, i.answer, i.answer_version, i.answer_id, i.credit, q.topic, q.difficulty,
                   q.content, q.body, q.explanation, q.type, q.max_points, i.answer_text, i.essay_points, i.override_points, i.essay_comment, i.id AS item_id, i.files_version,
                   EXISTS (SELECT 1 FROM file_uses u WHERE u.kind = 'EXAM_ANSWER' AND u.ref_id = i.id) AS has_files, i.criteria::text AS criteria, i.grade_version,
                   EXISTS (SELECT 1 FROM file_uses u WHERE u.kind = 'EXAM_MARKED' AND u.ref_id = i.id) AS has_marked
            FROM attempt_items i JOIN exam_questions q ON q.id = i.exam_question_id WHERE i.attempt_id = ? ORDER BY i.position""";

    private static final RowMapper<Row> ROW = QuestionBody.rows(Row.class);

    /** In the order of ROWS. */
    private static final String TOPICS = """
            SELECT coalesce(m.id, t.id) AS topic_id, coalesce(m.name, t.name, q.topic) AS topic, coalesce(m.grade, t.grade) AS grade
            FROM attempt_items i JOIN exam_questions q ON q.id = i.exam_question_id LEFT JOIN topics t ON t.id = q.topic_id
            LEFT JOIN topics m ON m.id = t.merged_into WHERE i.attempt_id = ? ORDER BY i.position""";
    static final int MAX_COMPARED = 6;

    private final JdbcClient jdbc;
    private final Blobs blobs;

    Exams(JdbcClient jdbc, Blobs blobs) {
        this.jdbc = jdbc;
        this.blobs = blobs;
    }

    /** While an exam runs, its learner gets no help from self practice. */
    public boolean taking(UUID learner) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM attempts WHERE learner_id = ? AND submitted_at IS NULL AND " + CUT_OFF + " > app_now())").param(learner)
                .query(Boolean.class).single();
    }

    Exam get(UUID id) { return find(id, ""); }

    /** Locks the exam: starting it, taking it back and moving its due time exclude one another. */
    Exam lock(UUID id) { return find(id, " FOR UPDATE"); }

    private Exam find(UUID id, String lock) {
        return jdbc.sql(EXAM + " WHERE id = ?" + lock).param(id).query(Exam.class).optional().orElseThrow(Exams::notFound);
    }

    List<Exam> ofPlans(List<UUID> plans) {
        return jdbc.sql(EXAM + " WHERE plan_id IN (:plans) ORDER BY created_at").param("plans", plans).query(Exam.class).list();
    }

    List<Exam> ofLearner(UUID learner) {
        return jdbc.sql(EXAM + " WHERE learner_id = ? ORDER BY created_at DESC").param(learner).query(Exam.class).list();
    }

    /** The first one first. Only the last can still be open. */
    List<AttemptSummary> attempts(UUID examId) { return jdbc.sql(ATTEMPT + " WHERE exam_id = ? ORDER BY no").param(examId).query(AttemptSummary.class).list(); }

    /** One that belongs to this exam; any other looks the same as none. */
    AttemptSummary attempt(UUID examId, UUID attemptId) {
        return jdbc.sql(ATTEMPT + " WHERE exam_id = ? AND id = ?").params(examId, attemptId).query(AttemptSummary.class).optional().orElseThrow(Exams::notFound);
    }

    /** For a request from before they named the attempt. Of several it is never guessed which one is meant. */
    Optional<AttemptSummary> only(Exam e) {
        if (e.maxAttempts() > 1) throw reload();
        return attempts(e.id()).stream().findFirst();
    }

    static ApiException reload() { return new ApiException(HttpStatus.CONFLICT, "RELOAD_NEEDED", "Bài này có nhiều lượt thi. Tải lại trang rồi làm tiếp"); }

    List<Row> rows(UUID attemptId) { return jdbc.sql(ROWS).param(attemptId).query(ROW).list(); }

    /** Photos of the working. */
    List<UsedFile> files(Row r) { return r.hasFiles() ? blobs.list(Use.EXAM_ANSWER, r.itemId()) : List.of(); }

    /** Files of the tutor with the corrections. */
    List<UsedFile> markedFiles(Row r) { return r.hasMarked() ? blobs.list(Use.EXAM_MARKED, r.itemId()) : List.of(); }

    Layout layout(UUID examId) {
        return Layout.of(jdbc.sql("SELECT layout::text FROM exams WHERE id = ?").param(examId).query((rs, n) -> Optional.ofNullable(rs.getString(1))).single().orElse(null));
    }

    /** The pictures of the pages it is taken on; none for an exam of typed questions. */
    public List<UUID> pages(UUID examId) {
        return jdbc.sql("SELECT (p ->> 'fileId')::uuid FROM exams, jsonb_array_elements(paper -> 'pages') WITH ORDINALITY x(p, n) WHERE id = ? ORDER BY n").param(examId).query(UUID.class).list();
    }

    /** Where the question stands on these pages. The file is left out: in an exam without pages it would name one the learner does not get. */
    static Spot spot(Row r, List<UUID> pages) { return spot(r.body(), pages); }

    static Spot spot(QuestionBody body, List<UUID> pages) {
        QuestionBody.Paper at = body.paper();
        return pages.isEmpty() || at == null ? null : new Spot(at.page(), at.no(), at.box());
    }

    /** What every question of an attempt is worth and brought. Before the attempt is closed nothing is marked. */
    List<Marked> marked(UUID attemptId) { return marked(layoutOf(attemptId), rows(attemptId)); }

    /** What the tutor did is left out; see {@link Row#ungraded}. */
    List<Marked> ungraded(UUID attemptId) { return marked(layoutOf(attemptId), rows(attemptId).stream().map(Row::ungraded).toList()); }

    private Layout layoutOf(UUID attemptId) { return layout(jdbc.sql("SELECT exam_id FROM attempts WHERE id = ?").param(attemptId).query(UUID.class).single()); }

    private static List<Marked> marked(Layout layout, List<Row> rows) {
        Map<UUID, Double> max = Points.max(layout, items(rows));
        return rows.stream().map(r -> new Marked(r, ItemResult.of(r, max.get(r.questionId())))).toList();
    }

    private static List<Points.Item> items(List<Row> rows) { return rows.stream().map(r -> new Points.Item(r.questionId(), r.sectionId(), r.maxPoints())).toList(); }

    /** Out of 10; empty while a question waits for the tutor. */
    Double score(UUID attemptId) {
        Layout layout = layoutOf(attemptId);
        List<Row> rows = rows(attemptId);
        List<Marked> marked = marked(layout, rows);
        if (marked.stream().anyMatch(m -> m.result().earned() == null)) return null;
        double total = Points.total(layout, items(rows));
        return total == 0 ? 0 : Scoring.score(Scoring.FULL * marked.stream().mapToDouble(m -> m.result().earned()).sum() / total);
    }

    /** In the order of {@link #rows}. */
    List<Graded> graded(UUID attemptId) {
        List<Mark> topics = jdbc.sql(TOPICS).param(attemptId).query(Mark.class).list();
        List<Marked> marked = marked(attemptId);
        return IntStream.range(0, marked.size()).mapToObj(i -> {
            Row r = marked.get(i).row();
            ItemResult result = marked.get(i).result();
            return new Graded(topics.get(i).topicId(), topics.get(i).topic(), topics.get(i).grade(), r.difficulty(),
                    r.type() == QuestionType.MULTIPLE_CHOICE && result.outcome() != Outcome.PARTIAL ? result.outcome() == Outcome.RIGHT : null,
                    result.earned() == null ? 0 : result.earned(), result.max());
        }).toList();
    }

    /** Attempts at exams of this tutor that wait for essays to be graded, the longest waiting first. An exam is there once for each. */
    List<ExamView> toGrade(UUID tutor) {
        return jdbc.sql(EXAM + " WHERE tutor_id = ? AND id IN (SELECT exam_id FROM attempts WHERE submitted_at IS NOT NULL AND score IS NULL)")
                .param(tutor).query(Exam.class).list().stream().flatMap(e -> {
                    List<AttemptSummary> attempts = attempts(e.id());
                    return attempts.stream().filter(a -> a.submitted() && !a.graded()).map(a -> view(e, attempts, a, false));
                }).sorted(Comparator.comparing(v -> v.attempt().submittedAt())).toList();
    }

    /** What the exam is made of, without a word of it. */
    List<Part> parts(UUID examId) {
        return Parts.of(layout(examId), jdbc.sql("SELECT id, section_id, max_points AS own, type, body FROM exam_questions WHERE exam_id = ? ORDER BY position").param(examId)
                .query(QuestionBody.rows(Parts.Question.class)).list());
    }

    ExamView view(Exam e, boolean learner) {
        List<AttemptSummary> attempts = attempts(e.id());
        return view(e, attempts, attempts.isEmpty() ? null : attempts.getLast(), learner);
    }

    private static ExamView view(Exam e, List<AttemptSummary> attempts, AttemptSummary a, boolean learner) {
        AttemptSummary official = Retakes.official(e.officialRule(), attempts).filter(o -> !learner || o.scoreOpen()).map(o -> o.seen(Releases.seen(e, o, learner))).orElse(null);
        return new ExamView(e, a == null ? null : a.seen(Releases.seen(e, a, learner)), state(e, a), official, attempts.size(), attempts.stream().anyMatch(x -> x.submitted() && !x.graded()),
                Retakes.of(e.rules(), attempts, AppTime.now()));
    }

    /** With the official attempt, the first handed in first; an exam without a score counts nowhere. */
    private List<ExamView> counted(List<Exam> exams) {
        return exams.stream().map(e -> view(e, false)).filter(v -> v.official() != null).sorted(Comparator.comparing(v -> v.official().submittedAt())).toList();
    }

    /**
     * Submitted exams of one renewal chain side by side, the first submitted first. One id that is not such an exam refuses the whole
     * request without telling which. min: how many are needed at least.
     */
    Compared compare(List<UUID> chain, List<UUID> ids, int min) {
        if (ids.size() < min || ids.size() > MAX_COMPARED || ids.stream().distinct().count() < ids.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EXAMS", "Chọn từ " + min + " đến " + MAX_COMPARED + " bài khác nhau");
        }
        List<ExamView> taken = counted(ofPlans(chain).stream().filter(e -> ids.contains(e.id())).toList());
        if (taken.size() < ids.size()) throw notFound();
        Comparison c = Comparison.of(taken.stream().map(v -> graded(v.official().id())).toList());
        List<Taken> exams = new ArrayList<>();
        for (int i = 0; i < taken.size(); i++) {
            AttemptSummary a = taken.get(i).official();
            exams.add(new Taken(taken.get(i).exam(), a, a.percent(), c.averageDifficulty().get(i)));
        }
        return new Compared(exams, c.overall(), c.topics(), c.warnings());
    }

    /** The same for the learner, now: the topics of an exam whose answers or score are closed are left out. An exam with a hidden score looks like one that is not there. */
    Compared forLearner(Compared c) {
        List<Taken> exams = new ArrayList<>();
        List<Boolean> open = new ArrayList<>();
        for (Taken t : c.exams()) {
            Exam now = jdbc.sql(EXAM + " WHERE id = ?").param(t.exam().id()).query(Exam.class).optional().orElse(t.exam());
            Seen seen = Releases.seen(now, jdbc.sql(ATTEMPT + " WHERE id = ?").param(t.attempt().id()).query(AttemptSummary.class).optional().orElse(null), true);
            open.add(seen.answers() && seen.score()); // points by topic add up to the score
            exams.add(new Taken(now, t.attempt().seen(seen), seen.score() ? t.percent() : null, t.averageDifficulty()));
        }
        Change overall = exams.stream().allMatch(t -> t.percent() != null) ? c.overall() : new Change(null, Trend.NOT_COMPARABLE);
        List<Line> topics = open.contains(false) ? c.topics().stream().map(l -> l.without(open)).filter(l -> l.cells().stream().anyMatch(Objects::nonNull)).toList() : c.topics();
        return new Compared(exams, overall, topics, c.warnings());
    }

    /** Those whose answers the learner does not see now. */
    List<UUID> closed(List<UUID> ids) {
        return jdbc.sql("SELECT id FROM exams e WHERE id IN (:ids) AND NOT " + ANSWERS_OPEN).param("ids", ids).query(UUID.class).list();
    }

    /** What the latest exams of a renewal chain say about each topic; empty while there is nothing to go on. */
    public List<Standing> standings(List<UUID> chain) {
        List<ExamView> taken = counted(ofPlans(chain));
        return Comparison.standings(taken.subList(Math.max(0, taken.size() - MAX_COMPARED), taken.size()).stream().map(v -> graded(v.official().id())).toList());
    }

    static State state(Exam e, AttemptSummary a) {
        if (a != null) return !a.submitted() ? State.IN_PROGRESS : a.graded() ? State.SUBMITTED : State.GRADING;
        if (e.cancelledAt() != null) return State.CANCELLED;
        OffsetDateTime now = AppTime.now();
        if (e.openAt() != null && now.isBefore(e.openAt())) return State.SCHEDULED;
        return e.dueAt() != null && !now.isBefore(e.dueAt()) ? State.MISSED : State.OPEN;
    }

    /** scored: every essay has its points, and the reader may see them. */
    static List<TopicScore> byTopic(List<Marked> questions, boolean scored) {
        return questions.stream().collect(Collectors.groupingBy(m -> m.row().topic(), LinkedHashMap::new, Collectors.toList())).entrySet().stream().map(t -> {
            List<Marked> alone = t.getValue().stream().filter(m -> !m.row().essay()).toList();
            int correct = (int) alone.stream().filter(m -> m.result().outcome() == Outcome.RIGHT).count();
            double max = t.getValue().stream().mapToDouble(m -> m.result().max()).sum();
            Double points = !scored && alone.size() < t.getValue().size() ? null : t.getValue().stream().mapToDouble(m -> m.result().earned()).sum();
            return new TopicScore(t.getKey(), correct, alone.size(), points == null ? null : Scoring.score(points), Scoring.score(max),
                    points == null ? null : Scoring.percent(points, max));
        }).toList();
    }

    public static void requireWindow(OffsetDateTime openAt, OffsetDateTime dueAt) {
        if (dueAt != null && (!dueAt.isAfter(AppTime.now()) || (openAt != null && !dueAt.isAfter(openAt)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WINDOW", "Hạn nộp phải sau giờ mở và sau hiện tại");
        }
    }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy bài kiểm tra"); }
}
