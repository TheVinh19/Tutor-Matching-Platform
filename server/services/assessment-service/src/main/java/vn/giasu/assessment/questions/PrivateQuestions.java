package vn.giasu.assessment.questions;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.drafts.DraftQuestion;
import vn.giasu.assessment.drafts.DraftRules;
import vn.giasu.assessment.drafts.Drafts;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.ContentFiles;
import vn.giasu.assessment.library.Shelf;
import vn.giasu.assessment.library.Shelf.Filter;
import vn.giasu.assessment.library.Shelf.Kind;
import vn.giasu.assessment.library.Shelf.Place;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.common.web.ApiException;

/** Questions of one tutor: finished ones only, so that every one of them can go into an exam as it is. Each change keeps what was there before. */
@Component
public class PrivateQuestions {
    /** What a question says. passage: the text it shared with others where it came from. */
    public record Text(QuestionType type, UUID topicId, int difficulty, String content, QuestionBody body, String explanation, String source, String passage, Format passageFormat) {}
    /** version: counts its changes. exams: how many it was given in; attempts, right: of the learners who answered it there, once their exam has its score. */
    record Mine(UUID id, String subjectCode, String levelCode, Integer grade, UUID topicId, String topic, int difficulty, QuestionType type, String content, QuestionBody body, String passage,
                Format passageFormat, String explanation, String source, String origin, UUID ownerTutorId, OffsetDateTime createdAt, UUID folderId, List<String> tags, boolean starred,
                OffsetDateTime deletedAt, int version, int exams, int attempts, int right) {
        Text text() { return new Text(type, topicId, difficulty, content, body, explanation, source, passage, passageFormat); }
    }
    record MinePage(List<Mine> items, int page, int size, long total) {}
    record Version(int no, OffsetDateTime createdAt, Text question) {}
    record Given(UUID examId, String title, UUID planId, UUID learnerId, OffsetDateTime assignedAt) {}
    public enum Decision { KEEP_OLD, KEEP_BOTH, REPLACE }
    enum Outcome { ADDED, REPLACED, KEPT }
    /** existing: the one in the library; sameAs: an earlier question of the same request, when that is the one. */
    record Duplicate(UUID questionId, int position, Mine existing, UUID sameAs) {}
    record Unready(UUID questionId, int position, String message) {}
    /** id: of the question in the library now. */
    record Saved(UUID questionId, UUID id, Outcome outcome) {}
    record Similar(UUID questionId, UUID id, String content) {}
    record Kept(List<Saved> saved, List<Similar> similar) {}

