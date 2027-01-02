package vn.giasu.assessment.homework;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.classes.ClassListener;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.assessment.classes.Classes.Lesson;
import vn.giasu.assessment.classes.Classes.Period;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.homework.DueDates.Due;
import vn.giasu.assessment.homework.Homework.DueMode;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.SolutionPolicy;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.library.Library;
import vn.giasu.assessment.library.Library.Fields;
import vn.giasu.assessment.library.Library.Item;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Homework given to classes: writing it, its life, its deadline. Everything that changes one homework takes its row first (lock) and ends with
 * settle. Booking is never asked while a row is held: what needs fresh lessons asks before.
 */
@Component
public class Homeworks implements ClassListener {
    enum Start { DRAFT, NOW, AT }

    /** sessionId: the lesson it is due at; empty: the next one. */
    record Deadline(DueMode mode, OffsetDateTime at, UUID sessionId, LatePolicy late, OffsetDateTime lateUntil) {}
    record Settings(Deadline due, int maxSubmissions, boolean remind, SolutionPolicy solution) {}
    /** One class, with everything that may differ between classes. */
    record Target(UUID planId, UUID sessionId, String title, HomeworkContent content, Settings settings) {}
    record NewHomework(UUID batchId, UUID sourceItemId, Start start, OffsetDateTime openAt, List<Target> targets) {}
    /** code and message: why this class did not get it. */
    record Result(UUID planId, UUID homeworkId, String code, String message) {}

    private record Resolved(OffsetDateTime at, UUID sessionId, boolean waiting) {}
    /** from: when it was told, so no reminder before. kind: how the reminders of this deadline are named. */
    private record Waiting(OffsetDateTime at, OffsetDateTime from, String kind) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Classes classes;
    private final HomeworkRules rules;
    private final Library library;
    private final Blobs blobs;
    private final Outbox outbox;
    private final TransactionTemplate tx;

    Homeworks(JdbcClient jdbc, JsonMapper json, Classes classes, HomeworkRules rules, Library library, Blobs blobs, Outbox outbox, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.json = json;
        this.classes = classes;
        this.rules = rules;
        this.library = library;
        this.blobs = blobs;
        this.outbox = outbox;
        this.tx = tx;
    }

    static OffsetDateTime moment() { return AppTime.now().truncatedTo(ChronoUnit.MICROS); }

    // ---- Giving ----

    /** Each class on its own: one that refuses does not hold the others back. The same batch sent again only adds what is missing. */
    List<Result> create(UUID tutor, NewHomework n) {
        if (n.targets().stream().map(Target::planId).distinct().count() != n.targets().size()) throw bad("CLASS_TWICE", "Một lớp bị chọn hai lần");
        return n.targets().stream().map(t -> {
            try {
                return new Result(t.planId(), tx.execute(s -> create(tutor, n, t, null)), null, null);
            } catch (ApiException e) {
                return new Result(t.planId(), null, e.code(), e.getMessage());
            }
        }).toList();
    }

    /** Another homework in place of this one, which is cancelled. Both or neither. */
    @Transactional
    UUID replace(UUID id, UUID tutor, NewHomework n) {
        Homework old = ofTutor(id, tutor);
        Target t = n.targets().getFirst();
        if (!t.planId().equals(old.planId())) throw bad("OTHER_CLASS", "Bài thay thế phải giao cho cùng kỳ học");
        UUID made = create(tutor, n, t, id);
        old = lock(id, tutor);
        if (jdbc.sql("SELECT count(*) FROM homework WHERE replaces_id = ? AND id <> ?").params(id, made).query(Integer.class).single() > 0) throw state("Bài này đã được thay ở nơi khác. Tải lại trang để xem");
        if (old.status() == Status.CANCELLED) return made; // sent twice
        if (!old.running()) throw state("Chỉ thay được bài đang nhận hoặc đã đóng");
        cancel(old, tutor, "Gia sư đã thay một bài tập bằng bài mới. Bài cũ không cần nộp nữa.");
        return made;
    }

