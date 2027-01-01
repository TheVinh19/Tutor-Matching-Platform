package vn.giasu.assessment.materials;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.assessment.classes.ClassListener;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.assessment.classes.Classes.Lesson;
import vn.giasu.assessment.classes.Classes.Period;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.assessment.files.Blobs.StoredFile;
import vn.giasu.assessment.library.Library;
import vn.giasu.assessment.library.Library.Item;
import vn.giasu.assessment.materials.Release.Decision;
import vn.giasu.assessment.materials.Release.Mode;
import vn.giasu.assessment.materials.Release.Step;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Library items given to classes: what is released when, and to whom. The learner reads them only between release and revocation. */
@Component
public class Shares implements ClassListener {
    enum Scope { COURSE, PLAN, SESSION }

    /** planId: a period of the class; for COURSE any of them. sessionId only for SESSION. */
    record Target(UUID planId, UUID sessionId) {}
    record NewShare(UUID batchId, List<UUID> itemIds, Scope scope, List<Target> targets, Mode mode, OffsetDateTime releaseAt, int offsetMinutes, boolean canDownload) {}
    /** code and message: why this class did not get it. */
    record Result(UUID planId, UUID sessionId, List<UUID> shareIds, String code, String message) {}

    /** What the learner did; empty until the first time. */
    record View(int opens, int downloads, OffsetDateTime firstOpenedAt, OffsetDateTime lastOpenedAt, OffsetDateTime readAt, boolean starred) {}
    /** latestVersion: of the item; newer than version when the class still has an old one. */
    record Share(UUID id, UUID itemId, String kind, String title, String description, String source, String subjectCode, Scope scope, UUID courseId, UUID planId, UUID sessionId,
                 UUID learnerId, Mode mode, OffsetDateTime releaseAt, int offsetMinutes, boolean canDownload, OffsetDateTime dueAt, OffsetDateTime releasedAt, String stoppedReason,
                 OffsetDateTime revokedAt, OffsetDateTime createdAt, int version, int latestVersion, boolean inLibrary, String url, StoredFile file, View view) {}

    /** A row as the release rules need it. */
    private record Pending(UUID id, UUID tutorId, UUID learnerId, Scope scope, UUID courseId, UUID planId, UUID sessionId, Mode mode, OffsetDateTime releaseAt, int offsetMinutes,
                           OffsetDateTime dueAt) {}

    private static final String OPEN = " released_at IS NULL AND revoked_at IS NULL AND stopped_reason IS NULL";
    private static final String PENDING = "SELECT id, tutor_id, learner_id, scope, course_id, plan_id, session_id, mode, release_at, offset_minutes, due_at FROM material_shares";
    private static final String SELECT = """
            SELECT s.*, i.kind, i.title, i.description, i.source, i.subject_code, i.in_library, v.no, v.url,
                   (SELECT max(no) FROM item_versions WHERE item_id = s.item_id) AS latest_no, f.id AS file_id, f.name AS file_name, f.mime, f.size,
                   coalesce(w.opens, 0) AS opens, coalesce(w.downloads, 0) AS downloads, w.first_opened_at, w.last_opened_at, w.read_at, coalesce(w.starred, false) AS starred
            FROM material_shares s JOIN library_items i ON i.id = s.item_id JOIN item_versions v ON v.id = s.version_id
            LEFT JOIN file_uses u ON u.kind = 'VERSION' AND u.ref_id = v.id LEFT JOIN files f ON f.id = u.file_id AND f.purged_at IS NULL
            LEFT JOIN material_views w ON w.share_id = s.id
            """;

    private final JdbcClient jdbc;
    private final Classes classes;
    private final Library library;
    private final Outbox outbox;
    private final TransactionTemplate tx;

    Shares(JdbcClient jdbc, Classes classes, Library library, Outbox outbox, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.classes = classes;
        this.library = library;
        this.outbox = outbox;
        this.tx = tx;
    }

