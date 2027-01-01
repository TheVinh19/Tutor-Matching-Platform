package vn.giasu.assessment.homework;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.Views.Submission;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Marking: taken, drafted, returned or sent back for corrections, and corrected with a reason. The learner sees nothing of a draft but that there is one. */
@Component
class Grades {
    enum Wanted { NEW, LATE, RESUBMITTED, GRADING, RETURNED }
    record Filter(UUID course, UUID learner, String subject, UUID homework, LocalDate from, LocalDate to, Integer attempt, Wanted state, int page) {}
    record QueueRow(UUID homeworkId, UUID planId, UUID learnerId, String subjectCode, String title, int no, OffsetDateTime submittedAt, boolean late, boolean correction, SubmissionState state,
                    OffsetDateTime returnedAt, BigDecimal score, BigDecimal maxPoints) {}
    record Queue(List<QueueRow> items, long total) {}

    static final int PAGE = 40;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Homeworks homeworks;
    private final Views views;
    private final Results results;
    private final Blobs blobs;

    Grades(JdbcClient jdbc, JsonMapper json, Homeworks homeworks, Views views, Results results, Blobs blobs) {
        this.jdbc = jdbc;
        this.json = json;
        this.homeworks = homeworks;
        this.views = views;
        this.results = results;
        this.blobs = blobs;
    }

    /** From every class. No state: everything that waits, the oldest first. */
    Queue queue(UUID tutor, Filter f) {
        StringBuilder where = new StringBuilder(" FROM submissions s JOIN homework h ON h.id = s.homework_id JOIN class_plans p ON p.plan_id = h.plan_id"
                + " WHERE h.tutor_id = :tutor AND h.status <> 'CANCELLED' AND h.answer_mode <> 'CONFIRM'");
        where.append(f.state() == null ? " AND s.state IN ('SUBMITTED', 'GRADING')" : switch (f.state()) {
            case NEW -> " AND s.state = 'SUBMITTED' AND s.no = 1 AND NOT s.late";
            case LATE -> " AND s.state IN ('SUBMITTED', 'GRADING') AND s.late";
            case RESUBMITTED -> " AND s.state = 'SUBMITTED' AND s.no > 1";
            case GRADING -> " AND s.state = 'GRADING'";
            case RETURNED -> " AND s.state IN ('RETURNED', 'REDO')";
        });
        Map<String, Object> params = new HashMap<>();
        params.put("tutor", tutor);
        add(where, params, " AND h.course_id = :course", "course", f.course());
        add(where, params, " AND h.learner_id = :learner", "learner", f.learner());
        add(where, params, " AND p.subject_code = :subject", "subject", f.subject());
        add(where, params, " AND h.id = :homework", "homework", f.homework());
        add(where, params, " AND s.no = :attempt", "attempt", f.attempt());
        add(where, params, " AND s.submitted_at >= :from", "from", f.from() == null ? null : f.from().atStartOfDay(AppTime.VN).toOffsetDateTime());
        add(where, params, " AND s.submitted_at < :to", "to", f.to() == null ? null : f.to().plusDays(1).atStartOfDay(AppTime.VN).toOffsetDateTime());
        long total = jdbc.sql("SELECT count(*)" + where).params(params).query(Long.class).single();
        params.put("limit", PAGE);
        params.put("skip", f.page() * PAGE);
        List<QueueRow> items = jdbc.sql("""
                SELECT h.id AS homework_id, h.plan_id, h.learner_id, p.subject_code, h.title, s.no, s.submitted_at, s.late, s.redo_id IS NOT NULL AS correction, s.state, s.returned_at, h.max_points,
                    (SELECT score FROM grade_versions WHERE submission_id = s.id ORDER BY no DESC LIMIT 1) AS score""" + where
                + " ORDER BY " + (f.state() == Wanted.RETURNED ? "s.returned_at DESC NULLS LAST" : "s.submitted_at") + ", s.id LIMIT :limit OFFSET :skip").params(params).query(QueueRow.class).list();
        return new Queue(items, total);
    }

    private static void add(StringBuilder where, Map<String, Object> params, String sql, String name, Object value) {
        if (value == null) return;
        where.append(sql);
        params.put(name, value);
    }

    /** From now on it cannot be handed in again until it is returned, sent back or let go. */
    @Transactional
    void take(UUID id, UUID tutor, int no) {
        Submission s = latest(running(id, tutor), no);
        if (s.state() == SubmissionState.GRADING) return;
        if (s.state() != SubmissionState.SUBMITTED) throw stale();
        state(s, "GRADING");
        homeworks.settle(id, false);
    }

    /** The marks written so far stay. */
    @Transactional
    void leave(UUID id, UUID tutor, int no) {
        Submission s = latest(running(id, tutor), no);
        if (s.state() == SubmissionState.SUBMITTED) return;
        if (s.state() != SubmissionState.GRADING) throw stale();
        state(s, "SUBMITTED");
        homeworks.settle(id, false);
    }

