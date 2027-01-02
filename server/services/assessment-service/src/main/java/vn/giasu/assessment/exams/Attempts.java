package vn.giasu.assessment.exams;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.exams.AttemptTimes.Times;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.Marked;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.exams.Exams.Spot;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Retakes.Right;
import vn.giasu.assessment.exams.Variants.Place;
import vn.giasu.assessment.exams.Variants.Variant;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.files.ContentFiles;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.assessment.questions.QuestionBank.Candidate;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * The learner's attempts at an exam, one at a time: started once, saved answer by answer, closed exactly once. Answers are taken until a minute
 * after the deadline, because the last ones may still be on their way; from then on only what is saved counts, whoever closes the attempt.
 */
@Component
class Attempts {
    /**
     * version: the one the browser has of this answer; choice null clears it. answerId: made by the browser for every choice. sent, only looked at
     * in a submission: the ids of earlier choices that got no reply, so one of them may be here already. text: an essay, which has no choice.
     */
    record Answer(@NotNull @Min(1) Integer position, @Size(max = AnswerCode.MAX) String choice, @Min(0) Integer version, @Size(max = 40) String answerId,
                  List<@NotNull String> sent, @Size(max = MAX_TEXT) String text) {}
    record Saved(int position, int version) {}
    /** Another device changed this answer: what the server has now. */
    record Conflict(int position, String choice, String text, int version, String answerId) {}
    record SaveResult(List<Saved> saved, List<Conflict> conflicts) {}
    /** numeric: a number is asked for. filesVersion: see {@link AnswerFiles}. paper: where it stands on the pages of the exam, if it has any. */
    record ItemView(int position, UUID sectionId, UUID stimulusId, String topic, QuestionType type, Format format, double maxPoints, Rule rule, boolean numeric, String content, List<String> options,
                    String chosen, String text, int version, String answerId, List<UsedFile> files, int filesVersion, Spot paper) {}
    /** now: business time of the server, because the clock of the learner's device may be wrong. */
    record AttemptView(UUID attemptId, int no, String variantCode, UUID examId, OffsetDateTime deadlineAt, OffsetDateTime now, List<Section> sections, List<Stimulus> stimuli, List<UUID> pages, List<ItemView> items) {}
    private record Asked(UUID id, QuestionType type, QuestionBody body) {
        String order(Random rnd) { return AnswerCode.order(type, body, rnd); }
    }
    record Open(UUID id, UUID examId, OffsetDateTime submittedAt, boolean over) {}

    /** Of one essay, in characters. */
    static final int MAX_TEXT = 20_000;
    private static final String CUT_OFF = Exams.CUT_OFF;
    private static final RowMapper<Asked> ASKED = QuestionBody.rows(Asked.class);
    private static final String OPEN = "SELECT id, exam_id, submitted_at, " + CUT_OFF + " <= app_now() AS over FROM attempts";

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Releases releases;
    private final Outbox outbox;

    private final ContentFiles files;
    private final Variants variants;
    private final AttemptTimes times;

    Attempts(JdbcClient jdbc, Exams exams, Releases releases, Outbox outbox, ContentFiles files, Variants variants, AttemptTimes times) {
        this.times = times;
        this.variants = variants;
        this.files = files;
        this.releases = releases;
        this.jdbc = jdbc;
        this.exams = exams;
        this.outbox = outbox;
    }