    /** Inside a transaction. */
    private UUID create(UUID tutor, NewHomework n, Target t, UUID replaces) {
        Optional<UUID> before = jdbc.sql("SELECT id FROM homework WHERE batch_id = ? AND plan_id = ? AND tutor_id = ?").params(n.batchId(), t.planId(), tutor).query(UUID.class).optional();
        if (before.isPresent()) return before.get();
        Period p = classes.fresh(t.planId(), tutor);
        if (!p.takesNewWork()) throw Classes.over();
        if (t.sessionId() != null) lesson(t.sessionId(), p.courseId());
        HomeworkContent c = rules.prepare(t.content(), tutor, p.subjectCode(), p.levelCode(), null);
        UUID source = n.sourceItemId() == null || !library.known(List.of(n.sourceItemId()), tutor).containsKey(n.sourceItemId()) ? null : n.sourceItemId();
        UUID id = UUID.randomUUID();
        int added = jdbc.sql("""
                INSERT INTO homework (id, batch_id, plan_id, course_id, session_id, tutor_id, learner_id, source_item_id, title, grading, max_points, answer_mode, max_submissions,
                    due_mode, remind, late_policy, solution_policy, status, replaces_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'NONE', true, 'REFUSE', 'MANUAL', 'DRAFT', ?) ON CONFLICT (batch_id, plan_id) DO NOTHING""")
                .params(id, n.batchId(), p.planId(), p.courseId(), t.sessionId(), tutor, p.learnerId(), source, t.title().strip(), c.grading().name(), c.maxPoints(), c.mode().name(), replaces).update();
        // The other tab was faster; the lock of the class made this one wait for it.
        if (added == 0) return jdbc.sql("SELECT id FROM homework WHERE batch_id = ? AND plan_id = ? AND tutor_id = ?").params(n.batchId(), t.planId(), tutor).query(UUID.class).single();
        UUID version = jdbc.sql("INSERT INTO homework_versions (homework_id, no, title, content) VALUES (?, 1, ?, ?::jsonb) RETURNING id")
                .params(id, t.title().strip(), json.writeValueAsString(c)).query(UUID.class).single();
        useFiles(tutor, version, c);
        event(id, tutor, "CREATED", Map.of());
        write(get(id), t.settings(), n.start() == Start.AT ? n.openAt() : null);
        if (n.start() != Start.DRAFT) start(get(id), tutor, n.start() == Start.AT ? n.openAt() : null);
        settle(id, true);
        return id;
    }

    /** Gives a draft now, or at a time. */
    @Transactional
    void open(UUID id, UUID tutor, OffsetDateTime at) {
        Period p = classes.fresh(ofTutor(id, tutor).planId(), tutor);
        Homework h = lock(id, tutor);
        if (h.status() != Status.DRAFT && h.status() != Status.SCHEDULED) throw state("Bài này đã được giao");
        if (!p.takesNewWork()) throw Classes.over();
        write(h, settings(h), at); // the next lesson may be another one by now
        start(get(id), tutor, at);
        settle(id, true);
    }

    private void start(Homework h, UUID actor, OffsetDateTime at) {
        if (at == null) {
            give(h, actor);
            return;
        }
        if (!at.isAfter(moment())) throw bad("OPEN_IN_PAST", "Giờ giao phải ở tương lai");
        jdbc.sql("UPDATE homework SET status = 'SCHEDULED', open_at = ? WHERE id = ?").params(at, h.id()).update();
        event(h.id(), actor, "SCHEDULED", Map.of("at", at));
    }

    private void give(Homework h, UUID actor) {
        OffsetDateTime now = moment();
        jdbc.sql("UPDATE homework SET status = 'OPEN', open_at = NULL, opened_at = ?, due_set_at = ? WHERE id = ?").params(now, now, h.id()).update();
        event(h.id(), actor, "OPENED", Map.of());
        notice(h.learnerId(), "HOMEWORK_ASSIGNED", "Bài tập mới", "Gia sư vừa giao một bài tập cho bạn.", h.id());
    }

    // ---- Changing ----

    /** While nothing was handed in. What somebody could read already stays as an older version. */
    @Transactional
    void edit(UUID id, UUID tutor, int version, String title, HomeworkContent content, Settings settings) {
        Homework seen = ofTutor(id, tutor);
        Period p = settings.due().mode() == DueMode.NEXT_SESSION ? classes.fresh(seen.planId(), tutor) : classes.ofTutor(seen.planId(), tutor);
        Homework h = lock(id, tutor);
        if (h.version() != version) throw new ApiException(HttpStatus.CONFLICT, "HOMEWORK_CHANGED", "Bài vừa được sửa ở nơi khác. Tải lại trang để xem bản mới nhất");
        if (h.status() != Status.DRAFT && h.status() != Status.SCHEDULED && h.status() != Status.OPEN) throw state("Bài đã đóng nên không sửa được đề");
        if (tries(id).latest() != null) throw new ApiException(HttpStatus.CONFLICT, "HAS_SUBMISSIONS", "Đã có bài nộp nên không sửa được đề. Bạn có thể đính chính, gia hạn hoặc giao bài thay thế");
        requireHidden(h);
        HomeworkContent before = content(id, h.version());
        HomeworkContent c = rules.prepare(content, tutor, p.subjectCode(), p.levelCode(), before);
        boolean changed = !json.valueToTree(c).equals(json.valueToTree(before)) || !title.strip().equals(h.title());
        if (changed) {
            UUID row = h.openedAt() == null
                    ? jdbc.sql("UPDATE homework_versions SET no = no + 1, title = ?, content = ?::jsonb WHERE homework_id = ? RETURNING id").params(title.strip(), json.writeValueAsString(c), id)
                            .query(UUID.class).single()
                    : addVersion(h, title.strip(), c, "");
            useFiles(tutor, row, c);
            jdbc.sql("UPDATE homework SET title = ?, version = version + 1, grading = ?, max_points = ?, answer_mode = ? WHERE id = ?")
                    .params(title.strip(), c.grading().name(), c.maxPoints(), c.mode().name(), id).update();
            event(id, tutor, "CHANGED", Map.of("version", h.version() + 1));
        }
        write(get(id), settings, h.openAt());
        Homework after = get(id);
        boolean moved = !Objects.equals(h.dueAt(), after.dueAt());
        if (h.status() == Status.OPEN && (changed || moved)) {
            notice(h.learnerId(), "HOMEWORK_CHANGED", "Bài tập đã thay đổi", changed ? "Gia sư vừa sửa một bài tập của bạn. Phần bạn đang làm vẫn được giữ." : "Gia sư vừa đổi hạn một bài tập của bạn.", id);
        }
        settle(id, true);
    }