    /** revision: of the draft the page shows, 0 for none. */
    @Transactional
    void save(UUID id, UUID tutor, int no, int revision, Marks marks, List<FileRef> files) {
        Submission s = latest(running(id, tutor), no);
        if (s.state() != SubmissionState.GRADING) throw new ApiException(HttpStatus.CONFLICT, "NOT_TAKEN", "Hãy bấm Bắt đầu chấm trước");
        marks.requireFits(homeworks.content(id, s.versionNo()));
        requireRevision(s, revision);
        jdbc.sql("""
                INSERT INTO grade_drafts (submission_id, revision, marks, saved_at) VALUES (?, 1, ?::jsonb, ?)
                ON CONFLICT (submission_id) DO UPDATE SET revision = grade_drafts.revision + 1, marks = excluded.marks, saved_at = excluded.saved_at""")
                .params(s.id(), json.writeValueAsString(marks), Homeworks.moment()).update();
        blobs.use(tutor, Use.GRADE_DRAFT, s.id(), files);
    }

    /** Gives the draft to the learner as it is on the server. */
    @Transactional
    void giveBack(UUID id, UUID tutor, int no, int revision) {
        Homework h = running(id, tutor);
        Submission s = latest(h, no);
        if (s.state() != SubmissionState.GRADING) throw stale();
        requireRevision(s, revision);
        Marks marks = jdbc.sql("SELECT marks FROM grade_drafts WHERE submission_id = ?").param(s.id()).query((rs, n) -> json.readValue(rs.getString(1), Marks.class)).optional().orElse(Marks.NONE);
        BigDecimal score = marks.score(homeworks.content(id, s.versionNo()), s.autoMarks(), !blobs.list(Use.GRADE_DRAFT, s.id()).isEmpty());
        UUID result = results.publish(s.id(), tutor, score, marks, null);
        blobs.copy(Use.GRADE_DRAFT, s.id(), Use.GRADE, result);
        dropDraft(s);
        homeworks.notice(h.learnerId(), "HOMEWORK_RETURNED", "Gia sư đã trả bài", "Một bài tập của bạn đã được chấm. Xem kết quả và nhận xét trong Lumi.", id);
        homeworks.settle(id, false);
    }

    /** Corrects what was returned. resultNo: the result the page shows. Also of an earlier submission, which changes nothing about the one that counts. */
    @Transactional
    void regrade(UUID id, UUID tutor, int no, int resultNo, Marks marks, List<FileRef> files, String reason) {
        Homework h = homeworks.lock(id, tutor);
        if (h.status() == Status.CANCELLED) throw Homeworks.state("Bài đã hủy nên không sửa được kết quả");
        Submission s = views.submission(id, no);
        int now = jdbc.sql("SELECT coalesce(max(no), 0) FROM grade_versions WHERE submission_id = ?").param(s.id()).query(Integer.class).single();
        if (now == 0) throw new ApiException(HttpStatus.CONFLICT, "NOT_RETURNED", "Lần nộp này chưa được trả nên chưa có kết quả để sửa");
        if (now != resultNo) throw new ApiException(HttpStatus.CONFLICT, "RESULT_CHANGED", "Kết quả vừa được sửa ở nơi khác. Tải lại trang để xem bản mới nhất");
        BigDecimal score = marks.score(homeworks.content(id, s.versionNo()), s.autoMarks(), !files.isEmpty());
        UUID result = results.publish(s.id(), tutor, score, marks, reason.strip());
        blobs.use(tutor, Use.GRADE, result, files);
        homeworks.event(id, tutor, "RESULT_CORRECTED", Map.of("no", no));
        homeworks.notice(h.learnerId(), "HOMEWORK_RETURNED", "Kết quả bài tập đã được sửa", "Gia sư vừa sửa kết quả một bài tập của bạn. Xem lý do trong Lumi.", id);
    }

