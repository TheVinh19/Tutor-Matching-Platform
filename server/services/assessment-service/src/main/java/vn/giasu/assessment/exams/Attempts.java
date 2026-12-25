package vn.giasu.assessment.exams;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.assessment.questions.QuestionBank.Candidate;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * The learner's one attempt at an exam: started once, saved answer by answer, closed exactly once. Answers are taken until GRACE_SECONDS
 * after the deadline, because the last ones may still be on their way; from then on only what is saved counts, whoever closes the attempt.
 */
@Component
class Attempts {
    /**
     * version: the one the browser has of this answer; choice null clears it. answerId: made by the browser for every choice. sent, only looked at
     * in a submission: the ids of earlier choices that got no reply, so one of them may be here already.
     */
    record Answer(@NotNull @Min(1) Integer position, @Pattern(regexp = "[ABCD]") String choice, @Min(0) Integer version, @Size(max = 40) String answerId,
                  List<@NotNull String> sent) {}
    record Saved(int position, int version) {}
    /** Another device changed this answer: what the server has now. */
    record Conflict(int position, String choice, int version, String answerId) {}
    record SaveResult(List<Saved> saved, List<Conflict> conflicts) {}
    record ItemView(int position, String topic, String content, List<String> options, String chosen, int version, String answerId) {}
    /** now: business time of the server, because the clock of the learner's device may be wrong. */
    record AttemptView(UUID attemptId, UUID examId, OffsetDateTime deadlineAt, OffsetDateTime now, List<ItemView> items) {}
    private record Open(UUID id, UUID examId, OffsetDateTime submittedAt, boolean over) {}

    private static final int GRACE_SECONDS = 60;
    private static final String CUT_OFF = "deadline_at + make_interval(secs => " + GRACE_SECONDS + ")";
    private static final String OPEN = "SELECT id, exam_id, submitted_at, " + CUT_OFF + " <= app_now() AS over FROM attempts";

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Outbox outbox;