    /** A word about the homework that does not change it. A version of its own, so nobody hands in without having seen it. */
    @Transactional
    void correct(UUID id, UUID tutor, String note) {
        Homework h = running(id, tutor);
        UUID from = versionId(id, h.version());
        UUID row = addVersion(h, h.title(), content(id, h.version()), note.strip());
        for (Use use : List.of(Use.HOMEWORK_QUESTION, Use.HOMEWORK_REFERENCE, Use.HOMEWORK_SOLUTION)) blobs.copy(use, from, use, row);
        jdbc.sql("UPDATE homework SET version = version + 1 WHERE id = ?").param(id).update();
        event(id, tutor, "CORRECTED", Map.of("note", note.strip()));
        notice(h.learnerId(), "HOMEWORK_CHANGED", "Bài tập có đính chính", "Gia sư vừa đính chính một bài tập của bạn.", id);
    }

    /** Another deadline, also after it was closed or the period ended. */
    @Transactional
    void extend(UUID id, UUID tutor, Deadline due) {
        if (due.mode() == DueMode.NEXT_SESSION) classes.fresh(ofTutor(id, tutor).planId(), tutor);
        Homework h = running(id, tutor);
        requireHidden(h);
        moveDue(h, tutor, due);
        settle(id, true);
    }

    private void moveDue(Homework h, UUID actor, Deadline due) {
        Settings s = settings(h);
        write(h, new Settings(due, s.maxSubmissions(), s.remind(), s.solution()), null);
        Homework after = get(h.id());
        if (Objects.equals(h.dueAt(), after.dueAt()) && h.dueWaiting() == after.dueWaiting()) return;
        event(h.id(), actor, "DUE_CHANGED", dates(h.dueAt(), after.dueAt()));
        notice(h.learnerId(), "HOMEWORK_CHANGED", "Hạn nộp đã đổi", "Gia sư vừa đổi hạn một bài tập của bạn.", h.id());
    }

    @Transactional
    void close(UUID id, UUID tutor) {
        Homework h = lock(id, tutor);
        if (h.status() == Status.CLOSED) return;
        if (h.status() != Status.OPEN) throw state("Chỉ đóng được bài đang nhận");
        closed(id, tutor);
    }

    /** What still takes work in a class that has been over for a year. Part of the caller's transaction. */
    public void closeCourse(UUID course) {
        for (UUID id : jdbc.sql("SELECT id FROM homework WHERE course_id = ? AND status = 'OPEN' ORDER BY id FOR UPDATE").param(course).query(UUID.class).list()) closed(id, null);
    }

    /** actor: empty when it closes by itself. */
    private void closed(UUID id, UUID actor) {
        jdbc.sql("UPDATE homework SET status = 'CLOSED', closed_at = ? WHERE id = ?").params(moment(), id).update();
        event(id, actor, "CLOSED", Map.of());
        settle(id, false);
    }

    /** due: may come with another deadline, as the old one is often over. */
    @Transactional
    void reopen(UUID id, UUID tutor, Deadline due) {
        if (due != null && due.mode() == DueMode.NEXT_SESSION) classes.fresh(ofTutor(id, tutor).planId(), tutor);
        Homework h = lock(id, tutor);
        if (h.status() != Status.CLOSED) throw state("Chỉ mở lại được bài đã đóng");
        requireHidden(h);
        jdbc.sql("UPDATE homework SET status = 'OPEN', closed_at = NULL WHERE id = ?").param(id).update();
        event(id, tutor, "REOPENED", Map.of());
        if (due != null) moveDue(get(id), tutor, due);
        else notice(h.learnerId(), "HOMEWORK_CHANGED", "Bài tập nhận bài trở lại", "Gia sư vừa mở lại một bài tập của bạn.", id);
        settle(id, false);
    }

