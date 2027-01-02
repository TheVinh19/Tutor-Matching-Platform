package vn.giasu.assessment.lessons;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.assessment.classes.Classes.Lesson;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.StoredFile;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.lessons.LessonPlan.Activity;
import vn.giasu.assessment.library.Library;
import vn.giasu.assessment.library.Library.Fields;
import vn.giasu.assessment.library.Library.Item;
import vn.giasu.assessment.materials.Shares;
import vn.giasu.common.web.ApiException;

/** The tutor's plan for each lesson. A template is copied into it, so neither changes the other afterwards. */
@Component
class SessionLessons {
    /** gone: no longer in the library; the plan keeps the file it had. */
    record Material(UUID id, String kind, String title, String url, StoredFile file, boolean gone) {}
    /** content null: no plan yet, revision 0. outdated: the learner sees something else than what would be published now. */
    record View(UUID sessionId, UUID planId, OffsetDateTime startAt, long minutes, UUID sourceItemId, LessonPlan content, int revision, LearnerLesson published, OffsetDateTime publishedAt,
                List<UUID> publishedIds, boolean outdated, List<UUID> taught, List<Material> materials) {}
    private record Row(LessonPlan content, int revision, UUID sourceItemId, LearnerLesson published, OffsetDateTime publishedAt, List<UUID> publishedIds, List<UUID> taught) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Classes classes;
    private final Library library;
    private final LessonContent checks;
    private final Blobs blobs;
    private final Shares shares;

    SessionLessons(JdbcClient jdbc, JsonMapper json, Classes classes, Library library, LessonContent checks, Blobs blobs, Shares shares) {
        this.jdbc = jdbc;
        this.json = json;
        this.classes = classes;
        this.library = library;
        this.checks = checks;
        this.blobs = blobs;
        this.shares = shares;
    }

    /** plan: asked for again at booking when the lesson is not known here yet. */
    View get(UUID session, UUID tutor, UUID plan) {
        if (plan != null && classes.lesson(session).isEmpty()) classes.fresh(plan, tutor);
        return view(classes.lessonOfTutor(session, tutor), tutor);
    }

    @Transactional
    View save(UUID session, UUID tutor, int revision, LessonPlan plan) {
        Lesson l = lock(session, tutor);
        requireRevision(row(session), revision);
        write(l, tutor, plan, null);
        return view(l, tutor);
    }

    /** Copies a template. overwrite: the tutor agreed to lose the plan that is there, which is the one with this revision. */
    @Transactional
    View apply(UUID session, UUID tutor, UUID itemId, boolean overwrite, Integer revision) {
        Lesson l = lock(session, tutor);
        Item item = library.forUse(itemId, tutor);
        if (!"LESSON".equals(item.kind())) throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_LESSON", "Hãy chọn một giáo án mẫu");
        if (!overwrite && row(session).isPresent()) throw new ApiException(HttpStatus.CONFLICT, "LESSON_EXISTS", "Buổi này đã có giáo án. Áp dụng mẫu sẽ thay toàn bộ nội dung đang có");
        if (overwrite) requireRevision(row(session), revision == null ? 0 : revision);
        LessonPlan plan = json.treeToValue(item.content(), LessonPlan.class);
        // A material that left the library since is simply not copied.
        Map<UUID, Item> known = library.known(plan.items(), tutor);
        List<UUID> gone = plan.items().stream().filter(i -> known.get(i) == null || known.get(i).purgedAt() != null).toList();
        plan = new LessonPlan(plan.goals(), plan.preparation(), plan.activities().stream().map(a -> new Activity(a.id(), a.name(), a.minutes(), a.content(), a.method(), without(a.itemIds(), gone))).toList(),
                plan.examples(), plan.practice(), templateOf(plan.homeworkItemId(), tutor), plan.answers(), plan.privateNotes(), without(plan.attachments(), gone));
        write(l, tutor, plan, itemId);
        return view(l, tutor);
    }