    /** One more try, whatever the tries, the deadline or the period say. */
    @Transactional
    void redo(UUID id, UUID tutor, int no, OffsetDateTime dueAt, List<UUID> questions, Map<UUID, String> notes, String comment) {
        Homework h = running(id, tutor);
        Homeworks.requireHidden(h);
        Submission s = latest(h, no);
        if (h.answerMode() == AnswerMode.CONFIRM || s.state() == SubmissionState.REDO || s.state() == SubmissionState.REPLACED) throw stale();
        HomeworkContent c = homeworks.content(id, s.versionNo());
        if (!c.questions().stream().map(HomeworkContent.Question::id).toList().containsAll(questions)) throw new ApiException(HttpStatus.BAD_REQUEST, "MARKS_INVALID", "Một câu được chọn không có trong đề");
        new Marks(null, null, notes, comment).requireFits(c);
        if (questions.isEmpty() && comment.isBlank() && notes.values().stream().allMatch(String::isBlank)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOTHING_ASKED", "Hãy chọn câu cần sửa hoặc viết điều cần sửa");
        }
        requireFuture(dueAt);
        OffsetDateTime now = Homeworks.moment();
        jdbc.sql("""
                INSERT INTO redo_requests (homework_id, submission_id, question_ids, notes, comment, due_at, set_at, created_at) VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                ON CONFLICT (submission_id) DO UPDATE SET question_ids = excluded.question_ids, notes = excluded.notes, comment = excluded.comment, due_at = excluded.due_at,
                    set_at = excluded.set_at, created_at = excluded.created_at, withdrawn_at = NULL""") // asked for before and withdrawn
                .params(id, s.id(), questions.toArray(UUID[]::new), json.writeValueAsString(notes), comment.strip(), dueAt, now, now).update();
        state(s, "REDO");
        homeworks.event(id, tutor, "REDO_ASKED", Map.of("no", no));
        homeworks.notice(h.learnerId(), "HOMEWORK_REDO", "Bài tập cần sửa", "Gia sư muốn bạn sửa và nộp lại một bài tập.", id);
        homeworks.settle(id, false);
    }

    @Transactional
    void moveRedo(UUID id, UUID tutor, int no, OffsetDateTime dueAt) {
        Homework h = running(id, tutor);
        Redo r = pending(h, no);
        requireFuture(dueAt);
        jdbc.sql("UPDATE redo_requests SET due_at = ?, set_at = ? WHERE id = ?").params(dueAt, Homeworks.moment(), r.id()).update();
        homeworks.notice(h.learnerId(), "HOMEWORK_REDO", "Hạn nộp bài sửa đã đổi", "Gia sư vừa đổi hạn nộp một bài cần sửa.", id);
        homeworks.settle(id, false);
    }

    @Transactional
    void withdrawRedo(UUID id, UUID tutor, int no) {
        Homework h = running(id, tutor);
        Redo r = pending(h, no);
        jdbc.sql("UPDATE redo_requests SET withdrawn_at = ? WHERE id = ?").params(Homeworks.moment(), r.id()).update();
        jdbc.sql("UPDATE submissions s SET state = CASE WHEN EXISTS (SELECT 1 FROM grade_versions WHERE submission_id = s.id) THEN 'RETURNED' ELSE 'GRADING' END WHERE homework_id = ? AND no = ?")
                .params(id, no).update();
        homeworks.event(id, tutor, "REDO_WITHDRAWN", Map.of("no", no));
        homeworks.notice(h.learnerId(), "HOMEWORK_CHANGED", "Không cần sửa bài nữa", "Gia sư đã rút yêu cầu sửa một bài tập của bạn.", id);
        homeworks.settle(id, false);
    }

    private Homework running(UUID id, UUID tutor) {
        Homework h = homeworks.lock(id, tutor);
        if (!h.running()) throw Homeworks.state(h.status() == Status.CANCELLED ? "Bài đã hủy" : "Bài đã lưu trữ");
        return h;
    }

    private Submission latest(Homework h, int no) {
        if (homeworks.tries(h.id()).latestNo() != no) throw new ApiException(HttpStatus.CONFLICT, "NEWER_SUBMISSION", "Học sinh vừa nộp lại. Hãy mở lần nộp mới nhất");
        return views.submission(h.id(), no);
    }

    private Redo pending(Homework h, int no) {
        Homeworks.requireHidden(h);
        Redo r = homeworks.tries(h.id()).redo();
        if (r == null || r.no() != no) throw new ApiException(HttpStatus.CONFLICT, "REDO_USED", "Học sinh đã nộp bài sửa, hoặc yêu cầu này đã được rút");
        return r;
    }

    private void requireRevision(Submission s, int revision) {
        int now = jdbc.sql("SELECT revision FROM grade_drafts WHERE submission_id = ?").param(s.id()).query(Integer.class).optional().orElse(0);
        if (now != revision) throw new ApiException(HttpStatus.CONFLICT, "GRADE_CHANGED", "Phần chấm vừa được sửa ở nơi khác. Tải lại trang để xem bản mới nhất");
    }

    private static void requireFuture(OffsetDateTime at) {
        if (at != null && !at.isAfter(Homeworks.moment())) throw new ApiException(HttpStatus.BAD_REQUEST, "DUE_IN_PAST", "Hạn nộp bài sửa phải ở tương lai");
    }

    private void state(Submission s, String state) { jdbc.sql("UPDATE submissions SET state = ? WHERE id = ?").params(state, s.id()).update(); }

    private void dropDraft(Submission s) {
        jdbc.sql("DELETE FROM grade_drafts WHERE submission_id = ?").param(s.id()).update();
        blobs.release(Use.GRADE_DRAFT, s.id());
    }

    private static ApiException stale() { return new ApiException(HttpStatus.CONFLICT, "SUBMISSION_STATE", "Trạng thái bài nộp vừa thay đổi. Tải lại trang để xem"); }
}
