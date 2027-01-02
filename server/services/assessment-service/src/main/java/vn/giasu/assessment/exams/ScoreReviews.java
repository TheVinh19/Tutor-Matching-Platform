package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.exams.Grading.Grade;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** A learner asks once for another look at a question, within some days of seeing the score of that attempt; the tutor keeps the points or changes them. */
@Component
class ScoreReviews {
    enum Status { OPEN, KEPT, CHANGED }
    enum Decision { KEEP, CHANGE }
    record Review(UUID id, int position, String reason, Status status, String answer, OffsetDateTime createdAt, OffsetDateTime decidedAt) {}
    /** One change of points, for both sides. */
    record Changed(int position, double before, double after, String reason, OffsetDateTime createdAt) {}
    /** A row of the tutor's list. */
    record Asked(UUID id, UUID examId, String title, String kind, UUID planId, UUID learnerId, UUID attemptId, int attemptNo, int position, String reason, Status status, String answer,
                 OffsetDateTime createdAt, OffsetDateTime decidedAt) {}

    private static final String REVIEW = "SELECT id, position, reason, status, answer, created_at, decided_at FROM score_reviews";

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Grading grading;

    ScoreReviews(JdbcClient jdbc, Exams exams, Grading grading) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.grading = grading;
    }

    List<Review> of(UUID attempt) { return jdbc.sql(REVIEW + " WHERE attempt_id = ? ORDER BY position").param(attempt).query(Review.class).list(); }

    List<Changed> changes(UUID attempt) {
        return jdbc.sql("SELECT position, before, after, reason, created_at FROM score_changes WHERE attempt_id = ? ORDER BY created_at, id").param(attempt).query(Changed.class).list();
    }

    /** The last asked first; those that are open, the first asked first. */
    List<Asked> ofTutor(UUID tutor, Status status) {
        return jdbc.sql("""
                SELECT r.id, e.id AS exam_id, e.title, e.kind, e.plan_id, e.learner_id, a.id AS attempt_id, a.no AS attempt_no, r.position, r.reason, r.status, r.answer, r.created_at, r.decided_at
                FROM score_reviews r JOIN attempts a ON a.id = r.attempt_id JOIN exams e ON e.id = a.exam_id
                WHERE e.tutor_id = :tutor AND (CAST(:status AS text) IS NULL OR r.status = :status)
                ORDER BY CASE WHEN r.status = 'OPEN' THEN r.created_at END NULLS LAST, r.created_at DESC LIMIT 100""")
                .param("tutor", tutor).param("status", status == null ? null : status.name()).query(Asked.class).list();
    }

    /** The caller has checked that this attempt is the learner's. */
    @Transactional
    Review ask(UUID examId, UUID attemptId, int position, UUID learner, String reason) {
        Exam e = exams.lock(examId);
        AttemptSummary a = exams.attempt(examId, attemptId);
        if (!a.scoreOpen() || a.reviewUntil() == null) throw new ApiException(HttpStatus.CONFLICT, "SCORE_CLOSED", "Bài chưa có điểm để xem xét lại");
        if (!AppTime.now().isBefore(a.reviewUntil())) throw new ApiException(HttpStatus.CONFLICT, "REVIEW_OVER", "Đã quá 7 ngày kể từ khi có điểm của lượt này");
        grading.question(attemptId, position);
        int added = jdbc.sql("INSERT INTO score_reviews (attempt_id, position, learner_id, reason) VALUES (?, ?, ?, ?) ON CONFLICT (attempt_id, position) DO NOTHING")
                .params(attemptId, position, learner, reason.strip()).update();
        if (added == 0) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ASKED", "Câu này đã được yêu cầu xem xét rồi");
        grading.tell("EXAM_REVIEW_ASKED", e);
        return jdbc.sql(REVIEW + " WHERE attempt_id = ? AND position = ?").params(attemptId, position).query(Review.class).single();
    }

    /** version: of the points the tutor saw; 409 when they are others by now. answer: what the learner reads, and the reason of a change. Decided once: whoever comes second gets 409. */
    @Transactional
    Review decide(UUID id, UUID tutor, int version, Decision decision, Double points, Map<String, Double> criteria, String answer) {
        record Place(UUID examId, UUID attemptId, int position) {}
        Place at = jdbc.sql("SELECT a.exam_id, r.attempt_id, r.position FROM score_reviews r JOIN attempts a ON a.id = r.attempt_id WHERE r.id = ?").param(id).query(Place.class).optional()
                .orElseThrow(ScoreReviews::notFound);
        Exam e = exams.lock(at.examId());
        if (!tutor.equals(e.tutorId())) throw notFound();
        boolean change = decision == Decision.CHANGE;
        int decided = jdbc.sql("UPDATE score_reviews SET status = ?, answer = ?, decided_by = ?, decided_at = app_now() WHERE id = ? AND status = 'OPEN'")
                .params(change ? Status.CHANGED.name() : Status.KEPT.name(), answer.strip(), tutor, id).update();
        if (decided == 0) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "Yêu cầu này đã được trả lời");
        var marked = grading.question(at.attemptId(), at.position());
        Row r = marked.row();
        if (r.gradeVersion() != version) throw new ApiException(HttpStatus.CONFLICT, "GRADE_CHANGED", "Điểm câu này vừa được sửa ở nơi khác. Xem lại điểm mới rồi trả lời");
        if (change) {
            if (points == null) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_POINTS", "Nhập điểm mới");
            if (points == Scoring.score(marked.result().earned())) throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_POINTS", "Điểm mới bằng điểm cũ. Chọn giữ điểm, hoặc nhập điểm khác");
            grading.grade(e, at.attemptId(), at.position(), new Grade(version, points, criteria, r.essayComment(), null, answer), id);
        } else {
            grading.tell("EXAM_REVIEW_KEPT", e);
        }
        return jdbc.sql(REVIEW + " WHERE id = ?").param(id).query(Review.class).single();
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND", "Không tìm thấy yêu cầu này"); }
}