    /** What was handed in and returned stays. What nobody has seen yet simply goes. */
    @Transactional
    void cancel(UUID id, UUID tutor) {
        Homework h = lock(id, tutor);
        if (h.status() == Status.CANCELLED) return;
        if (h.openedAt() == null) {
            release(versionId(id, h.version()));
            jdbc.sql("DELETE FROM homework WHERE id = ?").param(id).update();
            return;
        }
        if (!h.running()) throw state("Bài đã lưu trữ nên không hủy được");
        cancel(h, tutor, "Gia sư đã hủy một bài tập. Bạn không cần nộp bài này nữa.");
    }

    private void cancel(Homework h, UUID actor, String words) {
        jdbc.sql("UPDATE homework SET status = 'CANCELLED', cancelled_at = ?, next_at = NULL WHERE id = ?").params(moment(), h.id()).update();
        event(h.id(), actor, "CANCELLED", Map.of());
        notice(h.learnerId(), "HOMEWORK_CANCELLED", "Bài tập đã hủy", words, h.id());
    }

    @Transactional
    void archive(UUID id, UUID tutor) {
        Homework h = lock(id, tutor);
        if (h.status() == Status.ARCHIVED) return;
        if (h.status() != Status.CLOSED) throw state("Hãy đóng nhận bài trước khi lưu trữ");
        Tries t = tries(id);
        if (t.redo() != null || t.latest() == SubmissionState.SUBMITTED || t.latest() == SubmissionState.GRADING) {
            throw new ApiException(HttpStatus.CONFLICT, "STILL_TO_GRADE", "Bài còn phần chờ chấm hoặc chờ sửa nên chưa lưu trữ được");
        }
        jdbc.sql("UPDATE homework SET status = 'ARCHIVED', next_at = NULL WHERE id = ?").param(id).update();
        event(id, tutor, "ARCHIVED", Map.of());
    }

    /** The tutor shows the solution, whatever was planned. */
    @Transactional
    void release(UUID id, UUID tutor) {
        Homework seen = ofTutor(id, tutor);
        if (seen.status() == Status.OPEN) askWhenLate(seen);
        Homework h = running(id, tutor);
        if (h.solutionReleasedAt() != null) return;
        if (!Solutions.over(h, tries(id), moment())) {
            throw new ApiException(HttpStatus.CONFLICT, "STILL_OPEN", "Học sinh còn nộp được hoặc bài đang chấm, nên chưa mở đáp án được. Hãy đóng nhận bài hoặc chấm xong trước");
        }
        showSolution(h, tutor);
        settle(id, false);
    }

    @Transactional
    Item asTemplate(UUID id, UUID tutor, UUID item, String title) {
        Homework h = ofTutor(id, tutor);
        Period p = classes.period(h.planId()).orElseThrow();
        return library.create(tutor, item, "HOMEWORK", null, new Fields(title, null, null, p.subjectCode(), p.levelCode(), null, null, false), true, null, null,
                json.valueToTree(content(id, h.version())));
    }

    /** Writes the settings and works out the deadline. openAt: when it will be given, empty for now. */
    private void write(Homework h, Settings s, OffsetDateTime openAt) {
        Deadline d = s.due();
        if (s.solution() == SolutionPolicy.AFTER_DUE && d.mode() == DueMode.NONE) throw bad("SOLUTION_NEEDS_DUE", "Bài mở đáp án sau hạn nên cần có hạn nộp");
        boolean late = d.mode() != DueMode.NONE && d.late() == LatePolicy.ACCEPT;
        OffsetDateTime until = late ? d.lateUntil() : null;
        Resolved r = resolve(h, d, openAt);
        if (until != null && r.at() != null && !until.isAfter(r.at()) && !until.isEqual(h.lateUntil() == null ? OffsetDateTime.MIN : h.lateUntil())) {
            throw bad("LATE_BEFORE_DUE", "Hạn nộp muộn phải sau hạn nộp");
        }
        boolean same = h.dueMode() == d.mode() && Objects.equals(h.dueAt(), r.at()) && h.dueSetAt() != null;
        jdbc.sql("""
                UPDATE homework SET due_mode = ?, due_session_id = ?, due_waiting = ?, due_at = ?, due_set_at = ?, max_submissions = ?, remind = ?, late_policy = ?, late_until = ?,
                    solution_policy = ? WHERE id = ?""")
                .params(d.mode().name(), r.sessionId(), r.waiting(), r.at(), same ? h.dueSetAt() : moment(), h.answerMode() == AnswerMode.CONFIRM ? 1 : s.maxSubmissions(), s.remind(),
                        late ? "ACCEPT" : "REFUSE", until, s.solution().name(), h.id()).update();
    }

