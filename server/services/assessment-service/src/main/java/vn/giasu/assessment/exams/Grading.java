package vn.giasu.assessment.exams;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.exams.Exams.Marked;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Criterion;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.web.ApiException;

/**
 * What the tutor gives for the questions of an attempt. Until the attempt is handed back this is a draft nobody else sees; from then on a change of points needs
 * a reason, is kept and counts at once. Every method expects the caller to hold the lock on the exam.
 */
@Component
class Grading {
    /** version: the one the tutor had on the screen. criteria: points by criterion, only for an essay that has some. files empty (null): stay as they are. reason: only after the attempt was handed back. */
    record Grade(int version, double points, Map<String, Double> criteria, String comment, List<UUID> files, String reason) {}

    static final int MAX_FILES = 10;
    private static final Set<String> KINDS = Set.of("image/jpeg", "image/png", "application/pdf");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Exams exams;
    private final Attempts attempts;
    private final Releases releases;
    private final Blobs blobs;
    private final Outbox outbox;

    Grading(JdbcClient jdbc, JsonMapper json, Exams exams, Attempts attempts, Releases releases, Blobs blobs, Outbox outbox) {
        this.jdbc = jdbc;
        this.json = json;
        this.exams = exams;
        this.attempts = attempts;
        this.releases = releases;
        this.blobs = blobs;
        this.outbox = outbox;
    }

    /** Returns the new version. What is there already is no change, for example sent again because the reply was lost. */
    int grade(Exam e, UUID attempt, int position, Grade g) { return grade(e, attempt, position, g, null); }

    /** review: the request this answers, which then is the reason. */
    int grade(Exam e, UUID attempt, int position, Grade g, UUID review) {
        AttemptSummary a = submitted(e, attempt);
        Marked m = question(attempt, position);
        Row r = m.row();
        Map<String, Double> criteria = criteria(r, g);
        double max = r.essay() && !r.answered() ? 0 : ItemResult.limit(m.result().max());
        if (g.points() > max) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_POINTS", max == 0 ? "Bài để trống được 0 điểm" : "Điểm câu này từ 0 đến " + Scoring.text(max));
        String comment = g.comment() == null || g.comment().isBlank() ? null : g.comment().strip();
        List<UUID> files = blobs.list(Use.EXAM_MARKED, r.itemId()).stream().map(UsedFile::id).toList();
        boolean sameFiles = g.files() == null || g.files().equals(files);
        Double typed = r.essay() ? r.essayPoints() : r.overridePoints();
        if (sameFiles && typed != null && typed == g.points() && Objects.equals(comment, r.essayComment()) && Objects.equals(criteria, QuestionBody.criteria(r.criteria()))) return r.gradeVersion();
        if (r.gradeVersion() != g.version()) throw new ApiException(HttpStatus.CONFLICT, "GRADE_CHANGED", "Câu này vừa được chấm ở nơi khác. Tải lại để xem điểm đang lưu");

        Double before = m.result().earned() == null ? null : Scoring.score(m.result().earned());
        boolean changed = a.returnedAt() != null && before != null && before != g.points();
        if (changed && (g.reason() == null || g.reason().isBlank())) throw new ApiException(HttpStatus.BAD_REQUEST, "REASON_MISSING", "Bài đã trả. Ghi lý do đổi điểm");
        if (!sameFiles) {
            blobs.use(e.tutorId(), Use.EXAM_MARKED, r.itemId(), g.files().stream().map(f -> new FileRef(f, null)).toList());
            if (!blobs.list(Use.EXAM_MARKED, r.itemId()).stream().allMatch(f -> KINDS.contains(f.mime()))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE", "Bài đã chữa nhận ảnh JPG, PNG hoặc tệp PDF");
            }
        }
        // A question that marks itself keeps its own mark unless the tutor gives something else.
        Double points = r.essay() || typed != null || before == null || before != g.points() ? (Double) g.points() : null;
        jdbc.sql("UPDATE attempt_items SET " + (r.essay() ? "essay_points" : "override_points") + " = ?, essay_comment = ?, criteria = ?::jsonb, grade_version = grade_version + 1, graded_at = app_now() WHERE id = ?")
                .params(points, comment, criteria == null ? null : json.writeValueAsString(criteria), r.itemId()).update();
        if (changed) {
            jdbc.sql("INSERT INTO score_changes (attempt_id, position, actor_id, review_id, before, after, reason) VALUES (?, ?, ?, ?, ?, ?, ?)")
                    .params(attempt, position, e.tutorId(), review, before, g.points(), g.reason().strip()).update();
            attempts.settle(attempt);
            releases.settle(e.id());
            if (a.scoreOpen()) tell("EXAM_SCORE_CHANGED", e);
        }
        return r.gradeVersion() + 1;
    }

    /** The learner gets the score and everything the tutor wrote at once. Handing back again changes nothing. */
    void handBack(Exam e, UUID attempt) {
        if (submitted(e, attempt).returnedAt() != null) return;
        List<Integer> open = exams.marked(attempt).stream().filter(m -> m.result().earned() == null).map(m -> m.row().position()).toList();
        if (!open.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_GRADED", "Còn câu chưa chấm: " + open.stream().map(String::valueOf).collect(Collectors.joining(", ")), Map.of("positions", open));
        }
        jdbc.sql("UPDATE attempts SET returned_at = app_now() WHERE id = ?").param(attempt).update();
        attempts.settle(attempt);
        releases.settle(e.id());
        tell("EXAM_GRADED", e);
    }

    void tell(String type, Exam e) {
        outbox.add("assessment.events", e.id().toString(), type, Map.of("examId", e.id(), "planId", e.planId(), "learnerId", e.learnerId(), "tutorId", e.tutorId(), "kind", e.kind(), "title", e.title()));
    }

    Marked question(UUID attempt, int position) {
        return exams.marked(attempt).stream().filter(m -> m.row().position() == position).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QUESTION_NOT_FOUND", "Không tìm thấy câu này"));
    }

    private AttemptSummary submitted(Exam e, UUID attempt) {
        AttemptSummary a = exams.attempt(e.id(), attempt);
        if (!a.submitted()) throw new ApiException(HttpStatus.CONFLICT, "NOT_SUBMITTED", "Học sinh chưa nộp bài");
        return a;
    }

    /** Checked against those of the question: each within its points, together the points given. */
    private static Map<String, Double> criteria(Row r, Grade g) {
        if (g.criteria() == null || g.criteria().isEmpty()) return null;
        Map<String, Double> max = r.body().rubric().stream().collect(Collectors.toMap(Criterion::id, Criterion::points, Double::sum));
        boolean fits = max.keySet().equals(g.criteria().keySet()) && g.criteria().entrySet().stream().allMatch(c -> c.getValue() != null && c.getValue() >= 0 && c.getValue() <= max.get(c.getKey()));
        if (!fits || Math.abs(g.criteria().values().stream().mapToDouble(Double::doubleValue).sum() - g.points()) > 0.001) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CRITERIA", "Điểm từng tiêu chí phải nằm trong mức của tiêu chí và cộng lại bằng điểm của câu");
        }
        return new HashMap<>(g.criteria());
    }
}
