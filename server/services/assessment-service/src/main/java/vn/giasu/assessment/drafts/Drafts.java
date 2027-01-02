package vn.giasu.assessment.drafts;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.exams.Layout.Place;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Paper;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.ContentFiles;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/**
 * Storage of drafts and their versions. Every change first locks the draft row, then its questions, so an assignment never copies a
 * half-saved draft and two changes never wait for each other.
 */
@Component
public class Drafts {
    public record Draft(UUID id, UUID tutorId, UUID planId, String title, String kind, String subjectCode, String levelCode, Integer grade,
                        String instructions, int durationMinutes, DraftConfig config, Layout layout, Paper paper, int revision, String status, OffsetDateTime createdAt,
                        OffsetDateTime updatedAt, OffsetDateTime deletedAt) {}
    public record Version(int no, String reason, String note, int questionCount, OffsetDateTime createdAt) {}
    record Snapshot(String title, String kind, Integer grade, String instructions, int durationMinutes, DraftConfig config, Layout layout, Paper paper, List<DraftQuestion> questions) {}
    private record Passage(UUID id, String content, Format format) {}

    static final int KEPT_VERSIONS = 30;
    private static final String QUESTIONS = """
            SELECT q.*, t.name AS topic FROM draft_questions q LEFT JOIN topics t ON t.id = q.topic_id
            """;