    private Resolved resolve(Homework h, Deadline d, OffsetDateTime openAt) {
        OffsetDateTime from = openAt == null ? moment() : openAt;
        // What is not touched may be over already.
        boolean kept = h.dueMode() == d.mode() && h.openedAt() != null;
        return switch (d.mode()) {
            case NONE -> new Resolved(null, null, false);
            case FIXED -> {
                if (d.at() == null) throw bad("DUE_MISSING", "Hãy chọn hạn nộp");
                if (!d.at().isAfter(from) && !(kept && d.at().isEqual(h.dueAt()))) throw bad("DUE_IN_PAST", "Hạn nộp phải sau lúc giao bài");
                yield new Resolved(d.at().truncatedTo(ChronoUnit.MICROS), null, false);
            }
            case NEXT_SESSION -> {
                if (kept && h.dueSessionId() != null && (d.sessionId() == null || d.sessionId().equals(h.dueSessionId()))) yield new Resolved(h.dueAt(), h.dueSessionId(), h.dueWaiting());
                Lesson l = d.sessionId() == null ? next(h, from) : lesson(d.sessionId(), h.courseId());
                if (l.phase() != SessionPhase.AHEAD || !l.startAt().isAfter(from)) throw bad("LESSON_NOT_AHEAD", "Buổi làm hạn nộp phải ở sau lúc giao bài");
                yield new Resolved(l.startAt(), l.sessionId(), false);
            }
        };
    }

    /** The first lesson after the one the homework belongs to, or after it is given. */
    private Lesson next(Homework h, OffsetDateTime from) {
        OffsetDateTime own = h.sessionId() == null ? from : classes.lesson(h.sessionId()).map(Lesson::startAt).orElse(from);
        OffsetDateTime after = own.isAfter(from) ? own : from;
        return classes.lessons(h.courseId()).stream().filter(l -> l.phase() == SessionPhase.AHEAD && l.startAt().isAfter(after)).findFirst()
                .orElseThrow(() -> bad("NO_NEXT_SESSION", "Lớp không còn buổi nào sau lúc giao bài. Hãy chọn ngày hạn nộp"));
    }

    // ---- By itself ----

    /** The deadline follows its lesson. Called with the class locked and just read from booking. */
    @Override
    public void classChanged(UUID planId) {
        for (UUID id : jdbc.sql("""
                SELECT id FROM homework WHERE due_mode = 'NEXT_SESSION' AND due_session_id IN (SELECT session_id FROM class_sessions WHERE plan_id = ?)
                  AND status IN ('SCHEDULED', 'OPEN', 'CLOSED') AND solution_released_at IS NULL ORDER BY id FOR UPDATE""").param(planId).query(UUID.class).list()) follow(get(id));
    }

    /** Late only as far as we know: the lesson may have moved. Before the row is held. */
    void askWhenLate(Homework seen) {
        if (seen.dueMode() == DueMode.NEXT_SESSION && seen.isLate(moment())) classes.refresh(classes.lesson(seen.dueSessionId()).orElseThrow().planId());
    }

    private void follow(Homework h) {
        Lesson l = classes.lesson(h.dueSessionId()).orElseThrow();
        Due due = DueDates.next(h.dueAt(), h.dueWaiting(), l.startAt(), l.phase(), moment());
        if (due.at().isEqual(h.dueAt()) && due.waiting() == h.dueWaiting() && !due.fixed()) return;
        jdbc.sql("UPDATE homework SET due_at = ?, due_waiting = ?, due_mode = ?, due_set_at = CASE WHEN due_at = ? THEN due_set_at ELSE ? END WHERE id = ?")
                .params(due.at(), due.waiting(), due.fixed() ? "FIXED" : "NEXT_SESSION", due.at(), moment(), h.id()).update();
        event(h.id(), null, "DUE_CHANGED", due.waiting() ? Map.of("waiting", true) : dates(h.dueAt(), due.at()));
        if (h.status() == Status.OPEN) {
            notice(h.learnerId(), "HOMEWORK_CHANGED", "Hạn nộp đã đổi", due.waiting() ? "Buổi học làm hạn nộp đang chờ xếp lại, nên bài tập tạm chưa có hạn." : "Lịch học đổi nên hạn một bài tập của bạn đổi theo.", h.id());
        }
        if (due.fixed()) notice(h.tutorId(), "HOMEWORK_NEEDS_TUTOR", "Xem lại hạn một bài tập", "Buổi học làm hạn nộp đã hủy. Bài vẫn nhận bài thêm 24 giờ, bạn có thể gia hạn hoặc hủy bài.", h.id());
        settle(h.id(), true);
    }

    List<UUID> due() { return jdbc.sql("SELECT id FROM homework WHERE next_at <= app_now() ORDER BY next_at").query(UUID.class).list(); }

    Optional<OffsetDateTime> nextDue() { return jdbc.sql("SELECT next_at FROM homework WHERE next_at > app_now() ORDER BY next_at LIMIT 1").query(OffsetDateTime.class).optional(); }