    /**
     * Starting twice, also from another device, goes on with the same attempt: same questions, same deadline, the answers saved so far.
     * no: the attempt the learner means to start. Every one after the first has to be asked for by its number, so a page that only wanted to go on with
     * the one that has just ended does not use up the next.
     */
    @Transactional
    AttemptView start(UUID examId, Integer no) {
        Exam e = exams.lock(examId);
        List<AttemptSummary> before = exams.attempts(examId);
        Right right = Retakes.of(e.rules(), before, AppTime.now());
        int next = before.size() + 1;
        switch (right.kind()) {
            case CONTINUE -> {
                requireOpen(jdbc.sql(OPEN + " WHERE id = ?").param(before.getLast().id()).query(Open.class).single());
                return view(e, before.getLast().id());
            }
            case NOT_OPEN -> throw new ApiException(HttpStatus.CONFLICT, "EXAM_NOT_OPEN", "Bài chưa tới giờ mở");
            case WAIT -> throw new ApiException(HttpStatus.CONFLICT, "RETAKE_WAIT", "Chưa hết thời gian chờ trước lượt thi tiếp theo");
            case WAIT_GRADING -> throw new ApiException(HttpStatus.CONFLICT, "RETAKE_WAIT", "Chờ gia sư chấm xong lượt trước");
            case NONE -> throw none(e, before, right);
            case AGAIN -> { if (no == null || no != next) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_SUBMITTED", "Lượt này đã nộp. Mở lại trang bài để thi lượt tiếp theo"); }
            case FIRST -> {}
        }
        if (jdbc.sql("SELECT snapshot_at IS NULL FROM exams WHERE id = ?").param(examId).query(Boolean.class).single()) copyPicked(e);
        List<Variant> codes = variants.of(examId);
        Variant code = codes.isEmpty() ? null : Variants.next(codes, before.isEmpty() ? null : before.getLast().variantCode());
        List<Place> places = code != null ? code.places() : jdbc.sql("SELECT id, type, body FROM exam_questions WHERE exam_id = ? ORDER BY position").param(examId).query(ASKED).list().stream()
                .map(q -> new Place(q.id(), q.order(e.shuffleOptions() ? ThreadLocalRandom.current() : null))).toList();
        UUID attemptId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO attempts (id, no, variant_code, exam_id, learner_id, deadline_at, total)
                SELECT ?, ?, ?, id, learner_id, least(app_now() + make_interval(mins => duration_minutes), due_at),
                    (SELECT count(*) FROM exam_questions q WHERE q.exam_id = exams.id AND q.type <> 'ESSAY') FROM exams WHERE id = ?""")
                .params(attemptId, next, code == null ? null : code.code(), examId).update();
        for (int i = 0; i < places.size(); i++) {
            jdbc.sql("INSERT INTO attempt_items (attempt_id, position, exam_question_id, option_order) VALUES (?, ?, ?, ?)")
                    .params(attemptId, i + 1, places.get(i).questionId(), places.get(i).optionOrder()).update();
        }
        return view(e, attemptId);
    }

    private static ApiException none(Exam e, List<AttemptSummary> before, Right right) {
        if (e.cancelledAt() != null) return new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Gia sư đã thu hồi bài này");
        if (before.isEmpty()) return new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Đã quá hạn nộp bài này");
        return new ApiException(HttpStatus.CONFLICT, "ALREADY_SUBMITTED", right.left() == 0 ? "Bài đã nộp" : "Bài này không thi lại được nữa");
    }

    /** Two devices that answer different questions are both kept. On the same question the one with the older version gets a conflict. */
    @Transactional
    SaveResult save(UUID attempt, List<Answer> answers, Times spent) {
        Open a = lockOpen(attempt);
        times.add(attempt, spent);
        return answers.isEmpty() ? new SaveResult(List.of(), List.of()) : apply(a, answers, false);
    }

    /** Locked, and answers are still taken. */
    Open lockOpen(UUID attempt) {
        Open a = lock(attempt);
        requireOpen(a);
        return a;
    }

    /** The attempt of an exam that is taken once, for a page from before requests named it. */
    UUID only(UUID examId) {
        return exams.only(exams.get(examId)).map(AttemptSummary::id).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_STARTED", "Chưa bắt đầu làm bài"));
    }

    /** The attempt must belong to this exam and this learner; anything else looks the same as none. */
    void require(UUID examId, UUID attempt, UUID learner) {
        if (jdbc.sql("SELECT count(*) FROM attempts a JOIN exams e ON e.id = a.exam_id WHERE a.id = ? AND e.id = ? AND e.learner_id = ?").params(attempt, examId, learner)
                .query(Integer.class).single() == 0) throw Exams.notFound();
    }

    /** Submitting again changes nothing. After the cut-off the answers sent along are ignored. */
    @Transactional
    void submit(UUID attempt, List<Answer> answers, Times spent) {
        exams.lock(examOf(attempt));
        Open a = lock(attempt);
        if (a.submittedAt() == null && !a.over()) {
            times.add(attempt, spent);
            apply(a, answers, true);
        }
        close(a);
    }

    /** Attempts past the cut-off, the oldest first. */
    List<UUID> overdue() {
        return jdbc.sql("SELECT id FROM attempts WHERE submitted_at IS NULL AND " + CUT_OFF + " <= app_now() ORDER BY deadline_at").query(UUID.class).list();
    }

    Optional<OffsetDateTime> nextOverdue() {
        return jdbc.sql("SELECT " + CUT_OFF + " FROM attempts WHERE submitted_at IS NULL AND " + CUT_OFF + " > app_now() ORDER BY deadline_at LIMIT 1")
                .query(OffsetDateTime.class).optional();
    }

    @Transactional
    void closeOverdue(UUID attempt) {
        exams.lock(examOf(attempt));
        Open a = lock(attempt);
        if (a.over()) close(a);
    }

    /**
     * The one place that ends an attempt, for the learner and for the job. The caller holds the locks on the exam and the attempt, so whoever comes
     * second finds it closed: graded once, one event. An attempt closed late counts as submitted at its deadline. Essays wait for the tutor,
     * except those left empty.
     */
    private void close(Open a) {
        if (a.submittedAt() != null) return;
        for (Row r : exams.rows(a.id())) {
            if (!r.essay()) {
                jdbc.sql("UPDATE attempt_items SET credit = ? WHERE attempt_id = ? AND position = ?").params(Marking.credit(r.type(), r.body(), r.answer()), a.id(), r.position()).update();
            } else if (!r.answered()) {
                jdbc.sql("UPDATE attempt_items SET essay_points = 0 WHERE attempt_id = ? AND position = ?").params(a.id(), r.position()).update();
            }
        }
        String kind = a.over() ? "AUTO" : "LEARNER";
        jdbc.sql("UPDATE attempts SET submitted_at = " + (a.over() ? "deadline_at" : "app_now()") + ", submit_kind = ? WHERE id = ?").params(kind, a.id()).update();
        if (exams.score(a.id()) != null) jdbc.sql("UPDATE attempts SET returned_at = submitted_at WHERE id = ?").param(a.id()).update(); // nothing for the tutor to do
        boolean graded = settle(a.id());
        releases.settle(a.examId());
        Exam e = exams.get(a.examId());
        outbox.add("assessment.events", e.id().toString(), "EXAM_SUBMITTED", Map.of("examId", e.id(), "planId", e.planId(), "learnerId", e.learnerId(),
                "tutorId", e.tutorId(), "kind", e.kind(), "title", e.title(), "submitKind", kind,
                "needsGrading", !graded));
    }

    /** Brings what follows from the marks up to date: the outcome of every question, how many are right, and the score once the attempt was handed back. Never before: nobody is to see the tutor at work. */
    boolean settle(UUID attempt) {
        List<Marked> marked = exams.marked(attempt);
        for (Marked m : marked) {
            Outcome outcome = m.result().outcome();
            jdbc.sql("UPDATE attempt_items SET outcome = ?, correct = ? WHERE attempt_id = ? AND position = ?")
                    .params(outcome.name(), m.row().essay() ? null : outcome == Outcome.RIGHT, attempt, m.row().position()).update();
        }
        Double score = jdbc.sql("SELECT returned_at IS NOT NULL FROM attempts WHERE id = ?").param(attempt).query(Boolean.class).single() ? exams.score(attempt) : null;
        jdbc.sql("UPDATE attempts SET correct_count = ?, score = ? WHERE id = ?")
                .params(marked.stream().filter(m -> !m.row().essay() && m.result().outcome() == Outcome.RIGHT).count(), score, attempt).update();
        return score != null;
    }

    /**
     * A choice (or the text of an essay) on the present version always makes a new one, also when it is the letter that is here already: an older request that is still on
     * its way then comes too late. last: nothing can be settled afterwards, so an answer here that the same browser sent gives way to its newer one.
     */
    private SaveResult apply(Open a, List<Answer> answers, boolean last) {
        Map<Integer, Row> rows = exams.rows(a.id()).stream().collect(Collectors.toMap(Row::position, Function.identity()));
        List<Saved> saved = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();
        for (Answer answer : answers) {
            Row row = rows.get(answer.position());
            if (row == null) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_POSITION", "Câu " + answer.position() + " không có trong bài");
            if (row.essay() ? answer.choice() != null : answer.text() != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ANSWER", "Câu " + answer.position() + (row.essay() ? " là bài viết" : " không phải bài viết"));
            }
            String original = row.essay() ? text(answer.text()) : row.original(answer.choice());
            boolean current = row.answerVersion() == (answer.version() == null ? 0 : answer.version());
            if (!current && Objects.equals(original, row.essay() ? row.answerText() : row.answer())) { // for example sent again because the reply was lost
                saved.add(new Saved(row.position(), row.answerVersion()));
            } else if (current || last && answer.sent() != null && answer.sent().contains(row.answerId())) {
                jdbc.sql("UPDATE attempt_items SET " + (row.essay() ? "answer_text" : "answer") + " = ?, answer_version = answer_version + 1, answer_id = ? WHERE attempt_id = ? AND position = ?")
                        .params(original, answer.answerId(), a.id(), row.position()).update();
                saved.add(new Saved(row.position(), row.answerVersion() + 1));
            } else {
                conflicts.add(new Conflict(row.position(), row.shown(row.answer()), row.answerText(), row.answerVersion(), row.answerId()));
            }
        }
        jdbc.sql("UPDATE attempts SET last_saved_at = app_now() WHERE id = ?").param(a.id()).update();
        return new SaveResult(saved, conflicts);
    }

    /** A blank essay is no essay. PostgreSQL cannot store the character 0. */
    private static String text(String written) { return written == null || written.isBlank() ? null : written.replace("\0", ""); }

    private Open lock(UUID attempt) { return jdbc.sql(OPEN + " WHERE id = ? FOR UPDATE").param(attempt).query(Open.class).optional().orElseThrow(Exams::notFound); }

    private UUID examOf(UUID attempt) { return jdbc.sql("SELECT exam_id FROM attempts WHERE id = ?").param(attempt).query(UUID.class).optional().orElseThrow(Exams::notFound); }

    private static void requireOpen(Open a) {
        if (a.submittedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_SUBMITTED", "Bài đã nộp");
        if (a.over()) throw new ApiException(HttpStatus.CONFLICT, "TIME_OVER", "Đã hết giờ làm bài");
    }

    private AttemptView view(Exam e, UUID attempt) {
        AttemptSummary a = exams.attempt(e.id(), attempt);
        Layout layout = exams.layout(e.id());
        List<UUID> pages = exams.pages(e.id());
        List<ItemView> items = exams.marked(a.id()).stream().map(m -> {
            Row r = m.row();
            return new ItemView(r.position(), layout.sections().get(layout.indexOf(r.sectionId())).id(), r.stimulusId(), r.topic(), r.type(), r.body().format(), Scoring.score(m.result().max()),
                    Marking.rule(r.type(), r.body()), r.body().numeric(), r.content(), r.displayed(), r.shown(r.answer()), r.answerText(), r.answerVersion(), r.answerId(), exams.files(r), r.filesVersion(), Exams.spot(r, pages));
        }).toList();
        return new AttemptView(a.id(), a.no(), a.variantCode(), e.id(), a.deadlineAt(), AppTime.now(), layout.sections(), layout.stimuli(), pages, items);
    }

    /** An exam assigned before exams had questions of their own: pick them from the bank once and keep the copy. */
    private void copyPicked(Exam e) {
        List<String> topics = e.topics() == null ? List.of() : List.of(e.topics().split("\n"));
        List<UUID> picked = QuestionBank.pick(candidates(e.subjectCode(), e.levelCode(), e.tutorId(), topics), e.questionCount(), ThreadLocalRandom.current());
        if (picked.size() < e.questionCount()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_QUESTIONS", "Ngân hàng câu hỏi không còn đủ câu cho bài này");
        }
        for (int i = 0; i < picked.size(); i++) {
            jdbc.sql("""
                    INSERT INTO exam_questions (id, exam_id, position, source_question_id, topic_id, topic, difficulty, type, content, body, passage,
                        passage_format, explanation)
                    SELECT gen_random_uuid(), ?, ?, id, topic_id, topic, difficulty, type, content, body, passage, passage_format, explanation FROM questions WHERE id = ?""").params(e.id(), i + 1, picked.get(i)).update();
        }
        files.picked(e.id());
        jdbc.sql("UPDATE exams SET snapshot_at = app_now() WHERE id = ?").param(e.id()).update();
    }

    private List<Candidate> candidates(String subject, String level, UUID tutor, List<String> topics) {
        String sql = """
                SELECT id, difficulty FROM questions WHERE status = 'APPROVED' AND deleted_at IS NULL AND type <> 'ESSAY' AND subject_code = :subject AND level_code = :level
                  AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)""" + (topics.isEmpty() ? "" : " AND topic_key(topic) IN (SELECT topic_key(t) FROM unnest(ARRAY[:topics]) t)");
        JdbcClient.StatementSpec spec = jdbc.sql(sql).param("subject", subject).param("level", level).param("tutor", tutor);
        if (!topics.isEmpty()) spec = spec.param("topics", topics);
        return spec.query(Candidate.class).list();
    }
}
