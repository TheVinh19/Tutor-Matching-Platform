package vn.giasu.assessment.homework;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.HomeworkContent.Question;
import vn.giasu.common.web.ApiException;

/** The learner's draft, and handing it in. What is handed in is the draft the server has, never something sent along with the click. */
@Component
class Submissions {
    static final int MAX_TEXT = 20_000;

    /** revision 0: nothing saved yet. */
    record Draft(int revision, Map<UUID, String> answers, String text, List<UsedFile> files, OffsetDateTime savedAt) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Homeworks homeworks;
    private final Results results;
    private final Blobs blobs;

    Submissions(JdbcClient jdbc, JsonMapper json, Homeworks homeworks, Results results, Blobs blobs) {
        this.jdbc = jdbc;
        this.json = json;
        this.homeworks = homeworks;
        this.results = results;
        this.blobs = blobs;
    }

    Draft draft(UUID id, UUID learner) {
        homeworks.ofLearner(id, learner);
        return draft(id);
    }

    private Draft draft(UUID id) {
        return jdbc.sql("SELECT * FROM homework_drafts WHERE homework_id = ?").param(id).query((rs, n) -> new Draft(rs.getInt("revision"),
                json.readValue(rs.getString("answers"), new TypeReference<Map<UUID, String>>() {}), rs.getString("text"), blobs.list(Use.DRAFT, id), rs.getObject("saved_at", OffsetDateTime.class)))
                .optional().orElse(new Draft(0, Map.of(), "", List.of(), null));
    }

    /** Also past the deadline: whether it can be handed in is asked when it is. */
    @Transactional
    Draft save(UUID id, UUID learner, int revision, Map<UUID, String> answers, String text, List<FileRef> files) {
        Homework h = homeworks.lockOfLearner(id, learner);
        if (!h.running() || h.solutionReleasedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "NOT_ACCEPTING", "Bài này không còn nhận bài làm");
        if (homeworks.tries(id).latest() == SubmissionState.GRADING) throw grading();
        if (text.length() + answers.values().stream().mapToInt(String::length).sum() > MAX_TEXT) throw new ApiException(HttpStatus.BAD_REQUEST, "TEXT_TOO_LONG", "Bài làm có tối đa 20.000 ký tự. Phần dài hơn hãy gửi bằng tệp");
        Draft now = draft(id);
        // Files from before the tutor changed how it is handed in stay until the learner takes them out.
        if (!takesFiles(h) && !now.files().stream().map(UsedFile::id).toList().containsAll(files.stream().map(FileRef::fileId).toList())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_FILES", "Bài này không nhận tệp đính kèm");
        }
        if (now.revision() != revision) {
            if (same(now, answers, text, files)) return now; // the answer to the first try got lost
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_CHANGED", "Bài làm vừa được sửa ở nơi khác", now);
        }
        jdbc.sql("""
                INSERT INTO homework_drafts (homework_id, revision, answers, text, saved_at) VALUES (?, 1, ?::jsonb, ?, ?)
                ON CONFLICT (homework_id) DO UPDATE SET revision = homework_drafts.revision + 1, answers = excluded.answers, text = excluded.text, saved_at = excluded.saved_at""")
                .params(id, json.writeValueAsString(answers), text, Homeworks.moment()).update();
        blobs.use(learner, Use.DRAFT, id, files);
        return draft(id);
    }

    private static boolean takesFiles(Homework h) { return h.answerMode() == AnswerMode.FILE || h.answerMode() == AnswerMode.BOTH; }

    private static boolean same(Draft d, Map<UUID, String> answers, String text, List<FileRef> files) {
        return d.answers().equals(answers) && d.text().equals(text) && d.files().stream().map(f -> new FileRef(f.id(), f.note())).toList()
                .equals(files.stream().map(f -> new FileRef(f.fileId(), f.note() == null ? "" : f.note().strip())).toList());
    }