    /** Booking is asked first, for what depends on the class: the event about a change may still be on its way. */
    @Transactional
    void tick(UUID id) {
        Homework seen = get(id);
        Set<UUID> plans = new TreeSet<>();
        if (seen.status() == Status.SCHEDULED) plans.add(seen.planId());
        if (seen.dueMode() == DueMode.NEXT_SESSION && seen.dueSessionId() != null) plans.add(classes.lesson(seen.dueSessionId()).orElseThrow().planId());
        plans.forEach(classes::refresh);
        Homework h = lock(id);
        if (h == null) return;
        if (h.status() == Status.SCHEDULED && !h.openAt().isAfter(moment())) openDue(h);
        settle(id, true);
    }

    private void openDue(Homework h) {
        String why = !classes.period(h.planId()).orElseThrow().takesNewWork() ? "Kỳ học không còn nhận bài mới nên bài hẹn giờ chưa được giao."
                : h.dueAt() != null && !h.dueWaiting() && !h.dueAt().isAfter(moment()) ? "Hạn nộp đã qua nên bài hẹn giờ chưa được giao." : null;
        if (why == null) {
            give(h, null);
            return;
        }
        jdbc.sql("UPDATE homework SET status = 'DRAFT', open_at = NULL WHERE id = ?").param(h.id()).update();
        event(h.id(), null, "NOT_OPENED", Map.of());
        notice(h.tutorId(), "HOMEWORK_NEEDS_TUTOR", "Một bài hẹn giờ chưa được giao", why, h.id());
    }

    /**
     * After every change, with the row held: shows the solution when its time has come, sends the reminder that is due, and notes when to look again.
     * fresh: the lessons were just read. Otherwise what depends on the time of a lesson is left to the job, which reads them first.
     */
    void settle(UUID id, boolean fresh) {
        Homework h = get(id);
        Tries t = tries(id);
        OffsetDateTime now = moment();
        boolean sure = fresh || h.dueMode() != DueMode.NEXT_SESSION;
        if (h.solutionReleasedAt() == null && Solutions.open(sure ? h : h.undated(), t, now)) {
            showSolution(h, null);
            h = get(id);
        }
        Waiting target = target(h, t);
        if (sure && target != null) remind(h, target, now);
        List<OffsetDateTime> marks = new ArrayList<>();
        if (h.status() == Status.SCHEDULED) marks.add(h.openAt());
        if (target != null) {
            for (Duration before : List.of(Duration.ofHours(24), Duration.ofHours(2))) if (target.at().minus(before).isAfter(target.from())) marks.add(target.at().minus(before));
            marks.add(target.at().plusSeconds(1));
        }
        if (h.running() && h.solutionReleasedAt() == null && h.solutionPolicy() != SolutionPolicy.MANUAL) {
            if (h.end() != null) marks.add(h.end().plusSeconds(1));
            else if (h.dueAt() != null && !h.dueWaiting()) marks.add(h.dueAt().plusSeconds(1)); // closed before it, with no end for late work
            if (t.redo() != null && t.redo().dueAt() != null) marks.add(t.redo().dueAt().plusSeconds(1));
        }
        boolean scheduled = h.status() == Status.SCHEDULED;
        OffsetDateTime next = marks.stream().filter(m -> !sure || scheduled || m.isAfter(now)).min(OffsetDateTime::compareTo).orElse(null);
        jdbc.sql("UPDATE homework SET next_at = ? WHERE id = ?").params(next, id).update();
    }

    /** What the learner still has to hand in, and until when. */
    private static Waiting target(Homework h, Tries t) {
        if (!h.running() || h.solutionReleasedAt() != null) return null;
        Redo r = t.redo();
        if (r != null) return r.dueAt() == null ? null : new Waiting(r.dueAt(), r.setAt(), "REDO_");
        if (h.status() != Status.OPEN || t.latest() != null || h.dueAt() == null || h.dueWaiting()) return null;
        return new Waiting(h.dueAt(), h.dueSetAt().isAfter(h.openedAt()) ? h.dueSetAt() : h.openedAt(), "");
    }

    /** Only the last one of those that are over: after a pause there is no sense in all three. */
    private void remind(Homework h, Waiting t, OffsetDateTime now) {
        String kind = null;
        if (now.isAfter(t.at())) kind = "OVERDUE";
        else for (int hours : new int[] {2, 24}) {
            OffsetDateTime mark = t.at().minusHours(hours);
            if (kind == null && !now.isBefore(mark) && mark.isAfter(t.from())) kind = "HOURS_" + hours;
        }
        if (kind == null || jdbc.sql("INSERT INTO homework_reminders (homework_id, kind, due_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").params(h.id(), t.kind() + kind, t.at()).update() == 0) return;
        String what = t.kind().isEmpty() ? "bài tập" : "bài cần sửa";
        if (kind.equals("OVERDUE")) notice(h.learnerId(), "HOMEWORK_OVERDUE", "Đã quá hạn nộp bài", "Một " + what + " của bạn đã quá hạn.", h.id());
        else if (h.remind()) notice(h.learnerId(), "HOMEWORK_DUE_SOON", "Sắp đến hạn nộp bài", "Một " + what + " của bạn còn chưa tới " + kind.substring(6) + " giờ.", h.id());
    }

