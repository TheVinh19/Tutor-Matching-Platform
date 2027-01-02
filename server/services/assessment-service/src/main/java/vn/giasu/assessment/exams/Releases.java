package vn.giasu.assessment.exams;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.common.web.ApiException;

/**
 * When a learner sees the score of an attempt, the right answers and the explanations. Each has one time, set here and nowhere else; everything that
 * shows something to a learner compares that time with now. Only closing by the tutor takes a time away.
 */
@Component
class Releases {
    /** answers: also what was right or wrong, points by topic, comments. explanations: never without answers. */
    record Seen(boolean score, boolean answers, boolean explanations) {
        static final Seen NOTHING = new Seen(false, false, false), ALL = new Seen(true, true, true);
    }

    private final JdbcClient jdbc;

    Releases(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The tutor of the exam and an admin see everything once the attempt is handed in. */
    static Seen seen(Exam e, AttemptSummary a, boolean learner) {
        if (a == null || !a.submitted()) return Seen.NOTHING;
        return learner ? new Seen(a.scoreOpen(), e.answersOpen(), e.answersOpen() && e.explanationsOpen()) : Seen.ALL;
    }

    /** Opens what is due and not open yet. The caller holds the lock on the exam. */
    void settle(UUID exam) {
        jdbc.sql("UPDATE attempts SET score_visible_at = app_now() WHERE exam_id = ? AND score IS NOT NULL AND score_visible_at IS NULL").param(exam).update();
        jdbc.sql("""
                UPDATE exams e SET answers_visible_at = coalesce(answers_visible_at, app_now()), explanations_visible_at = coalesce(explanations_visible_at, app_now()),
                    answers_opened_once_at = coalesce(answers_opened_once_at, app_now())
                WHERE id = ? AND answer_policy = 'AFTER_SUBMIT' AND EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id)
                  AND NOT EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id AND a.submitted_at IS NULL)""").param(exam).update();
    }

    /** The tutor opens or closes answers and explanations; the caller holds the lock on the exam. Opened before the learner handed in: they show right after that. */
    void answers(UUID exam, boolean open) {
        if (!open) {
            jdbc.sql("UPDATE exams SET answer_policy = 'WHEN_RELEASED', answers_visible_at = NULL, explanations_visible_at = NULL WHERE id = ?").param(exam).update();
            return;
        }
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM attempts WHERE exam_id = ? AND submitted_at IS NULL)").param(exam).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "ATTEMPT_OPEN", "Học sinh đang làm bài này. Chờ nộp xong rồi mở đáp án");
        }
        jdbc.sql("UPDATE exams SET answer_policy = 'AFTER_SUBMIT' WHERE id = ?").param(exam).update();
        settle(exam);
    }
}