    /** SQL: p, the shared text of question q of draft d. */
    public static final String STIMULUS = "LEFT JOIN LATERAL (SELECT s ->> 'content' AS content, s ->> 'format' AS format FROM jsonb_array_elements(d.layout -> 'stimuli') s"
            + " WHERE (s ->> 'id')::uuid = q.stimulus_id) p ON true";
    /** What a tutor may put into a draft. passage: the text a question shares with others, wherever it is kept. */
    private static final String USABLE = """
                    SELECT id, type, CASE WHEN type = 'ESSAY' THEN (SELECT sum((c ->> 'points')::numeric) FROM jsonb_array_elements(body -> 'rubric') c) END AS max_points, topic_id, difficulty, content, body, explanation, true AS reviewed, 'BANK' AS origin, 'TUTOR' AS last_changed_by, id AS source,
                        NULL::uuid AS section_id, NULL::uuid AS stimulus_id, false AS pinned, passage, passage_format, '{}'::text[] AS problems
                    FROM questions WHERE status = 'APPROVED' AND deleted_at IS NULL AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)
                      AND subject_code = :subject AND level_code = :level
                    UNION ALL
                    SELECT q.id, q.type, q.max_points, q.topic_id, q.difficulty, q.content, q.body, q.explanation, q.reviewed, 'REUSED', q.last_changed_by, coalesce(q.source_question_id, q.id),
                        q.section_id, q.stimulus_id, q.pinned, coalesce(p.content, ''), coalesce(p.format, 'PLAIN'), q.problems
                    FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id
                    """ + STIMULUS + """

                    WHERE d.tutor_id = :tutor AND d.subject_code = :subject AND d.level_code = :level
                    UNION ALL
                    SELECT q.id, q.type, q.max_points, q.topic_id, q.difficulty, q.content, q.body, q.explanation, true, 'REUSED', 'TUTOR', coalesce(q.source_question_id, q.id),
                        q.section_id, q.stimulus_id, q.pinned, q.passage, q.passage_format, '{}'::text[]
                    FROM exam_questions q JOIN exams e ON e.id = q.exam_id
                    WHERE e.tutor_id = :tutor AND e.subject_code = :subject AND e.level_code = :level""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ContentFiles files;

    Drafts(JdbcClient jdbc, JsonMapper json, ContentFiles files) {
        this.files = files;
        this.jdbc = jdbc;
        this.json = json;
    }

    public Draft get(UUID id, UUID tutor) { return find(id, tutor, ""); }

    /** Locks the draft for a change. An archived draft is read-only, and so is one in the bin. */
    public Draft lock(UUID id, UUID tutor) {
        Draft d = live(find(id, tutor, " FOR UPDATE"));
        if (d.status().equals("ARCHIVED")) throw new ApiException(HttpStatus.CONFLICT, "DRAFT_ARCHIVED", "Đề đã lưu trữ. Khôi phục đề rồi mới sửa được");
        return d;
    }

    /** For changes that depend on what the tutor sees now: order, several questions at once, restore, assign. */
    public Draft lock(UUID id, UUID tutor, int revision) { return sameRevision(lock(id, tutor), revision); }

    static Draft live(Draft d) {
        if (d.deletedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "DRAFT_IN_TRASH", "Đề đang ở trong thùng rác. Lấy lại đề rồi mới dùng được");
        return d;
    }

    static Draft sameRevision(Draft d, int revision) {
        if (d.revision() != revision) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_CHANGED", "Đề vừa được sửa ở nơi khác. Tải lại rồi thử lại", Map.of("revision", d.revision()));
        }
        return d;
    }

    /** Includes archived drafts and those in the bin, not one that was purged. Somebody else's draft looks like one that does not exist. */
    public Draft find(UUID id, UUID tutor, String lock) {
        return jdbc.sql("SELECT * FROM exam_drafts WHERE id = ? AND tutor_id = ? AND (deleted_at IS NULL OR deleted_with IS NOT NULL)" + lock).params(id, tutor).query((rs, n) -> draft(rs)).optional()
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

    /** To be called last by every change that may bring a picture. Those of saved versions stay too, so going back finds them. */
    public void syncFiles(Draft d) {
        files.sync(Use.EXAM_DRAFT, d.id(), d.tutorId(), jdbc.sql("""
                SELECT content || body || explanation FROM draft_questions WHERE draft_id = :draft
                UNION ALL SELECT '(file:' || (p ->> 'fileId') || ')' FROM exam_drafts, jsonb_array_elements(paper -> 'pages') p WHERE id = :draft
                UNION ALL SELECT '(file:' || (p ->> 'fileId') || ')' FROM draft_versions, jsonb_path_query(snapshot, '$.paper.pages[*]') p WHERE draft_id = :draft
                UNION ALL SELECT layout::text FROM exam_drafts WHERE id = :draft AND layout IS NOT NULL
                UNION ALL SELECT snapshot::text FROM draft_versions WHERE draft_id = :draft AND strpos(snapshot::text, '(file:') > 0""").param("draft", d.id()).query(String.class).list());
    }

    /** The pictures are copied with the exam: those of the explanations apart, because they open later. */
    void examFiles(UUID exam, UUID tutor) {
        List<String> shown = jdbc.sql("""
                SELECT '(file:' || (p ->> 'fileId') || ')' FROM exams, jsonb_array_elements(paper -> 'pages') p WHERE id = :exam
                UNION ALL SELECT content || body || passage FROM exam_questions WHERE exam_id = :exam""").param("exam", exam).query(String.class).list();
        files.sync(Use.EXAM, exam, tutor, shown);
        Set<UUID> there = shown.stream().flatMap(t -> RichText.files(t).stream()).collect(Collectors.toSet());
        files.sync(Use.EXAM_SOLUTION, exam, tutor, jdbc.sql("SELECT explanation FROM exam_questions WHERE exam_id = ?").param(exam).query(String.class).list().stream()
                .flatMap(t -> RichText.files(t).stream()).filter(f -> !there.contains(f)).map(f -> "(file:" + f + ")").toList());
    }

    List<DraftRules.Issue> check(Draft d, List<DraftQuestion> questions, boolean shuffle) {
        List<DraftRules.Issue> issues = DraftRules.check(questions, d.layout(), shuffle, files.broken(Use.EXAM_DRAFT, d.id()), d.paper());
        jdbc.sql("""
                SELECT DISTINCT f.name FROM exam_imports i JOIN file_uses u ON u.kind = 'IMPORT' AND u.ref_id = i.id JOIN files f ON f.id = u.file_id
                WHERE i.draft_id = ? AND EXISTS (SELECT 1 FROM files x JOIN file_uses v ON v.file_id = x.id AND v.kind = 'VERSION' JOIN material_shares s ON s.version_id = v.ref_id
                                                 WHERE x.owner_id = f.owner_id AND x.sha256 = f.sha256 AND s.revoked_at IS NULL)""").param(d.id()).query(String.class).list()
                .forEach(name -> issues.add(new DraftRules.Issue(null, null, DraftRules.Level.WARNING, "SOURCE_SHARED", "Tệp đề gốc \"" + name + "\" đang được chia sẻ trong học liệu, học sinh có thể thấy đáp án")));
        return issues;
    }

    // ---- exams on pages ----

    void savePaper(UUID draft, Paper paper) { jdbc.sql("UPDATE exam_drafts SET paper = ?::jsonb WHERE id = ?").params(paper == null ? null : paper.json(), draft).update(); }

    /**
     * New pages. replaces: for a page drawn again, the file it had before. Questions stay on their page wherever it goes. One whose page was drawn again
     * loses its own picture, because that may still show what is hidden on the page now; the place is kept, so the browser can cut it out again.
     */
    void pages(Draft d, List<UUID> files, Map<UUID, UUID> replaces) {
        List<DraftQuestion> questions = questions(d.id());
        if (questions.stream().anyMatch(q -> q.body().paper() == null) || jdbc.sql("SELECT EXISTS (SELECT 1 FROM exam_imports WHERE draft_id = ?)").param(d.id()).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "PAPER_NEEDS_EMPTY", "Chỉ đề mới, chưa có câu soạn sẵn, mới làm trên trang đề được. Tạo đề mới rồi thêm trang");
        }
        Set<UUID> wanted = new HashSet<>(files);
        if (wanted.size() < files.size()) throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_TWICE", "Một trang bị chọn hai lần");
        Set<UUID> before = d.paper() == null ? Set.of() : Set.copyOf(d.paper().files());
        List<UUID> added = files.stream().filter(f -> !before.contains(f)).toList();
        if (!added.isEmpty()) {
            List<String> kinds = jdbc.sql("SELECT mime FROM files WHERE id IN (:ids) AND owner_id = :tutor AND purged_at IS NULL").param("ids", added).param("tutor", d.tutorId()).query(String.class).list();
            if (kinds.size() < added.size()) throw PrivateFile.notFound();
            if (!Set.of("image/jpeg", "image/png").containsAll(kinds)) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Trang đề phải là ảnh JPEG hoặc PNG");
        }
        Map<UUID, UUID> drawnAgain = new HashMap<>();
        replaces.forEach((file, old) -> drawnAgain.put(old, file));
        Paper next = files.isEmpty() ? null : new Paper(files.stream().map(Paper.Page::new).toList(), d.paper() != null && d.paper().files().equals(files) ? d.paper().checkedAt() : null);
        int version = bump(d.id());
        for (DraftQuestion q : questions) {
            QuestionBody.Paper at = q.body().paper();
            boolean again = !wanted.contains(at.fileId());
            UUID file = again ? drawnAgain.get(at.fileId()) : at.fileId();
            if (next == null || next.page(file) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "PAGE_IN_USE", "Trang " + at.page() + " còn câu " + at.no() + ". Chuyển câu sang trang khác hoặc xóa câu trước");
            }
            DraftQuestion moved = q.with(again ? "" : q.content(), q.body().at(new QuestionBody.Paper(file, next.page(file), at.no(), at.box())));
            if (!moved.sameText(q)) save(d.id(), moved, version);
        }
        savePaper(d.id(), next);
        syncFiles(d);
    }

    static Paper requirePaper(Draft d) {
        if (d.paper() == null) throw new ApiException(HttpStatus.CONFLICT, "NO_PAPER", "Đề này chưa có trang đề");
        return d.paper();
    }

    /** Adds the question at the end, in the last section unless it names one, or replaces the one with the same id. */
    public void save(UUID draft, DraftQuestion q, int version) {
        jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, type, max_points, topic_id, difficulty, content, body, explanation, version, locked, reviewed, origin, last_changed_by, edited_by_tutor, source_question_id, ai_task_id,
                    section_id, stimulus_id, pinned, problems)
                VALUES (:id, :draft, (SELECT coalesce(max(position), 0) + 1 FROM draft_questions WHERE draft_id = :draft), :type, :points,
                    (SELECT coalesce(merged_into, id) FROM topics WHERE id = :topic), :difficulty, :content, :body::jsonb, :explanation,
                    :version, :locked, :reviewed, :origin, :changedBy, :edited, :source, :task,
                    coalesce(cast(:section AS uuid), (SELECT (layout -> 'sections' -> -1 ->> 'id')::uuid FROM exam_drafts WHERE id = :draft)), :stimulus, :pinned, cast(:problems AS text[]))
                ON CONFLICT (id) DO UPDATE SET type = excluded.type, max_points = excluded.max_points, topic_id = excluded.topic_id,
                    difficulty = excluded.difficulty, content = excluded.content, body = excluded.body, explanation = excluded.explanation,
                    version = excluded.version, locked = excluded.locked, reviewed = excluded.reviewed, origin = excluded.origin,
                    last_changed_by = excluded.last_changed_by, edited_by_tutor = excluded.edited_by_tutor,
                    source_question_id = excluded.source_question_id, ai_task_id = excluded.ai_task_id,
                    section_id = excluded.section_id, stimulus_id = excluded.stimulus_id, pinned = excluded.pinned, problems = excluded.problems""")
                .param("id", q.id()).param("draft", draft).param("type", q.type().name()).param("points", q.maxPoints()).param("topic", q.topicId())
                .param("difficulty", q.difficulty()).param("content", q.content())
                .param("body", q.body().json()).param("explanation", q.explanation()).param("version", version)
                .param("locked", q.locked()).param("reviewed", q.reviewed()).param("origin", q.origin()).param("changedBy", q.lastChangedBy())
                .param("edited", q.editedByTutor()).param("source", q.sourceQuestionId()).param("task", q.aiTaskId())
                .param("section", q.sectionId()).param("stimulus", q.stimulusId()).param("pinned", q.pinned()).param("problems", "{" + String.join(",", q.problems()) + "}").update();
    }

    /**
     * Copies questions the tutor may use: approved bank questions, and questions of their own drafts and exams, all of the draft's subject
     * and level. A copy remembers the first question it came from and stays "not read" if the original was. whole: the layout was copied before, so
     * every question keeps its place in it; else they go into the last section, and a text they share with others comes along.
     */
    void copy(Draft d, List<UUID> ids, int version, boolean whole) {
        List<UUID> wanted = List.copyOf(new LinkedHashSet<>(ids));
        if (wanted.isEmpty()) return;
        if (!whole) {
            requireRoom(d.id(), wanted.size());
            if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM (" + USABLE + ") s WHERE id IN (:ids) AND jsonb_typeof(body -> 'paper') = 'object' AND btrim(content) = '')").param("tutor", d.tutorId())
                    .param("subject", d.subjectCode()).param("level", d.levelCode()).param("ids", wanted).query(Boolean.class).single()) {
                throw new ApiException(HttpStatus.CONFLICT, "REGION_MISSING", "Câu trên trang đề phải được khoanh vùng mới dùng riêng được");
            }
        }
        UUID[] stimuli = whole ? new UUID[wanted.size()] : passages(d, wanted);
        int copied = jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, type, max_points, topic_id, difficulty, content, body, explanation, version, reviewed, origin, last_changed_by, edited_by_tutor, source_question_id,
                    section_id, stimulus_id, pinned, problems)
                SELECT gen_random_uuid(), :draft, w.n + (SELECT coalesce(max(position), 0) FROM draft_questions WHERE draft_id = :draft),
                       s.type, s.max_points, coalesce(t.merged_into, t.id), s.difficulty, s.content, s.body, s.explanation, :version, s.reviewed, s.origin, s.last_changed_by, false, s.source,
                       coalesce(CASE WHEN :whole THEN s.section_id END, (SELECT (layout -> 'sections' -> -1 ->> 'id')::uuid FROM exam_drafts WHERE id = :draft)), coalesce(w.stimulus, CASE WHEN :whole THEN s.stimulus_id END), s.pinned, s.problems
                FROM (""" + USABLE + """
                ) s JOIN unnest(ARRAY[:ids]::uuid[], ARRAY[:stimuli]::uuid[]) WITH ORDINALITY w(id, stimulus, n) ON w.id = s.id LEFT JOIN topics t ON t.id = s.topic_id""")
                .param("draft", d.id()).param("tutor", d.tutorId()).param("subject", d.subjectCode()).param("level", d.levelCode())
                .param("version", version).param("ids", wanted).param("stimuli", Arrays.asList(stimuli)).param("whole", whole).update();
        if (copied != wanted.size()) throw noQuestion();
        if (!whole) arrange(d.id(), questions(d.id()).stream().map(DraftQuestion::id).toList());
    }

    /** The text that goes with each of these questions, as a shared text of the last section of the draft; one that is there already is used again. */
    private UUID[] passages(Draft d, List<UUID> ids) {
        Map<UUID, Passage> texts = jdbc.sql("SELECT id, passage AS content, passage_format AS format FROM (" + USABLE + ") s WHERE passage <> '' AND id IN (:ids)")
                .param("tutor", d.tutorId()).param("subject", d.subjectCode()).param("level", d.levelCode()).param("ids", ids).query(Passage.class).list().stream()
                .collect(Collectors.toMap(Passage::id, Function.identity()));
        UUID[] found = new UUID[ids.size()];
        if (texts.isEmpty()) return found;
        Layout now = layout(d.id());
        UUID section = now.sections().getLast().id();
        List<Stimulus> stimuli = new ArrayList<>(now.stimuli());
        for (int i = 0; i < found.length; i++) {
            Passage text = texts.get(ids.get(i));
            if (text == null) continue;
            found[i] = stimuli.stream().filter(s -> Objects.equals(s.sectionId(), section) && s.format() == text.format() && s.content().equals(text.content()))
                    .findFirst().map(Stimulus::id).orElseGet(() -> {
                        UUID id = UUID.randomUUID();
                        stimuli.add(new Stimulus(id, section, text.format(), text.content()));
                        return id;
                    });
        }
        saveLayout(d.id(), now.with(stimuli));
        return found;
    }

    Layout layout(UUID draft) {
        return Layout.of(jdbc.sql("SELECT layout::text FROM exam_drafts WHERE id = ?").param(draft).query((rs, n) -> Optional.ofNullable(rs.getString(1))).single().orElse(null));
    }

    public void saveLayout(UUID draft, Layout layout) { jdbc.sql("UPDATE exam_drafts SET layout = ?::jsonb WHERE id = ?").params(layout.json(), draft).update(); }

    /** New sections and shared texts. A question whose section is gone goes to the first one; one whose text is gone stays without it. */
    void arrange(Draft d, Layout next) {
        List<Place> places = questions(d.id()).stream().map(q -> {
            Stimulus text = next.stimulus(q.stimulusId());
            UUID section = d.layout().sections().get(d.layout().indexOf(q.sectionId())).id();
            return new Place(q.id(), text != null ? text.sectionId() : section != null && next.has(section) ? section : next.sections().getFirst().id(),
                    text == null ? null : text.id());
        }).toList();
        saveLayout(d.id(), next);
        place(d.id(), places);
        arrange(d.id(), places.stream().map(Place::id).toList());
    }

    void place(UUID draft, List<Place> places) {
        for (Place p : places) {
            jdbc.sql("UPDATE draft_questions SET section_id = ?, stimulus_id = ? WHERE draft_id = ? AND id = ?").params(p.sectionId(), p.stimulusId(), draft, p.id()).update();
        }
    }

    /** For questions that are not on the pages of an exam, which has no room for any. */
    public void requireRoom(UUID draft, int more) {
        if (more > 0 && jdbc.sql("SELECT paper IS NOT NULL FROM exam_drafts WHERE id = ?").param(draft).query(Boolean.class).single()) {
            throw Paper.fixed("Đề làm trên trang đề chỉ có các câu in trên trang. Thêm câu ở phiếu trả lời");
        }
        requireSpace(draft, more);
    }

    void requireSpace(UUID draft, int more) {
        int now = jdbc.sql("SELECT count(*) FROM draft_questions WHERE draft_id = ?").param(draft).query(Integer.class).single();
        if (now + more > DraftRules.MAX_QUESTIONS) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_FULL", "Đề có tối đa " + DraftRules.MAX_QUESTIONS + " câu, hiện có " + now);
        }
    }

    public void delete(UUID draft, Collection<UUID> ids) {
        if (!ids.isEmpty()) jdbc.sql("DELETE FROM draft_questions WHERE draft_id = :draft AND id IN (:ids)").param("draft", draft).param("ids", ids).update();
    }

    /** Numbers the questions 1, 2, 3... in this order, section by section. */
    public void arrange(UUID draft, List<UUID> order) {
        if (order.isEmpty()) return;
        Map<UUID, Place> places = questions(draft).stream().map(DraftQuestion::place).collect(Collectors.toMap(Place::id, Function.identity()));
        List<UUID> ids = layout(draft).tidy(order.stream().map(places::get).filter(Objects::nonNull).toList()).stream().map(Place::id).toList();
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
        String snapshot = json.writeValueAsString(new Snapshot(d.title(), d.kind(), d.grade(), d.instructions(), d.durationMinutes(), d.config(), layout(d.id()), d.paper(), questions(d.id())));
        jdbc.sql("""
                INSERT INTO draft_versions (id, draft_id, no, reason, note, snapshot)
                VALUES (:id, :draft, (SELECT coalesce(max(no), 0) + 1 FROM draft_versions WHERE draft_id = :draft), :reason, :note, :snapshot::jsonb)""")
                .param("id", id).param("draft", d.id()).param("reason", reason).param("note", note).param("snapshot", snapshot).update();
        jdbc.sql("""
                DELETE FROM draft_versions WHERE id IN (SELECT id FROM draft_versions WHERE draft_id = ? AND reason <> 'ASSIGNED'
                    ORDER BY no DESC OFFSET ?)""").params(d.id(), KEPT_VERSIONS).update();
        syncFiles(d);
        return id;
    }

    /**
     * Brings back the text, the order and the ids of a saved version; the present state is saved first. Every question gets a new version
     * number, so a save that is still on its way is refused. Text written by AI that differs from the present one must be read again.
     */
    void restore(Draft d, int no) {
        String saved = jdbc.sql("SELECT snapshot::text FROM draft_versions WHERE draft_id = ? AND no = ?").params(d.id(), no).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Không tìm thấy phiên bản này"));
        JsonNode read = json.readTree(saved);
        read.path("questions").forEach(q -> {
            QuestionBody.upgrade(q);
            if (!q.has("pinned")) ((ObjectNode) q).put("pinned", false);
        });
        Snapshot s = json.treeToValue(read, Snapshot.class);
        saveVersion(d, "BEFORE_RESTORE", "Trước khi quay lại bản " + no);
        Map<UUID, UUID> merged = new HashMap<>();
        jdbc.sql("SELECT id, merged_into FROM topics WHERE merged_into IS NOT NULL").query((rs, n) ->
                merged.put(rs.getObject("id", UUID.class), rs.getObject("merged_into", UUID.class))).list();
        Map<UUID, DraftQuestion> now = questions(d.id()).stream().collect(Collectors.toMap(DraftQuestion::id, Function.identity()));
        List<UUID> ids = s.questions().stream().map(DraftQuestion::id).toList();
        delete(d.id(), now.keySet().stream().filter(id -> !ids.contains(id)).toList());
        int version = bump(d.id());
        saveLayout(d.id(), s.layout() == null ? Layout.DEFAULT : s.layout());
        boolean samePages = s.paper() != null && d.paper() != null && s.paper().files().equals(d.paper().files());
        savePaper(d.id(), samePages ? d.paper() : s.paper() == null ? null : new Paper(s.paper().pages(), null));
        for (DraftQuestion old : s.questions()) {
            UUID topic = merged.getOrDefault(old.topicId(), old.topicId());
            DraftQuestion present = now.get(old.id());
            DraftQuestion back = new DraftQuestion(old.id(), old.position(), old.type(), old.maxPoints(), topic, old.topic(), old.difficulty(), old.content(),
                    old.body(), old.explanation(), version, old.locked(), old.reviewed() && !old.lastChangedBy().equals("AI"),
                    old.origin(), old.lastChangedBy(), old.sourceQuestionId(), old.aiTaskId(), old.editedByTutor(),
                    old.sectionId(), old.stimulusId(), old.pinned(), old.problems());
            if (present != null && present.sameText(back)) back = back.settled(present.problems()).read(present.reviewed());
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
                rs.getString("instructions"), rs.getInt("duration_minutes"), json.readValue(rs.getString("config"), DraftConfig.class), Layout.of(rs.getString("layout")), Paper.of(rs.getString("paper")),
                rs.getInt("revision"), rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class), rs.getObject("deleted_at", OffsetDateTime.class));
    }

    private static DraftQuestion question(ResultSet rs) throws SQLException {
        BigDecimal points = rs.getBigDecimal("max_points");
        return new DraftQuestion(rs.getObject("id", UUID.class), rs.getInt("position"), QuestionType.valueOf(rs.getString("type")), points == null ? null : points.doubleValue(),
                rs.getObject("topic_id", UUID.class), rs.getString("topic"), rs.getInt("difficulty"), rs.getString("content"),
                QuestionBody.of(rs.getString("body")), rs.getString("explanation"), rs.getInt("version"), rs.getBoolean("locked"), rs.getBoolean("reviewed"),
                rs.getString("origin"), rs.getString("last_changed_by"), rs.getObject("source_question_id", UUID.class), rs.getObject("ai_task_id", UUID.class),
                rs.getBoolean("edited_by_tutor"), rs.getObject("section_id", UUID.class), rs.getObject("stimulus_id", UUID.class), rs.getBoolean("pinned"),
                List.of((String[]) rs.getArray("problems").getArray()));
    }
}