    /** Returns the number of the submission. Refused: the draft stays as it is. */
    @Transactional
    int submit(UUID id, UUID learner, UUID clientId, int draftRevision, int version) {
        Homework seen = homeworks.ofLearner(id, learner);
        homeworks.askWhenLate(seen); // booking silent is no reason to refuse for good
        Homework h = homeworks.lockOfLearner(id, learner);
        Optional<Integer> before = jdbc.sql("SELECT no FROM submissions WHERE homework_id = ? AND client_id = ?").params(id, clientId).query(Integer.class).optional();
        if (before.isPresent()) return before.get();
        if (h.version() != version) throw new ApiException(HttpStatus.CONFLICT, "HOMEWORK_CHANGED", "Đề bài vừa thay đổi. Hãy đọc lại đề rồi nộp, phần bạn đã làm vẫn được giữ");
        Draft d = draft(id);
        if (d.revision() != draftRevision) throw new ApiException(HttpStatus.CONFLICT, "DRAFT_CHANGED", "Bài làm vừa được sửa ở nơi khác. Hãy xem lại rồi nộp", d);
        OffsetDateTime now = Homeworks.moment(); // after the wait for the row
        Tries t = homeworks.tries(id);
        SubmitRight right = SubmitRight.of(h, t, now);
        if (right == SubmitRight.NONE) throw refused(h, t, now);
        HomeworkContent c = homeworks.content(id, version);
        // The tutor changed how it is handed in: the page no longer asks for this part, so it does not go out unseen.
        boolean typed = c.mode() == AnswerMode.TEXT || c.mode() == AnswerMode.BOTH;
        if ((!takesFiles(h) && !d.files().isEmpty())
                || (!typed && (!d.text().isBlank() || c.questions().stream().anyMatch(q -> !q.choice() && !d.answers().getOrDefault(q.id(), "").isBlank())))) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_MISFIT", "Gia sư đã đổi cách nộp bài. Hãy bỏ phần bài này không còn nhận rồi nộp lại");
        }
        Map<UUID, String> answers = new LinkedHashMap<>(); // without those to questions that are gone
        for (Question q : c.questions()) {
            String a = d.answers().get(q.id());
            if (a != null && !a.isBlank() && (!q.choice() || q.offers(a))) answers.put(q.id(), a);
        }
        if (c.mode() != AnswerMode.CONFIRM && answers.isEmpty() && d.text().isBlank() && d.files().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NOTHING_DONE", "Bài làm đang trống");
        if (t.latest() == SubmissionState.SUBMITTED) jdbc.sql("UPDATE submissions SET state = 'REPLACED' WHERE homework_id = ? AND no = ?").params(id, t.latestNo()).update();
        Redo redo = right == SubmitRight.REDO ? t.redo() : null;
        boolean late = redo == null ? h.isLate(now) : redo.dueAt() != null && now.isAfter(redo.dueAt());
        AutoMarks auto = AutoMarks.of(c, answers);
        int no = t.latestNo() + 1;
        UUID submission = jdbc.sql("""
                INSERT INTO submissions (homework_id, no, client_id, version_no, answers, text, actor_id, submitted_at, late, state, auto_marks, redo_id)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, 'SUBMITTED', ?::jsonb, ?) RETURNING id""")
                .params(id, no, clientId, version, json.writeValueAsString(answers), d.text(), learner, now, late, auto == null ? null : json.writeValueAsString(auto), redo == null ? null : redo.id())
                .query(UUID.class).single();
        blobs.copy(Use.DRAFT, id, Use.SUBMISSION, submission);
        // Another tab that still shows the draft from before must look again.
        jdbc.sql("UPDATE homework_drafts SET revision = revision + 1 WHERE homework_id = ?").param(id).update();
        String how = late ? " (nộp muộn)" : "";
        if (c.mode() == AnswerMode.CONFIRM) {
            results.giveBack(submission);
            homeworks.notice(h.tutorId(), "HOMEWORK_SUBMITTED", "Học sinh đã hoàn thành một nhiệm vụ", "Học sinh vừa xác nhận hoàn thành một nhiệm vụ" + how + ".", id);
        } else {
            if (c.marksItself()) results.publish(submission, null, Marks.NONE.score(c, auto, false), Marks.NONE, null);
            homeworks.notice(h.tutorId(), "HOMEWORK_SUBMITTED", no > 1 ? "Có bài nộp lại" : "Có bài vừa nộp",
                    (no > 1 ? "Học sinh vừa nộp lại một bài tập" : "Học sinh vừa nộp một bài tập") + how + (c.marksItself() ? ". Hệ thống đã chấm xong." : "."), id);
        }
        homeworks.settle(id, false);
        return no;
    }

    private static ApiException refused(Homework h, Tries t, OffsetDateTime now) {
        if (t.latest() == SubmissionState.GRADING && t.redo() == null && h.running()) return grading();
        if (h.status() == Homework.Status.CANCELLED) return new ApiException(HttpStatus.CONFLICT, "HOMEWORK_CANCELLED", "Gia sư đã hủy bài này");
        if (h.solutionReleasedAt() != null) return new ApiException(HttpStatus.CONFLICT, "SOLUTION_OPEN", "Đáp án đã mở nên bài này không nhận bài nộp nữa");
        if (t.redo() != null) return new ApiException(HttpStatus.CONFLICT, "TOO_LATE", "Đã quá hạn nộp bài sửa. Phần bạn làm vẫn được giữ, hãy nhắn gia sư để xin gia hạn");
        if (h.status() != Homework.Status.OPEN) return new ApiException(HttpStatus.CONFLICT, "HOMEWORK_CLOSED", "Gia sư đã đóng nhận bài. Phần bạn làm vẫn được giữ");
        if (t.used() >= h.maxSubmissions()) return new ApiException(HttpStatus.CONFLICT, "NO_TRIES_LEFT", "Bạn đã dùng hết số lần nộp");
        return new ApiException(HttpStatus.CONFLICT, "TOO_LATE", "Đã quá hạn nộp. Phần bạn làm vẫn được giữ, hãy nhắn gia sư để xin gia hạn");
    }

    private static ApiException grading() { return new ApiException(HttpStatus.CONFLICT, "BEING_GRADED", "Gia sư đang chấm bài này nên tạm thời chưa nộp lại được"); }
}