    /** Each class on its own: one that refuses does not hold the others back. The same batch sent again adds nothing. */
    List<Result> create(UUID tutor, NewShare s) {
        check(s);
        return s.targets().stream().map(target -> {
            try {
                return new Result(target.planId(), target.sessionId(), tx.execute(t -> create(tutor, s, target, i -> library.forUse(i, tutor))), null, null);
            } catch (ApiException e) {
                return new Result(target.planId(), target.sessionId(), List.of(), e.code(), e.getMessage());
            }
        }).toList();
    }

    /** Inside a transaction. */
    private List<UUID> create(UUID tutor, NewShare s, Target target, Function<UUID, Item> find) {
        Period p = classes.fresh(target.planId(), tutor);
        Lesson lesson = s.scope() == Scope.SESSION ? lesson(target.sessionId(), p.courseId()) : null;
        requireTakes(p, lesson, s.scope());
        List<UUID> ids = new ArrayList<>();
        for (UUID itemId : s.itemIds().stream().distinct().toList()) {
            Item item = find.apply(itemId);
            if (item.version() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_MATERIAL", "Chỉ chia sẻ được tệp và liên kết");
            if (!s.canDownload() && !previewable(item)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "DOWNLOAD_ONLY", "Không xem trực tiếp được loại tệp này, nên phải cho phép tải về");
            }
            jdbc.sql("""
                    INSERT INTO material_shares (id, batch_id, tutor_id, learner_id, item_id, version_id, scope, course_id, plan_id, session_id, mode, release_at, offset_minutes, can_download)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING RETURNING id""")
                    .params(UUID.randomUUID(), s.batchId(), tutor, p.learnerId(), itemId, item.version().id(), s.scope().name(), p.courseId(),
                            s.scope() == Scope.COURSE ? null : lesson == null ? p.planId() : lesson.planId(), lesson == null ? null : lesson.sessionId(), s.mode().name(),
                            s.mode() == Mode.AT ? s.releaseAt() : null, s.mode() == Mode.BEFORE_SESSION ? s.offsetMinutes() : 0, s.canDownload())
                    .query(UUID.class).optional().ifPresent(ids::add);
        }
        ids.forEach(this::schedule);
        releaseDue(ids);
        return ids;
    }

    /** For the lesson plan, inside a transaction: the lesson gets those of these items now that it does not have yet. files: what the plan holds of them. */
    public void giveNow(UUID tutor, UUID plan, UUID session, List<UUID> items, Map<UUID, UUID> files) {
        List<UUID> there = jdbc.sql("SELECT item_id FROM material_shares WHERE session_id = ? AND released_at IS NOT NULL AND revoked_at IS NULL").param(session).query(UUID.class).list();
        List<UUID> missing = items.stream().filter(i -> !there.contains(i)).toList();
        if (!missing.isEmpty()) create(tutor, new NewShare(UUID.randomUUID(), missing, Scope.SESSION, List.of(), Mode.NOW, null, 0, true), new Target(plan, session), i -> library.forLesson(i, tutor, files.get(i)));
    }

    List<Share> ofTutor(UUID tutor, UUID item, UUID course, UUID session) {
        return jdbc.sql(SELECT + """
                 WHERE s.tutor_id = :tutor AND (CAST(:item AS uuid) IS NULL OR s.item_id = :item) AND (CAST(:course AS uuid) IS NULL OR s.course_id = :course)
                  AND (CAST(:session AS uuid) IS NULL OR s.session_id = :session) ORDER BY s.created_at DESC, s.id LIMIT 500""")
                .param("tutor", tutor).param("item", item).param("course", course).param("session", session).query((rs, n) -> share(rs)).list();
    }