    private void showSolution(Homework h, UUID actor) {
        jdbc.sql("UPDATE homework SET solution_released_at = ? WHERE id = ?").params(moment(), h.id()).update();
        Redo r = tries(h.id()).redo();
        if (r != null) { // past its deadline, and from now on nobody can answer it
            endRedo(h.id(), r, actor);
            if (actor == null) notice(h.tutorId(), "HOMEWORK_NEEDS_TUTOR", "Học sinh chưa nộp bài sửa", "Hạn nộp bài sửa đã qua và đáp án đã mở. Bạn có thể chấm bài đã nộp trước đó.", h.id());
        }
        event(h.id(), actor, "SOLUTION_SHOWN", Map.of());
    }

    /** What was handed in counts again as it is: returned when it had a result, otherwise being marked. */
    void endRedo(UUID id, Redo r, UUID actor) {
        jdbc.sql("UPDATE redo_requests SET withdrawn_at = ? WHERE id = ?").params(moment(), r.id()).update();
        jdbc.sql("UPDATE submissions s SET state = CASE WHEN EXISTS (SELECT 1 FROM grade_versions WHERE submission_id = s.id) THEN 'RETURNED' ELSE 'GRADING' END WHERE homework_id = ? AND no = ?")
                .params(id, r.no()).update();
        event(id, actor, "REDO_WITHDRAWN", Map.of("no", r.no()));
    }

    // ---- Reading ----

    Homework get(UUID id) { return jdbc.sql("SELECT * FROM homework WHERE id = ?").param(id).query(Homework.class).optional().orElseThrow(Homeworks::notFound); }

    Homework ofTutor(UUID id, UUID tutor) {
        return jdbc.sql("SELECT * FROM homework WHERE id = ? AND tutor_id = ?").params(id, tutor).query(Homework.class).optional().orElseThrow(Homeworks::notFound);
    }

    /** Nothing before it is given, not even that there will be something. */
    Homework ofLearner(UUID id, UUID learner) {
        return jdbc.sql("SELECT * FROM homework WHERE id = ? AND learner_id = ? AND opened_at IS NOT NULL").params(id, learner).query(Homework.class).optional().orElseThrow(Homeworks::notFound);
    }

    List<Homework> list(UUID caller, boolean tutor, UUID course, UUID session) {
        return jdbc.sql("SELECT * FROM homework WHERE " + (tutor ? "tutor_id = :caller" : "learner_id = :caller AND opened_at IS NOT NULL")
                        + " AND (CAST(:course AS uuid) IS NULL OR course_id = :course) AND (CAST(:session AS uuid) IS NULL OR session_id = :session) ORDER BY created_at DESC, id LIMIT 500")
                .param("caller", caller).param("course", course).param("session", session).query(Homework.class).list();
    }

    /** The row is held until the transaction ends. Null when it is gone. */
    Homework lock(UUID id) { return jdbc.sql("SELECT * FROM homework WHERE id = ? FOR UPDATE").param(id).query(Homework.class).optional().orElse(null); }

    Homework lock(UUID id, UUID tutor) {
        Homework h = lock(id);
        if (h == null || !h.tutorId().equals(tutor)) throw notFound();
        return h;
    }

    Homework lockOfLearner(UUID id, UUID learner) {
        Homework h = lock(id);
        if (h == null || !h.learnerId().equals(learner) || h.openedAt() == null) throw notFound();
        return h;
    }

    private Homework running(UUID id, UUID tutor) {
        Homework h = lock(id, tutor);
        if (!h.running()) throw state("Chỉ làm được với bài đang nhận hoặc đã đóng");
        return h;
    }

    static void requireHidden(Homework h) {
        if (h.solutionReleasedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "SOLUTION_OPEN", "Học sinh đã xem được đáp án của bài này. Hãy giao bài mới");
    }

    HomeworkContent content(UUID id, int version) {
        return jdbc.sql("SELECT content FROM homework_versions WHERE homework_id = ? AND no = ?").params(id, version).query((rs, n) -> json.readValue(rs.getString(1), HomeworkContent.class)).single();
    }

    UUID versionId(UUID id, int version) { return jdbc.sql("SELECT id FROM homework_versions WHERE homework_id = ? AND no = ?").params(id, version).query(UUID.class).single(); }

    Tries tries(UUID id) { return tries(List.of(id)).getOrDefault(id, Tries.NONE); }