    Attempts(JdbcClient jdbc, Exams exams, Outbox outbox) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.outbox = outbox;
    }

    /** Starting twice, also from another device, goes on with the same attempt: same questions, same deadline, the answers saved so far. */
    @Transactional
    AttemptView start(UUID examId) {
        Exam e = exams.lock(examId);
        Optional<Open> existing = jdbc.sql(OPEN + " WHERE exam_id = ?").param(examId).query(Open.class).optional();
        if (existing.isPresent()) {
            requireOpen(existing.get());
            return view(e);
        }
        switch (Exams.state(e, null)) {
            case SCHEDULED -> throw new ApiException(HttpStatus.CONFLICT, "EXAM_NOT_OPEN", "Bài chưa tới giờ mở");
            case MISSED -> throw new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Đã quá hạn nộp bài này");
            case CANCELLED -> throw new ApiException(HttpStatus.CONFLICT, "EXAM_CLOSED", "Gia sư đã thu hồi bài này");
            default -> {}
        }
        if (jdbc.sql("SELECT snapshot_at IS NULL FROM exams WHERE id = ?").param(examId).query(Boolean.class).single()) copyPicked(e);
        List<UUID> questions = jdbc.sql("SELECT id FROM exam_questions WHERE exam_id = ? ORDER BY position").param(examId).query(UUID.class).list();
        UUID attemptId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO attempts (id, exam_id, learner_id, deadline_at, total)
                SELECT ?, id, learner_id, least(app_now() + make_interval(mins => duration_minutes), due_at), ? FROM exams WHERE id = ?""")
                .params(attemptId, questions.size(), examId).update();
        for (int i = 0; i < questions.size(); i++) {
            jdbc.sql("INSERT INTO attempt_items (attempt_id, position, exam_question_id, option_order) VALUES (?, ?, ?, ?)")
                    .params(attemptId, i + 1, questions.get(i), e.shuffleOptions() ? shuffledOrder(ThreadLocalRandom.current()) : Exams.LETTERS).update();
        }
        return view(e);
    }

    /** Two devices that answer different questions are both kept. On the same question the one with the older version gets a conflict. */
    @Transactional
    SaveResult save(UUID examId, List<Answer> answers) {
        Open a = lock(examId);
        requireOpen(a);
        return apply(a, answers, false);
    }

    /** Submitting again changes nothing. After the cut-off the answers sent along are ignored. */
    @Transactional
    void submit(UUID examId, List<Answer> answers) {
        Open a = lock(examId);
        if (a.submittedAt() == null && !a.over()) apply(a, answers, true);
        close(a);
    }

    /** Attempts past the cut-off, the oldest first. */
    List<UUID> overdue() {
        return jdbc.sql("SELECT exam_id FROM attempts WHERE submitted_at IS NULL AND " + CUT_OFF + " <= app_now() ORDER BY deadline_at").query(UUID.class).list();
    }

    Optional<OffsetDateTime> nextOverdue() {
        return jdbc.sql("SELECT " + CUT_OFF + " FROM attempts WHERE submitted_at IS NULL AND " + CUT_OFF + " > app_now() ORDER BY deadline_at LIMIT 1")
                .query(OffsetDateTime.class).optional();
    }

    @Transactional
    void closeOverdue(UUID examId) {
        Open a = lock(examId);
        if (a.over()) close(a);
    }

    /**
     * The one place that ends an attempt, for the learner and for the job. The caller holds the lock on the attempt, so whoever comes
     * second finds it closed: graded once, one event. An attempt closed late counts as submitted at its deadline.
     */
    private void close(Open a) {
        if (a.submittedAt() != null) return;
        jdbc.sql("UPDATE attempt_items i SET correct = coalesce(i.answer = q.correct, false) FROM exam_questions q WHERE q.id = i.exam_question_id AND i.attempt_id = ?")
                .param(a.id()).update();
        int correct = jdbc.sql("SELECT count(*) FROM attempt_items WHERE attempt_id = ? AND correct").param(a.id()).query(Integer.class).single();
        int total = jdbc.sql("SELECT total FROM attempts WHERE id = ?").param(a.id()).query(Integer.class).single();
        String kind = a.over() ? "AUTO" : "LEARNER";
        jdbc.sql("UPDATE attempts SET submitted_at = " + (a.over() ? "deadline_at" : "app_now()") + ", submit_kind = ?, correct_count = ?, score = ? WHERE id = ?")
                .params(kind, correct, Scoring.score(correct * Scoring.pointsPerChoice(total, 0)), a.id()).update();
        Exam e = exams.get(a.examId());
        outbox.add("assessment.events", e.id().toString(), "EXAM_SUBMITTED", Map.of("examId", e.id(), "planId", e.planId(), "learnerId", e.learnerId(),
                "tutorId", e.tutorId(), "kind", e.kind(), "title", e.title(), "correctCount", correct, "total", total, "submitKind", kind));
    }

    /**
     * A choice on the present version always makes a new one, also when it is the letter that is here already: an older request that is still on
     * its way then comes too late. last: nothing can be settled afterwards, so an answer here that the same browser sent gives way to its newer one.
     */
    private SaveResult apply(Open a, List<Answer> answers, boolean last) {
        Map<Integer, Row> rows = exams.rows(a.id()).stream().collect(Collectors.toMap(Row::position, Function.identity()));
        List<Saved> saved = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();
        for (Answer answer : answers) {
            Row row = rows.get(answer.position());
            if (row == null) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_POSITION", "Câu " + answer.position() + " không có trong bài");
            String original = row.original(answer.choice());
            boolean current = row.answerVersion() == (answer.version() == null ? 0 : answer.version());
            if (!current && Objects.equals(original, row.answer())) { // for example sent again because the reply was lost
                saved.add(new Saved(row.position(), row.answerVersion()));
            } else if (current || last && answer.sent() != null && answer.sent().contains(row.answerId())) {
                jdbc.sql("UPDATE attempt_items SET answer = ?, answer_version = answer_version + 1, answer_id = ? WHERE attempt_id = ? AND position = ?")
                        .params(original, answer.answerId(), a.id(), row.position()).update();
                saved.add(new Saved(row.position(), row.answerVersion() + 1));
            } else {
                conflicts.add(new Conflict(row.position(), row.shown(row.answer()), row.answerVersion(), row.answerId()));
            }
        }
        jdbc.sql("UPDATE attempts SET last_saved_at = app_now() WHERE id = ?").param(a.id()).update();
        return new SaveResult(saved, conflicts);
    }

    private Open lock(UUID examId) {
        return jdbc.sql(OPEN + " WHERE exam_id = ? FOR UPDATE").param(examId).query(Open.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_STARTED", "Chưa bắt đầu làm bài"));
    }

    private static void requireOpen(Open a) {
        if (a.submittedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_SUBMITTED", "Bài đã nộp");
        if (a.over()) throw new ApiException(HttpStatus.CONFLICT, "TIME_OVER", "Đã hết giờ làm bài");
    }

    private AttemptView view(Exam e) {
        AttemptSummary a = exams.attempt(e.id()).orElseThrow();
        List<ItemView> items = exams.rows(a.id()).stream()
                .map(r -> new ItemView(r.position(), r.topic(), r.content(), r.displayed(), r.shown(r.answer()), r.answerVersion(), r.answerId())).toList();
        return new AttemptView(a.id(), e.id(), a.deadlineAt(), AppTime.now(), items);
    }

    static String shuffledOrder(Random rnd) {
        List<Character> order = new ArrayList<>(List.of('A', 'B', 'C', 'D'));
        Collections.shuffle(order, rnd);
        StringBuilder sb = new StringBuilder();
        order.forEach(sb::append);
        return sb.toString();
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
                    INSERT INTO exam_questions (id, exam_id, position, source_question_id, topic_id, topic, difficulty, content,
                        option_a, option_b, option_c, option_d, correct, explanation)
                    SELECT gen_random_uuid(), ?, ?, id, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                        explanation FROM questions WHERE id = ?""").params(e.id(), i + 1, picked.get(i)).update();
        }
        jdbc.sql("UPDATE exams SET snapshot_at = app_now() WHERE id = ?").param(e.id()).update();
    }

    private List<Candidate> candidates(String subject, String level, UUID tutor, List<String> topics) {
        String sql = """
                SELECT id, difficulty FROM questions WHERE status = 'APPROVED' AND subject_code = :subject AND level_code = :level
                  AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)""" + (topics.isEmpty() ? "" : " AND topic_key(topic) IN (SELECT topic_key(t) FROM unnest(ARRAY[:topics]) t)");
        JdbcClient.StatementSpec spec = jdbc.sql(sql).param("subject", subject).param("level", level).param("tutor", tutor);
        if (!topics.isEmpty()) spec = spec.param("topics", topics);
        return spec.query(Candidate.class).list();
    }
}