    List<Share> ofLearner(UUID learner, UUID course, UUID session) {
        return jdbc.sql(SELECT + """
                 WHERE s.learner_id = :learner AND s.released_at IS NOT NULL AND s.revoked_at IS NULL AND (CAST(:course AS uuid) IS NULL OR s.course_id = :course)
                  AND (CAST(:session AS uuid) IS NULL OR s.session_id = :session) ORDER BY s.released_at DESC, s.id LIMIT 500""")
                .param("learner", learner).param("course", course).param("session", session).query((rs, n) -> share(rs)).list();
    }

    /** Another time or way of release, while it is not released; who may download, at any time. */
    @Transactional
    Share change(UUID id, UUID tutor, Mode mode, OffsetDateTime releaseAt, Integer offsetMinutes, Boolean canDownload) {
        Share s = lock(id, tutor);
        if (Boolean.FALSE.equals(canDownload) && !previewable(s.kind(), s.file())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DOWNLOAD_ONLY", "Không xem trực tiếp được loại tệp này, nên phải cho phép tải về");
        }
        if (canDownload != null) jdbc.sql("UPDATE material_shares SET can_download = ? WHERE id = ?").params(canDownload, id).update();
        if (mode != null) {
            if (s.releasedAt() != null) throw released();
            check(mode, releaseAt, s.scope());
            requireTakes(s);
            jdbc.sql("UPDATE material_shares SET mode = ?, release_at = ?, offset_minutes = ?, stopped_reason = NULL WHERE id = ?")
                    .params(mode.name(), mode == Mode.AT ? releaseAt : null, mode == Mode.BEFORE_SESSION && offsetMinutes != null ? offsetMinutes : 0, id).update();
            schedule(id);
            releaseDue(List.of(id));
        }
        return get(id, tutor);
    }

    /** Now, whatever was planned. */
    @Transactional
    Share release(UUID id, UUID tutor) {
        Share s = lock(id, tutor);
        if (s.releasedAt() != null) return s;
        requireTakes(s);
        jdbc.sql("UPDATE material_shares SET due_at = app_now(), stopped_reason = NULL WHERE id = ?").param(id).update();
        releaseDue(List.of(id));
        return get(id, tutor);
    }

    /** Takes it back. What was never released simply goes. */
    @Transactional
    void revoke(UUID id, UUID tutor) {
        Share s = lock(id, tutor);
        if (s.releasedAt() == null) jdbc.sql("DELETE FROM material_shares WHERE id = ?").param(id).update();
        else jdbc.sql("UPDATE material_shares SET revoked_at = app_now() WHERE id = ?").param(id).update();
    }

    /** Gives this class the newest version. */
    @Transactional
    Share newest(UUID id, UUID tutor) {
        Share s = lock(id, tutor);
        Item item = library.forUse(s.itemId(), tutor);
        if (s.version() == item.version().no()) return s;
        if (!s.canDownload() && !previewable(item)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DOWNLOAD_ONLY", "Phiên bản mới không xem trực tiếp được. Hãy cho phép tải về trước");
        }
        jdbc.sql("UPDATE material_shares SET version_id = ? WHERE id = ?").params(item.version().id(), id).update();
        if (s.releasedAt() != null) {
            jdbc.sql("UPDATE material_views SET read_at = NULL WHERE share_id = ?").param(id).update(); // what was read was the old one
            outbox.notice(UUID.randomUUID(), s.learnerId(), "MATERIAL_UPDATED", "Tài liệu có bản mới", "Gia sư vừa cập nhật một tài liệu của lớp.", "MATERIAL",
                    noticePlan(s.courseId(), s.planId()));
        }
        return get(id, tutor);
    }

    /** To another lesson of the class, for example when its own was cancelled. */
    @Transactional
    Share move(UUID id, UUID tutor, UUID session) {
        Share s = lock(id, tutor);
        if (s.scope() != Scope.SESSION) throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_LESSON_SHARE", "Tài liệu này không gắn với buổi học");
        Lesson l = lesson(session, s.courseId());
        requireTakes(classes.ofTutor(l.planId(), tutor), l, Scope.SESSION);
        jdbc.sql("UPDATE material_shares SET session_id = ?, plan_id = ?, stopped_reason = NULL WHERE id = ?").params(l.sessionId(), l.planId(), id).update();
        if (s.releasedAt() == null) {
            schedule(id);
            releaseDue(List.of(id));
        }
        return get(id, tutor);
    }