    private static final int KEPT_VERSIONS = 30;
    private static final String SELECT = """
            SELECT i.*, (SELECT coalesce(max(no), 0) + 1 FROM question_versions v WHERE v.question_id = i.id)::int AS version, s.exams, s.attempts, s."right" FROM questions i
            LEFT JOIN LATERAL (SELECT count(DISTINCT x.exam_id)::int AS exams, count(a.score)::int AS attempts, (count(*) FILTER (WHERE a.score IS NOT NULL AND t.outcome = 'RIGHT'))::int AS "right"
                FROM exam_questions x LEFT JOIN attempts a ON a.exam_id = x.exam_id AND a.no = 1 LEFT JOIN attempt_items t ON t.attempt_id = a.id AND t.exam_question_id = x.id
                WHERE x.source_question_id = i.id) s ON true""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Shelf shelf;
    private final Drafts drafts;
    private final ContentFiles files;
    private final Blobs blobs;

    PrivateQuestions(JdbcClient jdbc, JsonMapper json, Shelf shelf, Drafts drafts, ContentFiles files, Blobs blobs) {
        this.jdbc = jdbc;
        this.json = json;
        this.shelf = shelf;
        this.drafts = drafts;
        this.files = files;
        this.blobs = blobs;
    }

    MinePage list(UUID tutor, Filter f, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        String where = shelf.where(Kind.QUESTION, tutor, f, params);
        long total = jdbc.sql("SELECT count(*) FROM questions i" + where).params(params).query(Long.class).single();
        return new MinePage(jdbc.sql(SELECT + where + " ORDER BY i.created_at DESC, i.id LIMIT :limit OFFSET :skip").params(params).param("limit", size).param("skip", (long) page * size)
                .query(QuestionBody.rows(Mine.class)).list(), page, size, total);
    }

    @Transactional
    Mine create(UUID tutor, String subject, String level, Text t, Place place) {
        List<String> problems = unfinished(t);
        if (!problems.isEmpty()) throw notReady(problems.getFirst(), null);
        UUID id = insert(tutor, subject, level, t, "TUTOR");
        shelf.put(Kind.QUESTION, id, tutor, place);
        return get(id, tutor);
    }

    @Transactional
    Mine place(UUID id, UUID tutor, Place place) {
        lock(id, tutor);
        shelf.put(Kind.QUESTION, id, tutor, place);
        return get(id, tutor);
    }

    /** version: the one the tutor changed. A change that is there already is done, whoever sends it again. */
    @Transactional
    Mine edit(UUID id, UUID tutor, int version, Text next) {
        Mine now = lock(id, tutor);
        if (next.equals(now.text())) return now;
        if (version != now.version()) throw new ApiException(HttpStatus.CONFLICT, "QUESTION_CHANGED", "Câu này vừa được sửa ở nơi khác", now);
        List<String> problems = unfinished(next);
        if (!problems.isEmpty()) throw notReady(problems.getFirst(), null);
        write(now, tutor, next);
        return get(id, tutor);
    }

    List<Version> versions(UUID id, UUID tutor) {
        get(id, tutor);
        return jdbc.sql("SELECT no, created_at, snapshot::text AS snapshot FROM question_versions WHERE question_id = ? ORDER BY no DESC").param(id)
                .query((rs, n) -> new Version(rs.getInt("no"), rs.getObject("created_at", OffsetDateTime.class), json.readValue(rs.getString("snapshot"), Text.class))).list();
    }

    /** The topic may have been merged into another one since. */
    @Transactional
    Mine restore(UUID id, UUID tutor, int version, int no) {
        lock(id, tutor);
        Text t = versions(id, tutor).stream().filter(v -> v.no() == no).findFirst().map(Version::question)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Không tìm thấy phiên bản này"));
        UUID topic = jdbc.sql("SELECT coalesce(merged_into, id) FROM topics WHERE id = ?").param(t.topicId()).query(UUID.class).single();
        return edit(id, tutor, version, new Text(t.type(), topic, t.difficulty(), t.content(), t.body(), t.explanation(), t.source(), t.passage(), t.passageFormat()));
    }

    @Transactional
    Mine copy(UUID id, UUID tutor) {
        Mine from = lock(id, tutor);
        UUID copy = insert(tutor, from.subjectCode(), from.levelCode(), from.text(), from.origin());
        shelf.put(Kind.QUESTION, copy, tutor, new Place(from.folderId() == null ? null : from.folderId().toString(), from.tags(), null));
        return get(copy, tutor);
    }

    List<Given> uses(UUID id, UUID tutor) {
        get(id, tutor);
        return jdbc.sql("""
                SELECT e.id AS exam_id, e.title, e.plan_id, e.learner_id, e.snapshot_at AS assigned_at FROM exams e
                WHERE EXISTS (SELECT 1 FROM exam_questions x WHERE x.exam_id = e.id AND x.source_question_id = ?) ORDER BY e.snapshot_at DESC, e.id""").param(id).query(Given.class).list();
    }

    @Transactional
    void trash(UUID id, UUID tutor) {
        owned(id, tutor);
        shelf.trash(Kind.QUESTION, id);
    }

    @Transactional
    Mine takeBack(UUID id, UUID tutor) {
        owned(id, tutor);
        shelf.restore(Kind.QUESTION, id);
        return get(id, tutor);
    }

    @Transactional
    void purge(UUID id, UUID tutor) {
        Shelf.requireInBin(owned(id, tutor).deletedAt());
        purge(id);
    }

    /** Exams have copies of their own. */
    @Transactional
    public void purge(UUID id) {
        if (jdbc.sql("SELECT id FROM questions WHERE id = ? AND owner_tutor_id IS NOT NULL AND deleted_at IS NOT NULL FOR UPDATE").param(id).query(UUID.class).optional().isEmpty()) return;
        List<UUID> used = jdbc.sql("DELETE FROM file_uses WHERE kind = 'QUESTION' AND ref_id = ? RETURNING file_id").param(id).query(UUID.class).list();
        jdbc.sql("DELETE FROM questions WHERE id = ?").param(id).update();
        blobs.purgeUnused(used);
    }

    @Transactional
    public void purgeOld(UUID id) { if (shelf.old(Kind.QUESTION, id)) purge(id); }

    /**
     * Puts questions of a draft into the library, all or none. 409 DUPLICATES names every one the library has in the same words and that decisions says nothing
     * about. The question of the draft is then known to come from the one in the library, so its exams count there, and sending the same again changes nothing.
     */
    @Transactional
    Kept fromDraft(UUID tutor, UUID draft, List<UUID> ids, Place place, Map<UUID, Decision> decisions) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('questions:' || ?, 0))").param(tutor.toString()).query((rs, n) -> 0).list(); // two of these at once would not see each other's
        Draft d = drafts.find(draft, tutor, " FOR UPDATE");
        Set<UUID> wanted = new HashSet<>(ids);
        List<DraftQuestion> chosen = drafts.questions(draft).stream().filter(q -> wanted.contains(q.id())).toList();
        if (chosen.size() < wanted.size()) throw notFound();
        if (chosen.stream().anyMatch(q -> q.body().paper() != null && q.content().isBlank())) {
            throw new ApiException(HttpStatus.CONFLICT, "REGION_MISSING", "Câu trên trang đề phải được khoanh vùng mới lưu vào kho được");
        }
        Map<UUID, Text> texts = new HashMap<>();
        List<Unready> unready = new ArrayList<>();
        for (DraftQuestion q : chosen) {
            Stimulus s = d.layout().stimulus(q.stimulusId());
            Text t = new Text(q.type(), q.topicId(), q.difficulty(), q.content(), q.body(), q.explanation(), "", s == null ? "" : s.content(), s == null ? Format.PLAIN : s.format());
            texts.put(q.id(), t);
            List<String> problems = q.topicId() == null ? List.of("Chưa chọn chủ đề") : !q.reviewed() ? List.of("Bạn chưa đánh dấu đã xem câu này") : unfinished(t);
            if (!problems.isEmpty()) unready.add(new Unready(q.id(), q.position(), problems.getFirst()));
        }
        if (!unready.isEmpty()) throw notReady("còn " + unready.size() + " câu chưa xong", unready);

        Map<UUID, String> keys = new HashMap<>();
        jdbc.sql("SELECT q.id, question_key(q.type, q.content, q.body, coalesce(p.content, '')) AS key FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id " + Drafts.STIMULUS + " WHERE d.id = ?")
                .param(draft).query((rs, n) -> keys.put(rs.getObject("id", UUID.class), rs.getString("key"))).list();
        Map<String, Mine> there = new HashMap<>();
        jdbc.sql(SELECT + " WHERE i.owner_tutor_id = :tutor AND i.deleted_at IS NULL AND i.subject_code = :subject AND i.level_code = :level AND i.text_key IN (:keys) ORDER BY i.created_at, i.id")
                .param("tutor", tutor).param("subject", d.subjectCode()).param("level", d.levelCode()).param("keys", chosen.stream().map(q -> keys.get(q.id())).toList())
                .query(QuestionBody.rows(Mine.class)).list().forEach(m -> there.putIfAbsent(key(m), m));
        Map<String, UUID> first = new HashMap<>();
        List<Duplicate> open = new ArrayList<>();
        for (DraftQuestion q : chosen) {
            Mine old = there.get(keys.get(q.id()));
            UUID same = first.putIfAbsent(keys.get(q.id()), q.id());
            if ((old != null || same != null) && !decisions.containsKey(q.id()) && !(same == null && saved(q, texts.get(q.id()), old))) open.add(new Duplicate(q.id(), q.position(), old, old == null ? same : null));
        }
        if (!open.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "DUPLICATES", open.size() + " câu đã có trong kho. Chọn cách xử lý từng câu", open);

        Map<String, UUID> library = new HashMap<>(); // where each text is by now
        there.forEach((key, m) -> library.put(key, m.id()));
        List<Saved> saved = new ArrayList<>();
        List<Similar> similar = new ArrayList<>();
        for (DraftQuestion q : chosen) {
            String key = keys.get(q.id());
            Text t = texts.get(q.id());
            UUID old = library.get(key), id = old;
            Decision how = old == null ? Decision.KEEP_BOTH : decisions.getOrDefault(q.id(), Decision.KEEP_OLD);
            switch (how) {
                case KEEP_OLD -> {}
                case REPLACE -> write(lock(old, tutor), tutor, t);
                case KEEP_BOTH -> {
                    if (old == null) similar(tutor, d, t).ifPresent(m -> similar.add(new Similar(q.id(), m.id(), m.content())));
                    id = insert(tutor, d.subjectCode(), d.levelCode(), t, q.origin().equals("AI") ? "AI" : "TUTOR");
                    shelf.put(Kind.QUESTION, id, tutor, place);
                    library.putIfAbsent(key, id);
                }
            }
            jdbc.sql("UPDATE draft_questions SET source_question_id = ? WHERE id = ?").params(id, q.id()).update();
            saved.add(new Saved(q.id(), id, how == Decision.KEEP_OLD ? Outcome.KEPT : how == Decision.REPLACE ? Outcome.REPLACED : Outcome.ADDED));
        }
        return new Kept(saved, similar);
    }

    /** Whether it came from here or went here before, and nothing was changed since. */
    private static boolean saved(DraftQuestion q, Text t, Mine old) { return old.id().equals(q.sourceQuestionId()) && t.equals(new Text(old.type(), old.topicId(), old.difficulty(), old.content(), old.body(), old.explanation(), "", old.passage(), old.passageFormat())); }

    private record Near(UUID id, String content) {}

    // shortcut: compares with every question of the topic in Java, move it into an index when a topic has thousands
    private Optional<Near> similar(UUID tutor, Draft d, Text t) {
        return jdbc.sql("SELECT id, content FROM questions WHERE owner_tutor_id = ? AND deleted_at IS NULL AND subject_code = ? AND level_code = ? AND topic_id = ?")
                .params(tutor, d.subjectCode(), d.levelCode(), t.topicId()).query(Near.class).list().stream().filter(n -> DraftRules.similarity(n.content(), t.content()) >= DraftRules.SIMILAR).findFirst();
    }

    private String key(Mine m) { return jdbc.sql("SELECT text_key FROM questions WHERE id = ?").param(m.id()).query(String.class).single(); }

    private UUID insert(UUID tutor, String subject, String level, Text t, String origin) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, type, content, body, passage, passage_format, explanation, source, origin, status, owner_tutor_id, created_by)
                SELECT ?, ?, ?, t.grade, t.id, t.name, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, 'APPROVED', ?, ? FROM topics t WHERE t.id = ?""")
                .params(id, subject, level, t.difficulty(), t.type().name(), t.content(), t.body().json(), t.passage(), t.passageFormat().name(), t.explanation(), t.source(), origin, tutor, tutor, t.topicId()).update();
        sync(id, tutor);
        return id;
    }

    /** now: the locked row, which becomes the last version. */
    private void write(Mine now, UUID tutor, Text t) {
        if (t.equals(now.text())) return;
        jdbc.sql("INSERT INTO question_versions (question_id, no, snapshot) VALUES (?, ?, ?::jsonb)").params(now.id(), now.version(), json.writeValueAsString(now.text())).update();
        jdbc.sql("DELETE FROM question_versions WHERE question_id = ? AND no <= ?").params(now.id(), now.version() - KEPT_VERSIONS).update();
        jdbc.sql("""
                UPDATE questions q SET grade = t.grade, topic_id = t.id, topic = t.name, difficulty = ?, type = ?, content = ?, body = ?::jsonb, passage = ?, passage_format = ?, explanation = ?, source = ?
                FROM topics t WHERE t.id = ? AND q.id = ?""")
                .params(t.difficulty(), t.type().name(), t.content(), t.body().json(), t.passage(), t.passageFormat().name(), t.explanation(), t.source(), t.topicId(), now.id()).update();
        sync(now.id(), tutor);
    }

    /** The pictures of earlier versions stay too, so going back finds them. */
    private void sync(UUID id, UUID tutor) {
        files.sync(Use.QUESTION, id, tutor, jdbc.sql("SELECT content || body || passage || explanation FROM questions WHERE id = :id UNION ALL SELECT snapshot::text FROM question_versions WHERE question_id = :id")
                .param("id", id).query(String.class).list());
    }

    private static List<String> unfinished(Text t) { return DraftRules.unfinished(t.type(), t.content(), t.body(), t.explanation(), t.passage(), t.passageFormat()); }

    Mine get(UUID id, UUID tutor) {
        return jdbc.sql(SELECT + " WHERE i.id = ? AND i.owner_tutor_id = ?").params(id, tutor).query(QuestionBody.rows(Mine.class)).optional().orElseThrow(PrivateQuestions::notFound);
    }

    private Mine owned(UUID id, UUID tutor) {
        jdbc.sql("SELECT id FROM questions WHERE id = ? AND owner_tutor_id = ? FOR UPDATE").params(id, tutor).query(UUID.class).optional().orElseThrow(PrivateQuestions::notFound);
        return get(id, tutor);
    }

    private Mine lock(UUID id, UUID tutor) {
        Mine m = owned(id, tutor);
        if (m.deletedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "QUESTION_IN_TRASH", "Câu hỏi đang ở trong thùng rác. Lấy lại câu rồi mới dùng được");
        return m;
    }

    private static ApiException notReady(String why, Object details) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "QUESTION_NOT_READY", "Chưa lưu vào kho được: " + why, details);
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "QUESTION_NOT_FOUND", "Không tìm thấy câu hỏi"); }
}
