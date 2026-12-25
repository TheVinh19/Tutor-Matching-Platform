package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Exams given to learners, read together with the one attempt each may have. */
@Component
public class Exams {
    record Exam(UUID id, UUID planId, UUID tutorId, UUID learnerId, String kind, String subjectCode, String levelCode, String title,
                String topics, int questionCount, int durationMinutes, String instructions, boolean shuffleOptions, OffsetDateTime openAt,
                OffsetDateTime dueAt, String answerPolicy, OffsetDateTime answersReleasedAt, OffsetDateTime cancelledAt, String tutorComment,
                OffsetDateTime createdAt) {}
    record AttemptSummary(UUID id, OffsetDateTime startedAt, OffsetDateTime deadlineAt, OffsetDateTime submittedAt, boolean late,
                          Integer correctCount, int total, String submitKind, Double score) {
        boolean submitted() { return submittedAt != null; }
    }
    enum State { SCHEDULED, OPEN, IN_PROGRESS, SUBMITTED, MISSED, CANCELLED }
    record ExamView(Exam exam, AttemptSummary attempt, State state) {}
    record TopicScore(String topic, int correct, int total, double percent) {}
    /** One question of an attempt. answer and rightAnswer are original letters; the learner sees them through optionOrder. */
    record Row(int position, String optionOrder, String answer, int answerVersion, Boolean correct, String topic, String content,
               String optionA, String optionB, String optionC, String optionD, String rightAnswer, String explanation) {
        String text(char original) {
            return switch (original) { case 'A' -> optionA; case 'B' -> optionB; case 'C' -> optionC; default -> optionD; };
        }
        List<String> displayed() {
            return List.of(text(optionOrder.charAt(0)), text(optionOrder.charAt(1)), text(optionOrder.charAt(2)), text(optionOrder.charAt(3)));
        }
        String shown(String original) {
            return original == null ? null : String.valueOf(LETTERS.charAt(optionOrder.indexOf(original)));
        }
        String original(String shown) {
            return shown == null ? null : String.valueOf(optionOrder.charAt(LETTERS.indexOf(shown)));
        }
    }

    static final String LETTERS = "ABCD";
    private static final String EXAM = """
            SELECT id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, topics, question_count, duration_minutes, instructions,
                   shuffle_options, open_at, due_at, answer_policy, answers_released_at, cancelled_at, tutor_comment, created_at FROM exams""";
    private static final String ATTEMPT = """
            SELECT id, started_at, deadline_at, submitted_at, late, correct_count, total, submit_kind, score FROM attempts""";
    private static final String ROWS = """
            SELECT i.position, i.option_order, i.answer, i.answer_version, i.correct, q.topic, q.content, q.option_a, q.option_b, q.option_c,
                   q.option_d, q.correct AS right_answer, q.explanation
            FROM attempt_items i JOIN exam_questions q ON q.id = i.exam_question_id WHERE i.attempt_id = ? ORDER BY i.position""";

    private final JdbcClient jdbc;

    Exams(JdbcClient jdbc) { this.jdbc = jdbc; }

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

    Optional<AttemptSummary> attempt(UUID examId) { return jdbc.sql(ATTEMPT + " WHERE exam_id = ?").param(examId).query(AttemptSummary.class).optional(); }

    List<Row> rows(UUID attemptId) { return jdbc.sql(ROWS).param(attemptId).query(Row.class).list(); }

    ExamView view(Exam e) {
        AttemptSummary a = attempt(e.id()).orElse(null);
        return new ExamView(e, a, state(e, a));
    }

    static State state(Exam e, AttemptSummary a) {
        if (a != null) return a.submitted() ? State.SUBMITTED : State.IN_PROGRESS;
        if (e.cancelledAt() != null) return State.CANCELLED;
        OffsetDateTime now = AppTime.now();
        if (e.openAt() != null && now.isBefore(e.openAt())) return State.SCHEDULED;
        return e.dueAt() != null && !now.isBefore(e.dueAt()) ? State.MISSED : State.OPEN;
    }

    /**
     * The one rule for showing right answers, right/wrong marks and explanations. The tutor of the exam and an admin see them once the
     * learner has submitted; the learner too, unless the tutor keeps them closed.
     */
    static boolean answersVisible(Exam e, AttemptSummary a, boolean learner) {
        return a != null && a.submitted() && (!learner || !e.answerPolicy().equals("WHEN_RELEASED") || e.answersReleasedAt() != null);
    }

    static List<TopicScore> byTopic(List<Row> rows) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (Row r : rows) {
            int[] c = counts.computeIfAbsent(r.topic(), k -> new int[2]);
            if (Boolean.TRUE.equals(r.correct())) c[0]++;
            c[1]++;
        }
        return counts.entrySet().stream().map(t -> new TopicScore(t.getKey(), t.getValue()[0], t.getValue()[1],
                Scoring.percent(t.getValue()[0], t.getValue()[1]))).toList();
    }

    public static void requireWindow(OffsetDateTime openAt, OffsetDateTime dueAt) {
        if (dueAt != null && (!dueAt.isAfter(AppTime.now()) || (openAt != null && !dueAt.isAfter(openAt)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WINDOW", "Hạn nộp phải sau giờ mở và sau hiện tại");
        }
    }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy bài kiểm tra"); }
}