    Share get(UUID id, UUID tutor) {
        return jdbc.sql(SELECT + " WHERE s.id = ? AND s.tutor_id = ?").params(id, tutor).query((rs, n) -> share(rs)).optional().orElseThrow(Shares::notFound);
    }

    void opened(UUID id, UUID learner) {
        see(id, learner, "INSERT INTO material_views (share_id, learner_id, opens, first_opened_at, last_opened_at) VALUES (?, ?, 1, app_now(), app_now())"
                + " ON CONFLICT (share_id) DO UPDATE SET opens = material_views.opens + 1, last_opened_at = app_now(),"
                + " first_opened_at = coalesce(material_views.first_opened_at, app_now())");
    }

    void read(UUID id, UUID learner) {
        see(id, learner, "INSERT INTO material_views (share_id, learner_id, read_at) VALUES (?, ?, app_now())"
                + " ON CONFLICT (share_id) DO UPDATE SET read_at = coalesce(material_views.read_at, app_now())");
    }

    void star(UUID id, UUID learner, boolean starred) {
        see(id, learner, "INSERT INTO material_views (share_id, learner_id, starred) VALUES (?, ?, " + starred + ") ON CONFLICT (share_id) DO UPDATE SET starred = excluded.starred");
    }

    private void see(UUID id, UUID learner, String sql) {
        if (jdbc.sql("SELECT count(*) FROM material_shares WHERE id = ? AND learner_id = ? AND released_at IS NOT NULL AND revoked_at IS NULL").params(id, learner)
                .query(Long.class).single() == 0) throw notFound();
        jdbc.sql(sql).params(id, learner).update();
    }

    // ---- Release ----

    /** Everything that waits in this class is worked out again. */
    @Override
    public void classChanged(UUID planId) {
        UUID course = classes.period(planId).orElseThrow().courseId();
        jdbc.sql("SELECT id FROM material_shares WHERE course_id = ? AND (plan_id = ? OR plan_id IS NULL) AND" + OPEN + " ORDER BY id FOR UPDATE")
                .params(course, planId).query(UUID.class).list().forEach(id -> schedule(id, false));
    }

    /** Classes with something due. */
    List<UUID> dueCourses() {
        return jdbc.sql("SELECT DISTINCT course_id FROM material_shares WHERE due_at <= app_now() AND" + OPEN).query(UUID.class).list();
    }

    Optional<OffsetDateTime> nextDue() {
        return jdbc.sql("SELECT due_at FROM material_shares WHERE due_at > app_now() AND" + OPEN + " ORDER BY due_at LIMIT 1").query(OffsetDateTime.class).optional();
    }

    /** Asks booking first: the lesson may have moved and the event about it still be on its way. */
    @Transactional
    void releaseCourse(UUID course) {
        String due = " FROM material_shares WHERE course_id = ? AND due_at <= app_now() AND" + OPEN;
        List<UUID> whole = jdbc.sql("SELECT id" + due + " AND plan_id IS NULL ORDER BY id").param(course).query(UUID.class).list();
        if (!whole.isEmpty()) classes.refreshCourse(course);
        else for (UUID plan : jdbc.sql("SELECT DISTINCT plan_id" + due + " ORDER BY plan_id").param(course).query(UUID.class).list()) classes.refresh(plan);
        whole.forEach(id -> schedule(id, true));
        releaseDue(jdbc.sql("SELECT id" + due + " ORDER BY id").param(course).query(UUID.class).list());
    }

    private void schedule(UUID id) { schedule(id, false); }