    Map<UUID, Tries> tries(Collection<UUID> ids) {
        Map<UUID, Tries> all = new HashMap<>();
        if (ids.isEmpty()) return all;
        jdbc.sql("SELECT homework_id, no, state, late, submitted_at, redo_id FROM submissions WHERE homework_id IN (:ids) ORDER BY homework_id, no").param("ids", ids).query(rs -> {
            Tries t = all.getOrDefault(rs.getObject(1, UUID.class), Tries.NONE);
            OffsetDateTime at = rs.getObject("submitted_at", OffsetDateTime.class);
            boolean late = rs.getBoolean("late");
            all.put(rs.getObject(1, UUID.class), new Tries(t.used() + (rs.getObject("redo_id") == null ? 1 : 0), rs.getInt("no"), SubmissionState.valueOf(rs.getString("state")), at, late,
                    t.firstAt() == null ? at : t.firstAt(), t.firstAt() == null ? late : t.firstLate(), null));
        });
        jdbc.sql("""
                SELECT r.*, s.no FROM redo_requests r JOIN submissions s ON s.id = r.submission_id
                WHERE r.homework_id IN (:ids) AND r.withdrawn_at IS NULL AND NOT EXISTS (SELECT 1 FROM submissions u WHERE u.redo_id = r.id)""").param("ids", ids).query(rs -> {
            Tries t = all.get(rs.getObject("homework_id", UUID.class));
            all.put(rs.getObject("homework_id", UUID.class), new Tries(t.used(), t.latestNo(), t.latest(), t.latestAt(), t.latestLate(), t.firstAt(), t.firstLate(), redo(rs)));
        });
        return all;
    }

    Redo redo(ResultSet rs) throws SQLException {
        return new Redo(rs.getObject("id", UUID.class), rs.getInt("no"), List.of((UUID[]) rs.getArray("question_ids").getArray()),
                json.readValue(rs.getString("notes"), new TypeReference<Map<UUID, String>>() {}), rs.getString("comment"), rs.getObject("due_at", OffsetDateTime.class), rs.getObject("set_at", OffsetDateTime.class));
    }

    /** Of these, the ones the learner has begun. */
    Set<UUID> begun(Collection<UUID> ids) {
        return ids.isEmpty() ? Set.of() : new LinkedHashSet<>(jdbc.sql("SELECT homework_id FROM homework_drafts WHERE homework_id IN (:ids)").param("ids", ids).query(UUID.class).list());
    }

    // ---- Parts ----

    private Settings settings(Homework h) {
        return new Settings(new Deadline(h.dueMode(), h.dueAt(), h.openedAt() == null ? null : h.dueSessionId(), h.latePolicy(), h.lateUntil()), h.maxSubmissions(), h.remind(), h.solutionPolicy());
    }

    private UUID addVersion(Homework h, String title, HomeworkContent c, String note) {
        return jdbc.sql("INSERT INTO homework_versions (homework_id, no, title, content, note) VALUES (?, ?, ?, ?::jsonb, ?) RETURNING id")
                .params(h.id(), h.version() + 1, title, json.writeValueAsString(c), note).query(UUID.class).single();
    }

    private void useFiles(UUID tutor, UUID version, HomeworkContent c) {
        blobs.use(tutor, Use.HOMEWORK_QUESTION, version, c.files());
        blobs.use(tutor, Use.HOMEWORK_REFERENCE, version, c.referenceFiles());
        blobs.use(tutor, Use.HOMEWORK_SOLUTION, version, c.solutionFiles());
    }

    private void release(UUID version) { for (Use use : List.of(Use.HOMEWORK_QUESTION, Use.HOMEWORK_REFERENCE, Use.HOMEWORK_SOLUTION)) blobs.release(use, version); }

    private Lesson lesson(UUID session, UUID course) {
        return classes.lesson(session).filter(l -> classes.period(l.planId()).orElseThrow().courseId().equals(course)).orElseThrow(Classes::noLesson);
    }

    void event(UUID id, UUID actor, String kind, Map<String, ?> detail) {
        jdbc.sql("INSERT INTO homework_events (homework_id, actor_id, kind, detail, created_at) VALUES (?, ?, ?, ?::jsonb, ?)").params(id, actor, kind, json.writeValueAsString(detail), moment()).update();
    }

    /** Never a title, an answer or a remark: notices are read on lock screens. */
    void notice(UUID to, String type, String title, String body, UUID id) { outbox.notice(UUID.randomUUID(), to, type, title, body, "HOMEWORK", id); }

    private static Map<String, Object> dates(OffsetDateTime from, OffsetDateTime to) {
        Map<String, Object> d = new HashMap<>();
        d.put("from", from);
        d.put("to", to);
        return d;
    }

    private static ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }

    static ApiException state(String message) { return new ApiException(HttpStatus.CONFLICT, "HOMEWORK_STATE", message); }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "HOMEWORK_NOT_FOUND", "Không tìm thấy bài tập này"); }
}
