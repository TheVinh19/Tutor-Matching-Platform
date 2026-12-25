package vn.giasu.assessment.drafts;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.web.ApiException;

/**
 * Storage of drafts and their versions. Every change first locks the draft row, then its questions, so an assignment never copies a
 * half-saved draft and two changes never wait for each other.
 */
@Component
public class Drafts {
    public record Draft(UUID id, UUID tutorId, UUID planId, String title, String kind, String subjectCode, String levelCode, Integer grade,
                        String instructions, int durationMinutes, DraftConfig config, int revision, String status, OffsetDateTime createdAt,
                        OffsetDateTime updatedAt) {}
    public record Version(int no, String reason, String note, int questionCount, OffsetDateTime createdAt) {}
    record Snapshot(String title, String kind, Integer grade, String instructions, int durationMinutes, DraftConfig config, List<DraftQuestion> questions) {}

    static final int KEPT_VERSIONS = 30;
    private static final String QUESTIONS = """
            SELECT q.*, t.name AS topic FROM draft_questions q LEFT JOIN topics t ON t.id = q.topic_id
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Drafts(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Draft get(UUID id, UUID tutor) { return find(id, tutor, ""); }

    /** Locks the draft for a change. An archived draft is read-only. */
    public Draft lock(UUID id, UUID tutor) {
        Draft d = find(id, tutor, " FOR UPDATE");
        if (d.status().equals("ARCHIVED")) throw new ApiException(HttpStatus.CONFLICT, "DRAFT_ARCHIVED", "Đề đã lưu trữ. Khôi phục đề rồi mới sửa được");
        return d;
    }

    /** For changes that depend on what the tutor sees now: order, several questions at once, restore, assign. */
    public Draft lock(UUID id, UUID tutor, int revision) { return sameRevision(lock(id, tutor), revision); }

    static Draft sameRevision(Draft d, int revision) {
        if (d.revision() != revision) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_CHANGED", "Đề vừa được sửa ở nơi khác. Tải lại rồi thử lại", Map.of("revision", d.revision()));
        }
        return d;
    }

    /** Includes archived drafts. Somebody else's draft looks like one that does not exist. */
    Draft find(UUID id, UUID tutor, String lock) {
        return jdbc.sql("SELECT * FROM exam_drafts WHERE id = ? AND tutor_id = ?" + lock).params(id, tutor).query((rs, n) -> draft(rs)).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DRAFT_NOT_FOUND", "Không tìm thấy đề"));
    }

    public List<DraftQuestion> questions(UUID draft) {
        return jdbc.sql(QUESTIONS + "WHERE q.draft_id = ? ORDER BY q.position").param(draft).query((rs, n) -> question(rs)).list();
    }

    public DraftQuestion question(UUID draft, UUID id) {
        return jdbc.sql(QUESTIONS + "WHERE q.draft_id = ? AND q.id = ?").params(draft, id).query((rs, n) -> question(rs)).optional().orElseThrow(Drafts::noQuestion);
    }

    static ApiException noQuestion() { return new ApiException(HttpStatus.NOT_FOUND, "QUESTION_NOT_FOUND", "Câu hỏi không còn trong đề"); }

    /** Counts one change of the draft and returns the new revision, which is also the new version of every question changed by it. */
    public int bump(UUID draft) {
        return jdbc.sql("UPDATE exam_drafts SET revision = revision + 1, updated_at = app_now() WHERE id = ? RETURNING revision").param(draft)
                .query(Integer.class).single();
    }

    /** Adds the question at the end, or replaces the one with the same id. */
    public void save(UUID draft, DraftQuestion q, int version) {
        List<String> o = q.options();
        jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, type, max_points, topic_id, difficulty, content, option_a, option_b, option_c, option_d,
                    correct, explanation, version, locked, reviewed, origin, last_changed_by, edited_by_tutor, source_question_id, ai_task_id)
                VALUES (:id, :draft, (SELECT coalesce(max(position), 0) + 1 FROM draft_questions WHERE draft_id = :draft), :type, :points,
                    (SELECT coalesce(merged_into, id) FROM topics WHERE id = :topic), :difficulty, :content, :a, :b, :c, :d, :correct, :explanation,
                    :version, :locked, :reviewed, :origin, :changedBy, :edited, :source, :task)
                ON CONFLICT (id) DO UPDATE SET type = excluded.type, max_points = excluded.max_points, topic_id = excluded.topic_id,
                    difficulty = excluded.difficulty, content = excluded.content, option_a = excluded.option_a, option_b = excluded.option_b,
                    option_c = excluded.option_c, option_d = excluded.option_d, correct = excluded.correct, explanation = excluded.explanation,
                    version = excluded.version, locked = excluded.locked, reviewed = excluded.reviewed, origin = excluded.origin,
                    last_changed_by = excluded.last_changed_by, edited_by_tutor = excluded.edited_by_tutor,
                    source_question_id = excluded.source_question_id, ai_task_id = excluded.ai_task_id""")
                .param("id", q.id()).param("draft", draft).param("type", q.type()).param("points", q.maxPoints()).param("topic", q.topicId())
                .param("difficulty", q.difficulty()).param("content", q.content())
                .param("a", o.isEmpty() ? "" : o.get(0)).param("b", o.isEmpty() ? "" : o.get(1)).param("c", o.isEmpty() ? "" : o.get(2))
                .param("d", o.isEmpty() ? "" : o.get(3)).param("correct", q.correct()).param("explanation", q.explanation()).param("version", version)
                .param("locked", q.locked()).param("reviewed", q.reviewed()).param("origin", q.origin()).param("changedBy", q.lastChangedBy())
                .param("edited", q.editedByTutor()).param("source", q.sourceQuestionId()).param("task", q.aiTaskId()).update();
    }

    /**
     * Copies questions the tutor may use: approved bank questions, and questions of their own drafts and exams, all of the draft's subject
     * and level. A copy remembers the first question it came from and stays "not read" if the original was.
     */
    void copy(Draft d, List<UUID> ids, int version) {
        List<UUID> wanted = List.copyOf(new LinkedHashSet<>(ids));
        if (wanted.isEmpty()) return;
        requireRoom(d.id(), wanted.size());
        int copied = jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, type, max_points, topic_id, difficulty, content, option_a, option_b, option_c, option_d,
                    correct, explanation, version, reviewed, origin, last_changed_by, edited_by_tutor, source_question_id)
                SELECT gen_random_uuid(), :draft, w.n + (SELECT coalesce(max(position), 0) FROM draft_questions WHERE draft_id = :draft),
                       s.type, s.max_points, coalesce(t.merged_into, t.id), s.difficulty, s.content, s.option_a, s.option_b, s.option_c, s.option_d,
                       s.correct, s.explanation, :version, s.reviewed, s.origin, s.last_changed_by, false, s.source
                FROM (
                    SELECT id, 'MULTIPLE_CHOICE' AS type, NULL::numeric AS max_points, topic_id, difficulty, content, option_a, option_b, option_c, option_d,
                           correct, explanation, true AS reviewed, 'BANK' AS origin, 'TUTOR' AS last_changed_by, id AS source
                    FROM questions WHERE status = 'APPROVED' AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)
                      AND subject_code = :subject AND level_code = :level
                    UNION ALL
                    SELECT q.id, q.type, q.max_points, q.topic_id, q.difficulty, q.content, q.option_a, q.option_b, q.option_c, q.option_d,
                           q.correct, q.explanation, q.reviewed, 'REUSED', q.last_changed_by, coalesce(q.source_question_id, q.id)
                    FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id
                    WHERE d.tutor_id = :tutor AND d.subject_code = :subject AND d.level_code = :level
                    UNION ALL
                    SELECT q.id, q.type, q.max_points, q.topic_id, q.difficulty, q.content, coalesce(q.option_a, ''), coalesce(q.option_b, ''),
                           coalesce(q.option_c, ''), coalesce(q.option_d, ''), q.correct, q.explanation, true, 'REUSED', 'TUTOR', coalesce(q.source_question_id, q.id)
                    FROM exam_questions q JOIN exams e ON e.id = q.exam_id
                    WHERE e.tutor_id = :tutor AND e.subject_code = :subject AND e.level_code = :level
                ) s JOIN unnest(ARRAY[:ids]::uuid[]) WITH ORDINALITY w(id, n) ON w.id = s.id LEFT JOIN topics t ON t.id = s.topic_id""")
                .param("draft", d.id()).param("tutor", d.tutorId()).param("subject", d.subjectCode()).param("level", d.levelCode())
                .param("version", version).param("ids", wanted).update();
        if (copied != wanted.size()) throw noQuestion();
    }

    void requireRoom(UUID draft, int more) {
        int now = jdbc.sql("SELECT count(*) FROM draft_questions WHERE draft_id = ?").param(draft).query(Integer.class).single();
        if (now + more > DraftRules.MAX_QUESTIONS) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_FULL", "Đề có tối đa " + DraftRules.MAX_QUESTIONS + " câu, hiện có " + now);
        }
    }

    void delete(UUID draft, Collection<UUID> ids) {
        if (!ids.isEmpty()) jdbc.sql("DELETE FROM draft_questions WHERE draft_id = :draft AND id IN (:ids)").param("draft", draft).param("ids", ids).update();
    }

    /** Numbers the questions 1, 2, 3... in this order. */
    void arrange(UUID draft, List<UUID> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("""
                UPDATE draft_questions q SET position = o.n FROM unnest(ARRAY[:ids]::uuid[]) WITH ORDINALITY o(id, n)
                WHERE q.draft_id = :draft AND q.id = o.id AND q.position <> o.n""")
                .param("ids", ids).param("draft", draft).update();
    }

    public List<Version> versions(UUID draft) {
        return jdbc.sql("""
                SELECT no, reason, note, jsonb_array_length(snapshot -> 'questions') AS question_count, created_at FROM draft_versions
                WHERE draft_id = ? ORDER BY no DESC""").param(draft).query(Version.class).list();
    }

    /** Saves the draft as it is now and drops the oldest versions; one an exam was assigned from is always kept. */
    public UUID saveVersion(Draft d, String reason, String note) {
        UUID id = UUID.randomUUID();
        String snapshot = json.writeValueAsString(new Snapshot(d.title(), d.kind(), d.grade(), d.instructions(), d.durationMinutes(), d.config(), questions(d.id())));
        jdbc.sql("""
                INSERT INTO draft_versions (id, draft_id, no, reason, note, snapshot)
                VALUES (:id, :draft, (SELECT coalesce(max(no), 0) + 1 FROM draft_versions WHERE draft_id = :draft), :reason, :note, :snapshot::jsonb)""")
                .param("id", id).param("draft", d.id()).param("reason", reason).param("note", note).param("snapshot", snapshot).update();
        jdbc.sql("""
                DELETE FROM draft_versions WHERE id IN (SELECT id FROM draft_versions WHERE draft_id = ? AND reason <> 'ASSIGNED'
                    ORDER BY no DESC OFFSET ?)""").params(d.id(), KEPT_VERSIONS).update();
        return id;
    }

    /**
     * Brings back the text, the order and the ids of a saved version; the present state is saved first. Every question gets a new version
     * number, so a save that is still on its way is refused. Text written by AI that differs from the present one must be read again.
     */
    void restore(Draft d, int no) {
        String saved = jdbc.sql("SELECT snapshot::text FROM draft_versions WHERE draft_id = ? AND no = ?").params(d.id(), no).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Không tìm thấy phiên bản này"));
        Snapshot s = json.readValue(saved, Snapshot.class);
        saveVersion(d, "BEFORE_RESTORE", "Trước khi quay lại bản " + no);
        Map<UUID, UUID> merged = new HashMap<>();
        jdbc.sql("SELECT id, merged_into FROM topics WHERE merged_into IS NOT NULL").query((rs, n) ->
                merged.put(rs.getObject("id", UUID.class), rs.getObject("merged_into", UUID.class))).list();
        Map<UUID, DraftQuestion> now = questions(d.id()).stream().collect(Collectors.toMap(DraftQuestion::id, Function.identity()));
        List<UUID> ids = s.questions().stream().map(DraftQuestion::id).toList();
        delete(d.id(), now.keySet().stream().filter(id -> !ids.contains(id)).toList());
        int version = bump(d.id());
        for (DraftQuestion old : s.questions()) {
            UUID topic = merged.getOrDefault(old.topicId(), old.topicId());
            DraftQuestion present = now.get(old.id());
            DraftQuestion back = new DraftQuestion(old.id(), old.position(), old.type(), old.maxPoints(), topic, old.topic(), old.difficulty(), old.content(),
                    old.options(), old.correct(), old.explanation(), version, old.locked(), old.reviewed() && !old.lastChangedBy().equals("AI"),
                    old.origin(), old.lastChangedBy(), old.sourceQuestionId(), old.aiTaskId(), old.editedByTutor());
            if (present != null && present.sameText(back)) back = back.read(present.reviewed());
            save(d.id(), back, version);
        }
        arrange(d.id(), ids);
        settings(d.id(), d.planId(), s.title(), s.kind(), s.grade(), s.instructions(), s.durationMinutes(), s.config(), d.status());
    }

    void settings(UUID draft, UUID planId, String title, String kind, Integer grade, String instructions, int durationMinutes, DraftConfig config, String status) {
        jdbc.sql("""
                UPDATE exam_drafts SET plan_id = ?, title = ?, kind = ?, grade = ?, instructions = ?, duration_minutes = ?, config = ?::jsonb, status = ?
                WHERE id = ?""")
                .params(planId, title, kind, grade, instructions, durationMinutes, json.writeValueAsString(config), status, draft).update();
    }

    private Draft draft(ResultSet rs) throws SQLException {
        return new Draft(rs.getObject("id", UUID.class), rs.getObject("tutor_id", UUID.class), rs.getObject("plan_id", UUID.class), rs.getString("title"),
                rs.getString("kind"), rs.getString("subject_code"), rs.getString("level_code"), rs.getObject("grade", Integer.class),
                rs.getString("instructions"), rs.getInt("duration_minutes"), json.readValue(rs.getString("config"), DraftConfig.class),
                rs.getInt("revision"), rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class));
    }

    private static DraftQuestion question(ResultSet rs) throws SQLException {
        boolean essay = rs.getString("type").equals("ESSAY");
        BigDecimal points = rs.getBigDecimal("max_points");
        return new DraftQuestion(rs.getObject("id", UUID.class), rs.getInt("position"), rs.getString("type"), points == null ? null : points.doubleValue(),
                rs.getObject("topic_id", UUID.class), rs.getString("topic"), rs.getInt("difficulty"), rs.getString("content"),
                essay ? List.of() : List.of(rs.getString("option_a"), rs.getString("option_b"), rs.getString("option_c"), rs.getString("option_d")),
                rs.getString("correct"), rs.getString("explanation"), rs.getInt("version"), rs.getBoolean("locked"), rs.getBoolean("reviewed"),
                rs.getString("origin"), rs.getString("last_changed_by"), rs.getObject("source_question_id", UUID.class), rs.getObject("ai_task_id", UUID.class),
                rs.getBoolean("edited_by_tutor"));
    }
}