    /** wholeClass: every period was just read again. Otherwise a renewal may not be known yet, and the class only looks over. */
    private void schedule(UUID id, boolean wholeClass) {
        Pending s = jdbc.sql(PENDING + " WHERE id = ?").param(id).query(Pending.class).single();
        Lesson lesson = s.sessionId() == null ? null : classes.lesson(s.sessionId()).orElse(null);
        Period plan = s.planId() == null ? null : classes.period(s.planId()).orElseThrow();
        boolean over = switch (s.scope()) {
            case COURSE -> wholeClass && !classes.courseRuns(s.courseId());
            case PLAN -> !plan.takesNewWork();
            case SESSION -> plan.closed() && (lesson == null || lesson.phase() != SessionPhase.TAUGHT && lesson.phase() != SessionPhase.STOPPED);
        };
        Decision d = s.scope() == Scope.SESSION && lesson == null ? new Decision(Step.STOP, null)
                : Release.dueAt(s.mode(), s.releaseAt(), s.offsetMinutes(), lesson == null ? null : lesson.phase(), lesson == null ? null : lesson.startAt());
        if (s.mode() != Mode.PRIVATE && (over || d.step() == Step.STOP)) {
            jdbc.sql("UPDATE material_shares SET stopped_reason = ?, due_at = NULL WHERE id = ?").params(over ? "CLASS_ENDED" : "SESSION_CANCELLED", id).update();
            // One for each: the tutor has to decide about every one of them.
            outbox.notice(UUID.randomUUID(), s.tutorId(), "MATERIAL_STOPPED", "Một tài liệu hẹn giờ đã dừng",
                    over ? "Lớp đã kết thúc trước khi tài liệu được mở." : "Buổi học của tài liệu đã hủy. Bạn có thể chuyển tài liệu sang buổi khác.", "MATERIAL", noticePlan(s.courseId(), s.planId()));
            return;
        }
        // The start of the transaction, as the release that may follow in it compares with that.
        jdbc.sql("UPDATE material_shares SET due_at = CASE WHEN ? THEN app_now() ELSE ? END WHERE id = ?").params(d.step() == Step.NOW, d.at(), id).update();
    }

    /** One notice for everything that becomes readable together in one period, in the same transaction. */
    private void releaseDue(List<UUID> ids) {
        if (ids.isEmpty()) return;
        List<Pending> now = jdbc.sql("UPDATE material_shares SET released_at = app_now() WHERE id IN (:ids) AND due_at <= :now AND" + OPEN
                + " RETURNING id, tutor_id, learner_id, scope, course_id, plan_id, session_id, mode, release_at, offset_minutes, due_at")
                .param("ids", ids).param("now", AppTime.now()).query(Pending.class).list();
        Map<UUID, List<Pending>> byPlan = now.stream().collect(Collectors.groupingBy(s -> noticePlan(s.courseId(), s.planId()), TreeMap::new, Collectors.toList()));
        byPlan.forEach((plan, all) -> outbox.notice(UUID.randomUUID(), all.getFirst().learnerId(), "MATERIAL_RELEASED", "Tài liệu mới của lớp",
                all.size() == 1 ? "Gia sư vừa chia sẻ một tài liệu với bạn." : "Gia sư vừa chia sẻ " + all.size() + " tài liệu với bạn.", "MATERIAL", plan));
    }

    /** The page a notice opens: the period itself, or the newest one for what is given to the whole class. */
    private UUID noticePlan(UUID course, UUID plan) { return plan != null ? plan : classes.ofCourse(course).getLast().planId(); }

    // ---- Checks ----

    private void check(NewShare s) {
        check(s.mode(), s.releaseAt(), s.scope());
        boolean lesson = s.scope() == Scope.SESSION;
        if (s.targets().stream().anyMatch(t -> lesson != (t.sessionId() != null))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TARGET_INVALID", lesson ? "Hãy chọn buổi học" : "Chia sẻ cho cả lớp thì không chọn buổi");
        }
    }

