package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * When a learner sees the score of an attempt, the right answers and the explanations. Each has one time, set here and nowhere else; everything that
 * shows something to a learner compares that time with now. Only closing by the tutor takes a time away.
 */
@Component
class Releases {
    /** AFTER_SUBMIT: the score with the attempt, the rest once the learner can take the exam no more. */
    enum Policy { AFTER_SUBMIT, AFTER_DUE, WHEN_RELEASED }
    enum Change { OPEN, CLOSED }
    /** answers: also what was right or wrong, points by topic, comments. explanations: never without answers. */
    record Seen(boolean score, boolean answers, boolean explanations) {
        static final Seen NOTHING = new Seen(false, false, false), ALL = new Seen(true, true, true);
    }
    /** What the policies open by now. score: of every attempt that has one. */
    record Opening(boolean score, boolean answers, boolean explanations) {}

    /** SQL: the exam e has something handed in and something closed that its policy opens when the due time has passed. */
    private static final String DUE = """
            FROM exams e WHERE e.due_at IS NOT NULL AND e.cancelled_at IS NULL AND EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id AND a.submitted_at IS NOT NULL) AND (
                e.answers_visible_at IS NULL AND e.answer_policy <> 'WHEN_RELEASED'
                OR e.explanations_visible_at IS NULL AND e.explanation_policy <> 'WHEN_RELEASED' AND e.answer_policy <> 'WHEN_RELEASED'
                OR e.score_policy <> 'WHEN_RELEASED' AND EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id AND a.score IS NOT NULL AND a.score_visible_at IS NULL))""";
    private static final int LATE_SECONDS = 60; // as in Exams.CUT_OFF

    private final JdbcClient jdbc;
    private final Exams exams;

    Releases(JdbcClient jdbc, Exams exams) {
        this.jdbc = jdbc;
        this.exams = exams;
    }

    /** The tutor of the exam and an admin see everything once the attempt is handed in. */
    static Seen seen(Exam e, AttemptSummary a, boolean learner) {
        if (a == null || !a.submitted()) return Seen.NOTHING;
        return learner ? new Seen(a.scoreOpen(), e.answersOpen(), e.answersOpen() && e.explanationsOpen()) : Seen.ALL;
    }

    static Opening opening(ExamRules e, List<AttemptSummary> attempts, OffsetDateTime now) {
        if (attempts.stream().noneMatch(AttemptSummary::submitted)) return new Opening(false, false, false);
        boolean due = e.dueAt() != null && !now.isBefore(e.dueAt().plusSeconds(LATE_SECONDS)), over = Retakes.of(e, attempts, now).kind() == Retakes.Kind.NONE;
        boolean answers = opens(e.answerPolicy(), over, due && over);
        return new Opening(opens(e.scorePolicy(), true, due), answers, answers && opens(e.explanationPolicy(), over, due && over));
    }

    private static boolean opens(String policy, boolean submitted, boolean due) {
        return switch (Policy.valueOf(policy)) { case AFTER_SUBMIT -> submitted; case AFTER_DUE -> due; case WHEN_RELEASED -> false; };
    }

    /** Which attempt counts now, and whatever is due and not open yet. The caller holds the lock on the exam. */
    void settle(UUID exam) {
        Exam e = exams.get(exam);
        List<AttemptSummary> attempts = exams.attempts(exam);
        jdbc.sql("UPDATE exams SET official_attempt_id = ? WHERE id = ?").params(Retakes.official(e.officialRule(), attempts).map(AttemptSummary::id).orElse(null), exam).update();
        Opening opening = opening(e.rules(), attempts, AppTime.now());
        if (opening.score()) {
            jdbc.sql("UPDATE attempts SET score_visible_at = app_now() WHERE exam_id = ? AND score IS NOT NULL AND score_visible_at IS NULL").param(exam).update();
        }
        if (opening.answers()) {
            jdbc.sql("""
                    UPDATE exams SET answers_visible_at = coalesce(answers_visible_at, app_now()), answers_opened_once_at = coalesce(answers_opened_once_at, app_now()),
                        explanations_visible_at = CASE WHEN ? THEN coalesce(explanations_visible_at, app_now()) ELSE explanations_visible_at END WHERE id = ?""").params(opening.explanations(), exam).update();
        }
    }

    /**
     * The tutor opens or closes something, whatever its policy was; the caller holds the lock on the exam. Opening the answers after an attempt ends the
     * exam: nobody takes it again having read them. Before the first attempt only the policy changes. Closing the answers closes the explanations too.
     */
    void change(UUID exam, Change score, Change answers, Change explanations) {
        if (score == Change.CLOSED) throw new ApiException(HttpStatus.BAD_REQUEST, "SCORE_STAYS_OPEN", "Điểm đã mở thì không đóng lại được");
        if (score == Change.OPEN) jdbc.sql("UPDATE exams SET score_policy = 'AFTER_SUBMIT' WHERE id = ?").param(exam).update();
        if (answers == Change.OPEN) {
            List<AttemptSummary> attempts = exams.attempts(exam);
            if (attempts.stream().anyMatch(a -> !a.submitted())) throw new ApiException(HttpStatus.CONFLICT, "ATTEMPT_OPEN", "Học sinh đang làm bài này. Chờ nộp xong rồi mở đáp án");
            jdbc.sql("UPDATE exams SET answer_policy = 'AFTER_SUBMIT', ended_at = CASE WHEN ? THEN coalesce(ended_at, app_now()) ELSE ended_at END WHERE id = ?").params(!attempts.isEmpty(), exam).update();
        }
        if (answers == Change.CLOSED) {
            jdbc.sql("UPDATE exams SET answer_policy = 'WHEN_RELEASED', answers_visible_at = NULL, explanations_visible_at = NULL WHERE id = ?").param(exam).update();
        }
        if (explanations == Change.OPEN) jdbc.sql("UPDATE exams SET explanation_policy = 'AFTER_SUBMIT' WHERE id = ?").param(exam).update();
        if (explanations == Change.CLOSED) jdbc.sql("UPDATE exams SET explanation_policy = 'WHEN_RELEASED', explanations_visible_at = NULL WHERE id = ?").param(exam).update();
        settle(exam);
    }

    /** No attempt after this one, by the learner's or the tutor's choice. The caller holds the lock on the exam. */
    void end(UUID exam) {
        List<AttemptSummary> attempts = exams.attempts(exam);
        if (attempts.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NOT_STARTED", "Chưa có lượt thi nào để kết thúc");
        if (attempts.stream().anyMatch(a -> !a.submitted())) throw new ApiException(HttpStatus.CONFLICT, "ATTEMPT_OPEN", "Đang có lượt chưa nộp. Chờ nộp xong rồi kết thúc");
        jdbc.sql("UPDATE exams SET ended_at = coalesce(ended_at, app_now()) WHERE id = ?").param(exam).update();
        settle(exam);
    }

    /** Exams whose due time has just opened something. */
    List<UUID> due() { return jdbc.sql("SELECT e.id " + DUE + " AND e.due_at + make_interval(secs => 60) <= app_now() ORDER BY e.due_at").query(UUID.class).list(); }

    /** Never a time in the past, so moving the demo clock ends. */
    Optional<OffsetDateTime> nextDue() {
        return jdbc.sql("SELECT e.due_at + make_interval(secs => 60) " + DUE + " AND e.due_at + make_interval(secs => 60) > app_now() ORDER BY e.due_at LIMIT 1").query(OffsetDateTime.class).optional();
    }

    @Transactional
    void settleDue(UUID exam) {
        exams.lock(exam);
        settle(exam);
    }
}