    /** The learner sees exactly this until it is published again or taken back. withMaterials: the materials of these activities become readable too. */
    @Transactional
    View publish(UUID session, UUID tutor, int revision, boolean goals, List<UUID> activities, boolean withMaterials) {
        Lesson l = lock(session, tutor);
        Row r = row(session).orElseThrow(SessionLessons::none);
        requireRevision(Optional.of(r), revision);
        LearnerLesson shown = LearnerLesson.of(r.content(), goals, requireActivities(r.content(), activities));
        if (shown.goals().isEmpty() && shown.activities().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NOTHING_TO_PUBLISH", "Hãy chọn ít nhất một phần để học sinh xem");
        jdbc.sql("UPDATE session_lessons SET published = ?::jsonb, published_at = app_now(), published_ids = ? WHERE session_id = ?")
                .params(json.writeValueAsString(shown), activities.toArray(UUID[]::new), session).update();
        if (withMaterials) {
            shares.giveNow(tutor, l.planId(), session, r.content().activities().stream().filter(a -> activities.contains(a.id())).flatMap(a -> a.itemIds().stream()).toList(), files(session));
        }
        return view(l, tutor);
    }

    LearnerLesson preview(UUID session, UUID tutor, boolean goals, List<UUID> activities) {
        classes.lessonOfTutor(session, tutor);
        return LearnerLesson.of(row(session).orElseThrow(SessionLessons::none).content(), goals, activities);
    }

    @Transactional
    View unpublish(UUID session, UUID tutor) {
        Lesson l = lock(session, tutor);
        jdbc.sql("UPDATE session_lessons SET published = NULL, published_at = NULL, published_ids = '{}' WHERE session_id = ?").param(session).update();
        return view(l, tutor);
    }

    @Transactional
    View taught(UUID session, UUID tutor, List<UUID> activities) {
        Lesson l = lock(session, tutor);
        requireActivities(row(session).orElseThrow(SessionLessons::none).content(), activities);
        jdbc.sql("UPDATE session_lessons SET taught = ? WHERE session_id = ?").params(activities.toArray(UUID[]::new), session).update();
        return view(l, tutor);
    }

    /** Copies what was not done to the end of a later lesson's plan. An activity keeps its id, so the same one is there only once. */
    @Transactional
    View carry(UUID session, UUID tutor, UUID to, List<UUID> activities) {
        // Both locked in one order, for two carries in opposite directions.
        for (UUID id : List.of(session, to).stream().sorted().distinct().toList()) lock(id, tutor);
        Lesson from = classes.lessonOfTutor(session, tutor);
        Lesson next = classes.lessonOfTutor(to, tutor);
        if (session.equals(to) || !course(from).equals(course(next))) throw new ApiException(HttpStatus.BAD_REQUEST, "OTHER_CLASS", "Chỉ chuyển được sang một buổi khác của cùng lớp");
        LessonPlan source = row(session).orElseThrow(SessionLessons::none).content();
        requireActivities(source, activities);
        LessonPlan target = row(to).map(Row::content).orElseGet(() -> new LessonPlan(null, null, null, null, null, null, null, null, null));
        Set<UUID> there = new HashSet<>(target.activities().stream().map(Activity::id).toList());
        List<Activity> all = new ArrayList<>(target.activities());
        source.activities().stream().filter(a -> activities.contains(a.id()) && !there.contains(a.id())).forEach(all::add);
        if (all.size() > 30) throw new ApiException(HttpStatus.BAD_REQUEST, "LESSON_INVALID", "Một giáo án có tối đa 30 hoạt động");
        // The files of a material that left the library since go along with the activity.
        if (all.size() > target.activities().size()) write(next, tutor, target.withActivities(all), null, files(session));
        return view(next, tutor);
    }

    @Transactional
    Item asTemplate(UUID session, UUID tutor, UUID id, String title) {
        Lesson l = classes.lessonOfTutor(session, tutor);
        LessonPlan plan = row(session).orElseThrow(SessionLessons::none).content().asTemplate();
        String subject = classes.period(l.planId()).orElseThrow().subjectCode();
        String level = classes.period(l.planId()).orElseThrow().levelCode();
        return library.create(tutor, id, "LESSON", null, new Fields(title, null, null, subject, level, null, null, false), true, null, null, json.valueToTree(plan));
    }

    /** What the tutor published, for the learner of the class. */
    record Shown(OffsetDateTime publishedAt, LearnerLesson lesson) {}

    Shown shown(UUID session, UUID learner) {
        Lesson l = classes.lesson(session).orElseThrow(Classes::noLesson);
        if (classes.period(l.planId()).filter(p -> p.learnerId().equals(learner)).isEmpty()) throw Classes.noLesson();
        return row(session).map(r -> new Shown(r.publishedAt(), r.published())).orElse(new Shown(null, null));
    }

    private void write(Lesson l, UUID tutor, LessonPlan plan, UUID source) { write(l, tutor, plan, source, Map.of()); }

    /** other: files of materials that come from another lesson. */
    private void write(Lesson l, UUID tutor, LessonPlan plan, UUID source, Map<UUID, UUID> other) {
        Map<UUID, UUID> had = new HashMap<>(other);
        had.putAll(files(l.sessionId()));
        Set<UUID> already = new HashSet<>(had.keySet());
        row(l.sessionId()).ifPresent(r -> {
            already.addAll(r.content().items());
            if (r.content().homeworkItemId() != null) already.add(r.content().homeworkItemId());
        });
        checks.check(plan, tutor, already);
        Map<UUID, Item> known = library.known(plan.items(), tutor);
        Map<UUID, UUID> files = new LinkedHashMap<>(); // file, item
        for (UUID item : plan.items()) {
            Item i = known.get(item);
            UUID file = i == null || i.purgedAt() != null || i.version().file() == null ? had.get(item) : i.version().file().id();
            if (file != null) files.putIfAbsent(file, item);
        }
        jdbc.sql("""
                INSERT INTO session_lessons (session_id, plan_id, tutor_id, source_item_id, content) VALUES (?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (session_id) DO UPDATE SET content = excluded.content, source_item_id = coalesce(excluded.source_item_id, session_lessons.source_item_id),
                    revision = session_lessons.revision + 1, updated_at = app_now()""")
                .params(l.sessionId(), l.planId(), tutor, source, json.writeValueAsString(plan)).update();
        blobs.use(tutor, Use.LESSON, l.sessionId(), files.entrySet().stream().map(e -> new FileRef(e.getKey(), e.getValue().toString())).toList());
    }

    /** item, file: what the plan of this lesson holds. */
    private Map<UUID, UUID> files(UUID session) {
        Map<UUID, UUID> all = new HashMap<>();
        for (UsedFile f : blobs.list(Use.LESSON, session)) if (!f.purged()) all.put(UUID.fromString(f.note()), f.id());
        return all;
    }

    private View view(Lesson l, UUID tutor) {
        long minutes = Duration.between(l.startAt(), l.endAt()).toMinutes();
        Row r = row(l.sessionId()).orElse(null);
        if (r == null) return new View(l.sessionId(), l.planId(), l.startAt(), minutes, null, null, 0, null, null, List.of(), false, List.of(), List.of());
        Map<UUID, Item> known = library.known(r.content().items(), tutor);
        Map<UUID, UsedFile> held = new HashMap<>();
        for (UsedFile f : blobs.list(Use.LESSON, l.sessionId())) held.put(UUID.fromString(f.note()), f);
        List<Material> materials = r.content().items().stream().filter(known::containsKey).map(id -> {
            Item i = known.get(id);
            UsedFile f = held.get(id);
            StoredFile file = i.version().file() != null ? i.version().file() : f == null || f.purged() ? null : new StoredFile(f.id(), f.name(), f.mime(), f.size());
            return new Material(id, i.kind(), i.title(), i.version().url(), file, i.purgedAt() != null);
        }).toList();
        boolean outdated = r.published() != null && !r.published().equals(LearnerLesson.of(r.content(), !r.published().goals().isEmpty(), r.publishedIds()));
        return new View(l.sessionId(), l.planId(), l.startAt(), minutes, r.sourceItemId(), r.content(), r.revision(), r.published(), r.publishedAt(), r.publishedIds(), outdated, r.taught(), materials);
    }

    private Optional<Row> row(UUID session) { return jdbc.sql("SELECT * FROM session_lessons WHERE session_id = ?").param(session).query((rs, n) -> row(rs)).optional(); }

    private Row row(ResultSet rs) throws SQLException {
        String published = rs.getString("published");
        return new Row(json.readValue(rs.getString("content"), LessonPlan.class), rs.getInt("revision"), rs.getObject("source_item_id", UUID.class),
                published == null ? null : json.readValue(published, LearnerLesson.class), rs.getObject("published_at", OffsetDateTime.class),
                List.of((UUID[]) rs.getArray("published_ids").getArray()), List.of((UUID[]) rs.getArray("taught").getArray()));
    }

    /** Also when there is no plan yet: two first saves at once must not both win. */
    private Lesson lock(UUID session, UUID tutor) {
        Lesson l = classes.lessonOfTutor(session, tutor);
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('lesson:' || ?, 0))").param(session.toString()).query((rs, n) -> 0).list();
        return l;
    }

    private UUID course(Lesson l) { return classes.period(l.planId()).orElseThrow().courseId(); }

    private UUID templateOf(UUID homework, UUID tutor) {
        if (homework == null) return null;
        Item i = library.known(List.of(homework), tutor).get(homework);
        return i == null || i.purgedAt() != null ? null : homework;
    }

    private static List<UUID> without(List<UUID> all, Collection<UUID> gone) { return all.stream().filter(i -> !gone.contains(i)).toList(); }

    private static List<UUID> requireActivities(LessonPlan plan, List<UUID> ids) {
        if (!plan.activities().stream().map(Activity::id).toList().containsAll(ids)) throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_NOT_FOUND", "Một hoạt động không còn trong giáo án");
        return ids;
    }

    private static void requireRevision(Optional<Row> now, int revision) {
        if (now.map(Row::revision).orElse(0) != revision) throw new ApiException(HttpStatus.CONFLICT, "LESSON_CHANGED", "Giáo án vừa được sửa ở nơi khác. Tải lại trang để xem bản mới nhất");
    }

    private static ApiException none() { return new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Buổi này chưa có giáo án"); }
}