    private static void check(Mode mode, OffsetDateTime at, Scope scope) {
        if (mode.needsSession() && scope != Scope.SESSION) throw new ApiException(HttpStatus.BAD_REQUEST, "MODE_NEEDS_SESSION", "Cách mở này cần chọn một buổi học");
        if (mode == Mode.AT && (at == null || !at.isAfter(AppTime.now()))) throw new ApiException(HttpStatus.BAD_REQUEST, "RELEASE_IN_PAST", "Giờ mở phải ở tương lai");
    }

    private void requireTakes(Share s) {
        Period p = s.scope() == Scope.COURSE ? classes.ofCourse(s.courseId()).getLast() : classes.period(s.planId()).orElseThrow();
        requireTakes(p, s.sessionId() == null ? null : lesson(s.sessionId(), s.courseId()), s.scope());
    }

    private void requireTakes(Period p, Lesson lesson, Scope scope) {
        switch (scope) {
            case COURSE -> { if (!classes.courseRuns(p.courseId())) throw Classes.over(); }
            case PLAN -> { if (!p.takesNewWork()) throw Classes.over(); }
            case SESSION -> {
                if (classes.period(lesson.planId()).orElseThrow().closed()) throw Classes.over();
                if (lesson.phase() == SessionPhase.STOPPED) throw new ApiException(HttpStatus.CONFLICT, "SESSION_STOPPED", "Buổi học này đã hủy. Hãy chọn buổi khác");
            }
        }
    }

    private Lesson lesson(UUID session, UUID course) {
        return classes.lesson(session).filter(l -> classes.period(l.planId()).orElseThrow().courseId().equals(course)).orElseThrow(Classes::noLesson);
    }

    private Share lock(UUID id, UUID tutor) {
        jdbc.sql("SELECT id FROM material_shares WHERE id = ? AND tutor_id = ? AND revoked_at IS NULL FOR UPDATE").params(id, tutor).query(UUID.class).optional().orElseThrow(Shares::notFound);
        return get(id, tutor);
    }

    private static boolean previewable(Item i) { return previewable(i.kind(), i.version().file()); }

    private static boolean previewable(String kind, StoredFile f) { return "LINK".equals(kind) || f != null && (f.mime().startsWith("image/") || f.mime().equals("application/pdf")); }

    private static Share share(ResultSet rs) throws SQLException {
        UUID file = rs.getObject("file_id", UUID.class);
        return new Share(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class), rs.getString("kind"), rs.getString("title"), rs.getString("description"),
                rs.getString("source"), rs.getString("subject_code"), Scope.valueOf(rs.getString("scope")), rs.getObject("course_id", UUID.class), rs.getObject("plan_id", UUID.class),
                rs.getObject("session_id", UUID.class), rs.getObject("learner_id", UUID.class), Mode.valueOf(rs.getString("mode")), time(rs, "release_at"), rs.getInt("offset_minutes"),
                rs.getBoolean("can_download"), time(rs, "due_at"), time(rs, "released_at"), rs.getString("stopped_reason"), time(rs, "revoked_at"), time(rs, "created_at"),
                rs.getInt("no"), rs.getInt("latest_no"), rs.getBoolean("in_library"), rs.getString("url"),
                file == null ? null : new StoredFile(file, rs.getString("file_name"), rs.getString("mime"), rs.getLong("size")),
                new View(rs.getInt("opens"), rs.getInt("downloads"), time(rs, "first_opened_at"), time(rs, "last_opened_at"), time(rs, "read_at"), rs.getBoolean("starred")));
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException { return rs.getObject(column, OffsetDateTime.class); }

    private static ApiException released() { return new ApiException(HttpStatus.CONFLICT, "ALREADY_RELEASED", "Tài liệu đã mở cho học sinh. Hãy thu hồi nếu muốn hẹn lại"); }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "MATERIAL_NOT_FOUND", "Không tìm thấy tài liệu này"); }
}
