package vn.giasu.assessment.imports;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.drafts.DraftQuestion;
import vn.giasu.assessment.drafts.DraftRules;
import vn.giasu.assessment.drafts.Drafts;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.imports.Block.Picture;
import vn.giasu.assessment.imports.Parsed.KeyTable;
import vn.giasu.assessment.imports.Parsed.Leftover;
import vn.giasu.assessment.imports.Parsed.Question;
import vn.giasu.assessment.imports.Parsed.Source;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/**
 * Exams read from files into drafts. The file is read after the caller's commit, two at a time; the questions go into the draft by themselves only while
 * nobody has touched it, and else the tutor chooses. Locks: the draft, then the import.
 */
@Component
class Imports {
    enum Kind { DOCX, PAGES }
    enum Change { ADDED, CHANGED, REMOVED, DELETED }

    record ReadState(int no, String status, boolean waiting, String errorCode, String message) {}
    /** Where a question of the draft stands in the file. refs: what the table of keys calls it. suggested: an answer the tutor may accept. */
    record Origin(UUID questionId, List<String> refs, List<String> blocks, String suggested, List<Source> answerFrom) {}
    /** read: the last one. missing: numbers of the file that no question has. blocks and the rest: of the reading that is in the draft. pending: the last one waits for the tutor's choice. shared: learners can read the file itself. */
    record View(UUID id, UUID draftId, Kind kind, List<UsedFile> files, boolean shared, ReadState read, Integer appliedNo, boolean pending, List<Block> blocks, List<Origin> questions,
                List<Leftover> leftovers, KeyTable keyTable, List<Integer> missing) {}
    /** key: what to accept it by; a new question may have the ref that a removed one had. edited: the tutor changed the question of the draft. chosen: what happens unless the tutor says otherwise. position: in the draft. */
    record Difference(String key, Change change, boolean edited, boolean chosen, Integer position, Question before, Question after) {}
    record Changes(int readNo, int revision, List<Difference> items) {}

    private record Import(UUID id, UUID tutorId, UUID draftId, Kind kind, UUID topicId, Integer appliedNo) {}
    private record Reading(int no, String status, int draftRevision, List<Block> blocks, Parsed parsed) {}
    private record Row(UUID questionId, List<String> refs, List<String> blocks, String suggested) {}

    private static final Logger log = LoggerFactory.getLogger(Imports.class);
    private static final String FAIL_OVERDUE = """
            UPDATE exam_import_reads SET status = 'FAILED', error_code = 'READ_TIMEOUT', message = 'Đọc tệp lâu quá nên đã dừng. Bạn thử lại nhé'
            WHERE status = 'READING' AND (started_at < clock_timestamp() - interval '5 minutes' OR started_at IS NULL AND created_at < clock_timestamp() - interval '15 minutes')""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Blobs blobs;
    private final Drafts drafts;
    private final Topics topics;
    private final TransactionTemplate tx;
    private final TransactionTemplate snapshot; // everything as it was at one moment
    private final ExecutorService pool = Executors.newFixedThreadPool(2); // a file is in memory as a whole

    Imports(JdbcClient jdbc, JsonMapper json, Blobs blobs, Drafts drafts, Topics topics, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.json = json;
        this.blobs = blobs;
        this.drafts = drafts;
        this.topics = topics;
        this.tx = new TransactionTemplate(txManager);
        this.snapshot = new TransactionTemplate(txManager);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setReadOnly(true);
    }

    /** blocks: what the browser read from the pages; a Word file is read here. */
    @Transactional
    public UUID create(UUID tutor, UUID clientRequestId, List<UUID> files, Kind kind, String subject, String level, UUID topicId, List<Block> blocks) {
        Optional<UUID> before = jdbc.sql("SELECT id FROM exam_imports WHERE tutor_id = ? AND client_request_id = ?").params(tutor, clientRequestId).query(UUID.class).optional();
        if (before.isPresent()) return before.get();
        if (topicId != null) topics.require(topicId, subject, level);
        UUID id = UUID.randomUUID(), draft = UUID.randomUUID();
        blobs.use(tutor, Use.IMPORT, id, files.stream().map(f -> new FileRef(f, null)).toList());
        List<UsedFile> used = blobs.list(Use.IMPORT, id);
        if (kind == Kind.DOCX ? used.size() != 1 || !used.getFirst().name().toLowerCase().endsWith(".docx") : !used.stream().allMatch(f -> f.mime().equals("application/pdf") || f.mime().startsWith("image/"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMPORT_FILES", kind == Kind.DOCX ? "Chọn đúng một tệp .docx" : "Chỉ nhận PDF, JPG hoặc PNG");
        }
        String title = used.getFirst().name().replaceAll("\\.[A-Za-z]{2,5}$", "").strip();
        jdbc.sql("INSERT INTO exam_drafts (id, tutor_id, title, kind, subject_code, level_code, duration_minutes) VALUES (?, ?, left(?, 200), 'PERIODIC', ?, ?, 45)")
                .params(draft, tutor, title.isEmpty() ? "Đề nhập từ tệp" : title, subject, level).update();
        int added = jdbc.sql("INSERT INTO exam_imports (id, tutor_id, client_request_id, draft_id, kind, topic_id) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (tutor_id, client_request_id) DO NOTHING")
                .params(id, tutor, clientRequestId, draft, kind.name(), topicId).update();
        if (added == 0) throw new ApiException(HttpStatus.CONFLICT, "IMPORT_RUNNING", "Tệp này đang được nhập. Chờ vài giây rồi tải lại trang"); // the same click twice at the same moment
        start(id, 1, 1, blocks);
        return id;
    }

    /** Reads the files again. One that is still being read is given up. */
    @Transactional
    public void retry(UUID id, UUID tutor, List<Block> blocks) {
        Import i = find(id, tutor, " FOR UPDATE");
        if (i.kind() == Kind.PAGES && blocks == null) throw new ApiException(HttpStatus.BAD_REQUEST, "BLOCKS_REQUIRED", "Đọc lại các trang trước khi gửi");
        if (blobs.list(Use.IMPORT, id).stream().anyMatch(UsedFile::purged)) throw PrivateFile.purged();
        jdbc.sql("UPDATE exam_import_reads SET status = 'FAILED', error_code = 'SUPERSEDED', message = 'Đã bắt đầu một lần đọc khác' WHERE import_id = ? AND status = 'READING'").param(id).update();
        start(id, last(id).no() + 1, drafts.get(i.draftId(), tutor).revision(), blocks);
    }

    private void start(UUID id, int no, int revision, List<Block> blocks) {
        jdbc.sql("INSERT INTO exam_import_reads (import_id, no, draft_revision, blocks) VALUES (?, ?, ?, cast(? AS jsonb))")
                .params(id, no, revision, blocks == null ? null : json.writeValueAsString(blocks)).update();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { pool.execute(() -> read(id, no)); }
        });
    }

    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void failOverdue() { jdbc.sql(FAIL_OVERDUE).update(); }

    // ---- reading ----

    private void read(UUID id, int no) {
        try {
            if (jdbc.sql("UPDATE exam_import_reads SET started_at = clock_timestamp() WHERE import_id = ? AND no = ? AND status = 'READING'").params(id, no).update() == 0) return;
            Import i = jdbc.sql("SELECT * FROM exam_imports WHERE id = ?").param(id).query((rs, n) -> row(rs)).single();
            List<Block> blocks = i.kind() == Kind.PAGES ? reading(id, no).blocks() : document(i);
            Parsed parsed = ExamSplitter.split(blocks);
            if (parsed.questions().isEmpty()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "NO_QUESTIONS", "Không tìm thấy câu nào. Mỗi câu cần bắt đầu bằng \"Câu 1.\", như trong đề mẫu");
            if (parsed.questions().size() > DraftRules.MAX_QUESTIONS) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TOO_MANY_QUESTIONS", "Tệp có " + parsed.questions().size() + " câu, mỗi đề tối đa " + DraftRules.MAX_QUESTIONS + " câu. Chia tệp rồi nhập từng phần");
            }
            tx.executeWithoutResult(t -> finish(i, no, blocks, parsed));
        } catch (ApiException e) {
            fail(id, no, e.code(), e.getMessage());
        } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
            log.error("Import {} could not be read", id, e);
            fail(id, no, "INTERNAL_ERROR", "Có lỗi khi đọc tệp. Bạn thử lại nhé");
        }
    }

    private void fail(UUID id, int no, String code, String message) {
        jdbc.sql("UPDATE exam_import_reads SET status = 'FAILED', error_code = ?, message = left(?, 500) WHERE import_id = ? AND no = ? AND status = 'READING'").params(code, message, id, no).update();
    }

    /** The pictures become files of the tutor, the same ones each time, and the text names those. */
    private List<Block> document(Import i) {
        UUID file = blobs.list(Use.IMPORT, i.id()).getFirst().id();
        byte[] data = jdbc.sql("SELECT data FROM files WHERE id = ? AND data IS NOT NULL").param(file).query((rs, n) -> rs.getBytes(1)).optional().orElseThrow(PrivateFile::purged);
        Block.Read read = DocxReader.read(data);
        Map<String, String> stored = new HashMap<>();
        for (Picture p : read.pictures()) {
            PrivateFile picture = new PrivateFile("anh-" + (stored.size() + 1) + (p.mime().equals("image/png") ? ".png" : ".jpg"), p.mime(), p.data());
            UUID key = named(i.id(), p.id().toString());
            UUID at;
            try {
                at = blobs.store(i.tutorId(), "TUTOR", key, picture).id();
            } catch (ApiException e) {
                if (e.status() != HttpStatus.GONE) throw e;
                at = blobs.store(i.tutorId(), "TUTOR", UUID.randomUUID(), picture).id(); // nobody used it for a day, so its content went
            }
            stored.put("(file:" + p.id() + ")", "(file:" + at + ")");
        }
        return read.blocks().stream().map(b -> {
            String text = b.text();
            if (text.contains("(file:")) for (var s : stored.entrySet()) text = text.replace(s.getKey(), s.getValue()); // as long as before, so the marks stay right
            return new Block(b.id(), b.no(), b.page(), b.box(), b.kind(), text, b.marks(), b.note());
        }).toList();
    }

    private void finish(Import i, int no, List<Block> blocks, Parsed parsed) {
        Draft d = drafts.find(i.draftId(), i.tutorId(), " FOR UPDATE");
        Import now = find(i.id(), i.tutorId(), " FOR UPDATE");
        int done = jdbc.sql("UPDATE exam_import_reads SET status = 'READY', blocks = ?::jsonb, parsed = ?::jsonb WHERE import_id = ? AND no = ? AND status = 'READING'")
                .params(json.writeValueAsString(blocks), json.writeValueAsString(parsed), i.id(), no).update();
        if (done == 0 || d.status().equals("ARCHIVED")) return; // given up meanwhile
        Reading r = reading(i.id(), no);
        List<Difference> differences = differences(now, r);
        boolean untouched = d.revision() == r.draftRevision() && differences.stream().allMatch(Difference::chosen) && (now.appliedNo() != null || drafts.questions(d.id()).isEmpty());
        if (untouched || differences.isEmpty()) apply(d, now, r, differences);
    }

    // ---- what differs ----

    Changes changes(UUID id, UUID tutor) {
        Import i = find(id, tutor, "");
        Reading r = ready(i);
        return new Changes(r.no(), drafts.get(i.draftId(), tutor).revision(), r.no() == Objects.requireNonNullElse(i.appliedNo(), 0) ? List.of() : differences(i, r));
    }

    private List<Difference> differences(Import i, Reading now) {
        if (i.appliedNo() == null) return now.parsed().questions().stream().map(q -> new Difference(q.ref(), Change.ADDED, false, true, null, null, q)).toList();
        Reading old = reading(i.id(), i.appliedNo());
        Map<String, String> match = ImportMatch.of(old.parsed().questions(), ImportMatch.byId(old.blocks()), now.parsed().questions(), ImportMatch.byId(now.blocks()));
        Map<String, Question> before = old.parsed().questions().stream().collect(Collectors.toMap(Question::ref, Function.identity()));
        Map<UUID, DraftQuestion> present = present(i.draftId());
        List<Row> rows = rows(i.id());
        List<Difference> found = new ArrayList<>();
        for (Question q : now.parsed().questions()) {
            Question was = before.get(match.get(q.ref()));
            if (was == null) {
                found.add(new Difference(q.ref(), Change.ADDED, false, true, null, null, q));
                continue;
            }
            List<Row> live = live(rows, was.ref(), present);
            if (live.isEmpty()) found.add(new Difference(q.ref(), Change.DELETED, true, false, null, was, q));
            else if (!same(was, q)) {
                boolean edited = edited(live, present);
                found.add(new Difference(q.ref(), Change.CHANGED, edited, !edited, present.get(live.getFirst().questionId()).position(), was, q));
            }
        }
        for (Question q : old.parsed().questions()) {
            List<Row> live = live(rows, q.ref(), present);
            if (match.containsValue(q.ref()) || live.isEmpty()) continue;
            boolean edited = edited(live, present);
            found.add(new Difference("-" + q.ref(), Change.REMOVED, edited, !edited, present.get(live.getFirst().questionId()).position(), q, null));
        }
        return found;
    }

    private static List<Row> live(List<Row> rows, String ref, Map<UUID, DraftQuestion> present) { return rows.stream().filter(r -> r.refs().contains(ref) && present.containsKey(r.questionId())).toList(); }

    /** Split and joined questions are the tutor's work too. */
    private static boolean edited(List<Row> live, Map<UUID, DraftQuestion> present) {
        return live.size() > 1 || live.stream().anyMatch(r -> r.refs().size() > 1 || present.get(r.questionId()).editedByTutor() || present.get(r.questionId()).reviewed());
    }

    private static boolean same(Question a, Question b) {
        return a.type() == b.type() && a.content().equals(b.content()) && a.options().equals(b.options()) && Objects.equals(a.correct(), b.correct()) && Objects.equals(a.suggested(), b.suggested())
                && a.explanation().equals(b.explanation()) && Objects.equals(a.points(), b.points()) && a.problems().equals(b.problems());
    }

    // ---- into the draft ----

    @Transactional
    public void apply(UUID id, UUID tutor, int revision, int readNo, Collection<String> accept) {
        Draft d = drafts.lock(find(id, tutor, "").draftId(), tutor, revision);
        Import i = find(id, tutor, " FOR UPDATE");
        Reading r = ready(i);
        if (r.no() != readNo || Objects.equals(i.appliedNo(), readNo)) throw new ApiException(HttpStatus.CONFLICT, "READ_OUTDATED", "Đã có lần đọc mới hơn. Tải lại trang để xem thay đổi");
        List<Difference> all = differences(i, r);
        if (!all.stream().map(Difference::key).collect(Collectors.toSet()).containsAll(accept)) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CHANGE", "Thay đổi này không còn. Tải lại trang rồi chọn lại");
        apply(d, i, r, all.stream().filter(x -> accept.contains(x.key())).toList());
    }

    private void apply(Draft d, Import i, Reading r, List<Difference> accepted) {
        Map<UUID, DraftQuestion> present = present(d.id());
        long more = accepted.stream().filter(x -> x.change() == Change.ADDED || x.change() == Change.DELETED).count() - accepted.stream().filter(x -> x.change() == Change.REMOVED).count();
        if (present.size() + more > DraftRules.MAX_QUESTIONS) drafts.requireRoom(d.id(), (int) more);
        if (!present.isEmpty()) drafts.saveVersion(d, "BEFORE_IMPORT", "Trước khi nhận bản đọc lại");
        int version = drafts.bump(d.id());
        List<Row> rows = rows(i.id());
        Map<String, String> old = i.appliedNo() == null ? Map.of() : match(i, r);
        drafts.saveLayout(d.id(), layout(i, r.parsed(), d.layout(), present.isEmpty()));

        Map<String, Difference> byRef = accepted.stream().collect(Collectors.toMap(Difference::key, Function.identity()));
        Set<UUID> gone = new LinkedHashSet<>();
        accepted.stream().filter(x -> x.change() == Change.REMOVED).forEach(x -> live(rows, x.before().ref(), present).forEach(row -> gone.add(row.questionId())));
        List<Row> next = new ArrayList<>();
        List<UUID> order = new ArrayList<>();
        Set<UUID> saved = new HashSet<>();
        for (Question q : r.parsed().questions()) {
            String was = old.get(q.ref());
            List<Row> own = was == null ? List.of() : live(rows, was, present);
            if (!byRef.containsKey(q.ref())) {
                own.stream().map(Row::questionId).filter(x -> !order.contains(x)).forEach(order::add);
                continue;
            }
            UUID id = own.isEmpty() ? UUID.randomUUID() : own.getFirst().questionId();
            own.stream().skip(1).forEach(x -> gone.add(x.questionId()));
            if (!saved.add(id)) continue; // put together from two questions, and both changed: done with the first
            Question whole = own.isEmpty() || own.getFirst().refs().size() == 1 ? q : joined(r, own.getFirst().refs().stream().map(ref -> back(old, ref)).filter(Objects::nonNull).toList(), q);
            drafts.save(d.id(), filled(id, present.get(id), i, whole), version);
            next.add(new Row(id, own.isEmpty() ? List.of(q.ref()) : own.getFirst().refs().stream().map(ref -> Objects.requireNonNullElse(back(old, ref), ref)).toList(), whole.blocks(), whole.suggested()));
            if (!order.contains(id)) order.add(id);
        }
        drafts.delete(d.id(), gone);
        List<UUID> before = present.keySet().stream().filter(x -> !gone.contains(x)).toList();
        drafts.arrange(d.id(), moved(i, rows, present) ? merged(before, order) : merged(order, before));
        drafts.syncFiles(d);

        Set<UUID> written = next.stream().map(Row::questionId).collect(Collectors.toSet());
        Map<String, Question> now = r.parsed().questions().stream().collect(Collectors.toMap(Question::ref, Function.identity()));
        for (Row row : rows) { // the same questions, under the names they have in this reading
            if (written.contains(row.questionId()) || gone.contains(row.questionId()) && present.containsKey(row.questionId())) continue;
            List<String> refs = row.refs().stream().map(ref -> Objects.requireNonNullElse(back(old, ref), ref)).toList();
            List<String> blocks = i.kind() == Kind.DOCX || refs.size() > 1 || !now.containsKey(refs.getFirst()) ? row.blocks() : now.get(refs.getFirst()).blocks();
            next.add(new Row(row.questionId(), refs, blocks, row.suggested()));
        }
        jdbc.sql("DELETE FROM import_questions WHERE import_id = ?").param(i.id()).update();
        next.forEach(row -> save(i.id(), row));
        jdbc.sql("UPDATE exam_imports SET applied_no = ? WHERE id = ?").params(r.no(), i.id()).update();
    }

    /** Whether the questions of the file stand in another order than in the reading they came from: then that is the order the tutor wants. */
    private boolean moved(Import i, List<Row> rows, Map<UUID, DraftQuestion> present) {
        if (i.appliedNo() == null) return false;
        List<UUID> file = reading(i.id(), i.appliedNo()).parsed().questions().stream().flatMap(q -> live(rows, q.ref(), present).stream()).map(Row::questionId).distinct().toList();
        return !file.equals(present.keySet().stream().filter(file::contains).toList());
    }

    /** What is only in the other list comes behind the one it stood behind there. */
    private static List<UUID> merged(List<UUID> list, List<UUID> other) {
        List<UUID> all = new ArrayList<>(list);
        for (int n = 0; n < other.size(); n++) if (!all.contains(other.get(n))) all.add(n == 0 ? 0 : all.indexOf(other.get(n - 1)) + 1, other.get(n));
        return all;
    }

    private Map<String, String> match(Import i, Reading r) {
        Reading old = reading(i.id(), i.appliedNo());
        return ImportMatch.of(old.parsed().questions(), ImportMatch.byId(old.blocks()), r.parsed().questions(), ImportMatch.byId(r.blocks()));
    }

    /** What the question with this old name is called now. */
    private static String back(Map<String, String> match, String ref) { return match.entrySet().stream().filter(m -> m.getValue().equals(ref)).map(Map.Entry::getKey).findFirst().orElse(null); }

    private static Question joined(Reading r, List<String> refs, Question like) {
        Set<String> blocks = r.parsed().questions().stream().filter(q -> refs.contains(q.ref())).flatMap(q -> q.blocks().stream()).collect(Collectors.toSet());
        return placed(ExamSplitter.one(r.blocks().stream().filter(b -> blocks.contains(b.id())).toList(), like.section(), title(r.parsed(), like.section()), like.no()), like);
    }

    private static Question placed(Question q, Question like) {
        return new Question(q.ref(), like.section(), like.stimulus(), q.no(), q.type(), q.content(), q.options(), q.correct(), q.suggested(), q.explanation(), like.points(), q.blocks(), q.answerFrom(), q.problems());
    }

    private static String title(Parsed p, String section) { return p.sections().stream().filter(s -> s.ref().equals(section)).findFirst().map(Parsed.Section::title).orElse(""); }

    /** empty: the draft has nothing yet. Else what the tutor did with the sections and texts stays, and only new ones are added. */
    private static Layout layout(Import i, Parsed p, Layout now, boolean empty) {
        boolean plain = p.sections().size() == 1 && p.sections().getFirst().ref().isEmpty();
        List<Layout.Section> sections = plain && p.stimuli().isEmpty() && empty ? Layout.DEFAULT.sections() : p.sections().stream().map(s -> new Layout.Section(named(i.id(), "s" + s.ref()),
                s.title().replaceFirst("(?iu)^(?:phần|part)\\s+[\\p{L}\\d]+\\s*[.:)\\-–]?\\s*|^[IVX]+\\s*[.\\-–]\\s*", "").replaceFirst("(?iu)\\s*\\(\\s*\\d+(?:[.,]\\d+)?\\s*(?:điểm|đ|points?)\\s*\\)", "").strip(),
                s.instructions(), plain ? Double.valueOf(10) : s.points(), true)).toList();
        List<Layout.Stimulus> texts = p.stimuli().stream().map(s -> new Layout.Stimulus(named(i.id(), "t" + s.ref()), named(i.id(), "s" + s.section()), RichText.needed(s.content()) ? Format.RICH : Format.PLAIN, s.content())).toList();
        if (empty) return new Layout(sections, texts);
        if (now.sections().stream().anyMatch(s -> s.id() == null)) return plain && texts.isEmpty() ? now : new Layout(sections, texts);
        return new Layout(Stream.concat(now.sections().stream(), sections.stream().filter(s -> !now.has(s.id()))).toList(),
                Stream.concat(now.stimuli().stream(), texts.stream().filter(t -> now.stimulus(t.id()) == null)).toList());
    }

    /** now: the question of the draft it replaces; its topic, difficulty and lock stay. */
    private DraftQuestion filled(UUID id, DraftQuestion now, Import i, Question q) {
        List<String> texts = Stream.concat(Stream.of(q.content(), q.explanation()), q.options().stream()).toList();
        Format format = texts.stream().anyMatch(RichText::needed) ? Format.RICH : Format.PLAIN;
        Layout layout = Layout.of(jdbc.sql("SELECT layout::text FROM exam_drafts WHERE id = ?").param(i.draftId()).query((rs, n) -> Optional.ofNullable(rs.getString(1))).single().orElse(null));
        UUID section = named(i.id(), "s" + q.section()), stimulus = q.stimulus() == null ? null : named(i.id(), "t" + q.stimulus());
        Layout.Stimulus text = layout.stimulus(stimulus);
        return new DraftQuestion(id, 0, q.type(), q.points() != null ? q.points() : now == null ? null : now.maxPoints(), now != null ? now.topicId() : i.topicId(), null, now == null ? 2 : now.difficulty(),
                q.content(), body(q.type(), format, q.options(), q.correct()), q.explanation(), 0, now != null && now.locked(), false, "IMPORT", "TUTOR", null, null, false,
                text != null ? text.sectionId() : layout.has(section) ? section : null, text == null ? null : stimulus, now != null && now.pinned(), q.problems());
    }

    private static QuestionBody body(QuestionType type, Format format, List<String> options, String correct) {
        QuestionBody letters = QuestionBody.plain(options, null);
        List<Accepted> accepted = type != QuestionType.SHORT_ANSWER || correct == null ? null
                : List.of(new Accepted(Marking.number(correct).isPresent() ? Accepted.Kind.NUMBER : Accepted.Kind.TEXT, correct, null, null, null));
        return new QuestionBody(format, letters.options(), correct, null, accepted, false, null, null).checked(type);
    }

    // ---- small corrections ----

    /** Takes the answers that bold or coloured options suggest, once the tutor has looked at these questions. */
    @Transactional
    public void confirm(UUID id, UUID tutor, int revision, Set<UUID> ids) {
        Draft d = drafts.lock(find(id, tutor, "").draftId(), tutor, revision);
        Map<UUID, DraftQuestion> present = present(d.id());
        Map<UUID, Row> rows = rows(id).stream().collect(Collectors.toMap(Row::questionId, Function.identity()));
        for (UUID q : ids) {
            if (!present.containsKey(q) || !rows.containsKey(q) || rows.get(q).suggested() == null || !present.get(q).problems().equals(List.of(Parsed.UNCERTAIN)) || present.get(q).body().correct() != null) {
                throw new ApiException(HttpStatus.CONFLICT, "HAS_PROBLEMS", "Có câu không chỉ thiếu xác nhận đáp án. Xem riêng câu đó", Map.of("questionId", q));
            }
        }
        int version = drafts.bump(d.id());
        for (UUID q : ids) drafts.save(d.id(), answered(present.get(q), present.get(q).type(), rows.get(q).suggested(), List.of()).byTutor(), version);
    }

    private static DraftQuestion answered(DraftQuestion q, QuestionType type, String correct, List<String> problems) {
        QuestionBody b = q.body(), of = body(type, b.format(), b.texts(), correct);
        return new DraftQuestion(q.id(), q.position(), type, q.maxPoints(), q.topicId(), q.topic(), q.difficulty(), q.content(),
                new QuestionBody(b.format(), b.options(), of.correct(), b.rule(), of.accepted(), b.fixedOrder(), b.rubric(), b.paper()).checked(type), q.explanation(), q.version(), q.locked(), q.reviewed(),
                q.origin(), q.lastChangedBy(), q.sourceQuestionId(), q.aiTaskId(), q.editedByTutor(), q.sectionId(), q.stimulusId(), q.pinned(), problems);
    }

    /** Puts the table of keys and the questions together the way the tutor says. An answer the tutor chose stays. */
    @Transactional
    public void keys(UUID id, UUID tutor, int revision, ExamSplitter.Pairing pairing) {
        Draft d = drafts.lock(find(id, tutor, "").draftId(), tutor, revision);
        Import i = find(id, tutor, " FOR UPDATE");
        if (i.appliedNo() == null) throw notReady();
        Reading r = reading(id, i.appliedNo());
        if (r.parsed().keyTable() == null) throw new ApiException(HttpStatus.CONFLICT, "NO_KEY_TABLE", "Tệp này không có bảng đáp án");
        Map<String, Question> before = r.parsed().questions().stream().collect(Collectors.toMap(Question::ref, Function.identity()));
        Parsed next = ExamSplitter.split(r.blocks(), pairing);
        Map<UUID, DraftQuestion> present = present(d.id());
        List<Row> rows = rows(id);
        int version = drafts.bump(d.id());
        for (Question q : next.questions()) {
            List<Row> live = live(rows, q.ref(), present);
            if (live.size() != 1 || live.getFirst().refs().size() > 1) continue;
            DraftQuestion now = present.get(live.getFirst().questionId());
            Question was = before.get(q.ref());
            QuestionBody then = body(was.type(), now.body().format(), was.options(), was.correct());
            if (now.type() != was.type() || !Objects.equals(now.body().correct(), then.correct()) || !now.body().accepted().equals(then.accepted()) || q.options().size() != now.body().options().size()) continue;
            List<String> left = Stream.concat(now.problems().stream().filter(p -> !p.startsWith("ANSWER_")), q.problems().stream().filter(p -> p.startsWith("ANSWER_"))).toList();
            if (Objects.equals(q.correct(), was.correct()) && left.equals(now.problems())) continue;
            drafts.save(d.id(), answered(now, q.type(), q.correct(), left).byTutor(), version);
            save(id, new Row(now.id(), live.getFirst().refs(), live.getFirst().blocks(), q.suggested()));
        }
        jdbc.sql("UPDATE exam_import_reads SET parsed = ?::jsonb WHERE import_id = ? AND no = ?").params(json.writeValueAsString(next), id, r.no()).update();
    }

    /** From this block on it is a question of its own. Both are read from the file again, so what was changed in the question by hand is gone. */
    @Transactional
    public UUID split(UUID draft, UUID question, UUID tutor, int revision, String block) {
        Draft d = drafts.lock(draft, tutor, revision);
        DraftQuestion q = drafts.question(draft, question);
        Import i = of(draft);
        Row row = row(i, question);
        int at = row.blocks().indexOf(block);
        if (at <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SPLIT", "Chọn một dòng ở giữa câu để tách");
        drafts.requireRoom(draft, 1);
        drafts.saveVersion(d, "BEFORE_IMPORT", "Trước khi tách câu " + q.position());
        int version = drafts.bump(draft);
        UUID second = UUID.randomUUID();
        write(i, q, question, row.refs(), row.blocks().subList(0, at), version);
        write(i, q, second, row.refs(), row.blocks().subList(at, row.blocks().size()), version);
        List<UUID> order = new ArrayList<>(drafts.questions(draft).stream().map(DraftQuestion::id).filter(x -> !x.equals(second)).toList());
        order.add(order.indexOf(question) + 1, second);
        drafts.arrange(draft, order);
        drafts.syncFiles(d);
        return i.id();
    }

    /** With the next question of the same section. */
    @Transactional
    public UUID merge(UUID draft, UUID question, UUID tutor, int revision) {
        Draft d = drafts.lock(draft, tutor, revision);
        DraftQuestion q = drafts.question(draft, question);
        Import i = of(draft);
        DraftQuestion after = drafts.questions(draft).stream().filter(x -> x.position() == q.position() + 1 && Objects.equals(x.sectionId(), q.sectionId())).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MERGE", "Không có câu nào đứng sau trong cùng phần để gộp"));
        Row first = row(i, question), second = row(i, after.id());
        drafts.saveVersion(d, "BEFORE_IMPORT", "Trước khi gộp câu " + q.position() + " và " + after.position());
        int version = drafts.bump(draft);
        drafts.delete(draft, List.of(after.id()));
        jdbc.sql("DELETE FROM import_questions WHERE import_id = ? AND question_id = ?").params(i.id(), after.id()).update();
        write(i, q, question, Stream.concat(first.refs().stream(), second.refs().stream()).distinct().toList(), Stream.concat(first.blocks().stream(), second.blocks().stream()).distinct().toList(), version);
        drafts.arrange(draft, drafts.questions(draft).stream().map(DraftQuestion::id).toList());
        drafts.syncFiles(d);
        return i.id();
    }

    private void write(Import i, DraftQuestion place, UUID id, List<String> refs, List<String> ids, int version) {
        Reading r = reading(i.id(), i.appliedNo());
        Map<String, Block> blocks = ImportMatch.byId(r.blocks());
        Question like = r.parsed().questions().stream().filter(q -> refs.contains(q.ref())).findFirst().orElseThrow(Imports::noSource);
        Question one = ExamSplitter.one(ids.stream().map(blocks::get).filter(Objects::nonNull).toList(), like.section(), title(r.parsed(), like.section()), like.no());
        DraftQuestion made = filled(id, place, i, placed(one, like));
        drafts.save(i.draftId(), new DraftQuestion(id, 0, made.type(), made.maxPoints(), made.topicId(), null, made.difficulty(), made.content(), made.body(), made.explanation(), 0, place.locked(), false, "IMPORT",
                "TUTOR", null, null, true, place.sectionId(), place.stimulusId(), place.pinned(), made.problems()), version);
        save(i.id(), new Row(id, refs, List.copyOf(ids), one.suggested()));
    }

    // ---- storage ----

    /** A reading may end while this looks: without one moment for all of it, its questions would be there and seem not to be in the draft yet. */
    View view(UUID id, UUID tutor) {
        find(id, tutor, "");
        jdbc.sql(FAIL_OVERDUE + " AND import_id = ?").param(id).update();
        return snapshot.execute(t -> now(id, tutor));
    }

    private View now(UUID id, UUID tutor) {
        Import i = find(id, tutor, "");
        Reading applied = i.appliedNo() == null ? null : reading(id, i.appliedNo());
        ReadState last = last(id);
        Map<UUID, DraftQuestion> present = present(i.draftId());
        Map<String, Question> parsed = applied == null ? Map.of() : applied.parsed().questions().stream().collect(Collectors.toMap(Question::ref, Function.identity()));
        List<Origin> origins = rows(id).stream().filter(r -> present.containsKey(r.questionId())).map(r -> new Origin(r.questionId(), r.refs(), r.blocks(), r.suggested(),
                r.refs().size() == 1 && parsed.containsKey(r.refs().getFirst()) ? parsed.get(r.refs().getFirst()).answerFrom() : List.of())).toList();
        boolean shared = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM file_uses i JOIN files f ON f.id = i.file_id JOIN files x ON x.owner_id = f.owner_id AND x.sha256 = f.sha256
                    JOIN file_uses u ON u.file_id = x.id AND u.kind = 'VERSION' JOIN material_shares s ON s.version_id = u.ref_id AND s.released_at IS NOT NULL AND s.revoked_at IS NULL
                    WHERE i.kind = 'IMPORT' AND i.ref_id = ?)""").param(id).query(Boolean.class).single();
        return new View(id, i.draftId(), i.kind(), blobs.list(Use.IMPORT, id), shared, last, i.appliedNo(), last.status().equals("READY") && !Objects.equals(i.appliedNo(), last.no()),
                applied == null ? List.of() : applied.blocks(), origins, applied == null ? List.of() : applied.parsed().leftovers(), applied == null ? null : applied.parsed().keyTable(), applied == null ? List.of() : missing(applied.parsed(), present.size()));
    }

    /** None once the draft has as many questions as the file has numbers: then the tutor has split or added them. */
    private static List<Integer> missing(Parsed p, int present) {
        List<Integer> missing = p.missing();
        return present >= p.questions().size() + missing.size() ? List.of() : missing;
    }

    /** The import a draft was made by, if any. */
    List<UUID> ofDraft(UUID draft, UUID tutor) { return jdbc.sql("SELECT id FROM exam_imports WHERE draft_id = ? AND tutor_id = ?").params(draft, tutor).query(UUID.class).list(); }

    private Import of(UUID draft) { return jdbc.sql("SELECT * FROM exam_imports WHERE draft_id = ? FOR UPDATE").param(draft).query((rs, n) -> row(rs)).optional().orElseThrow(Imports::noSource); }

    private Row row(Import i, UUID question) { return rows(i.id()).stream().filter(r -> r.questionId().equals(question)).findFirst().orElseThrow(Imports::noSource); }

    private static ApiException noSource() { return new ApiException(HttpStatus.CONFLICT, "NO_SOURCE", "Chỉ tách và gộp được câu nhập từ tệp"); }

    private static ApiException notReady() { return new ApiException(HttpStatus.CONFLICT, "READ_NOT_READY", "Tệp chưa đọc xong"); }

    private Import find(UUID id, UUID tutor, String lock) {
        return jdbc.sql("SELECT * FROM exam_imports WHERE id = ? AND tutor_id = ?" + lock).params(id, tutor).query((rs, n) -> row(rs)).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMPORT_NOT_FOUND", "Không tìm thấy lượt nhập đề"));
    }

    private static Import row(ResultSet rs) throws SQLException {
        return new Import(rs.getObject("id", UUID.class), rs.getObject("tutor_id", UUID.class), rs.getObject("draft_id", UUID.class), Kind.valueOf(rs.getString("kind")),
                rs.getObject("topic_id", UUID.class), rs.getObject("applied_no", Integer.class));
    }

    private ReadState last(UUID id) {
        return jdbc.sql("SELECT no, status, status = 'READING' AND started_at IS NULL AS waiting, error_code, message FROM exam_import_reads WHERE import_id = ? ORDER BY no DESC LIMIT 1")
                .param(id).query(ReadState.class).single();
    }

    private Reading ready(Import i) {
        ReadState last = last(i.id());
        if (!last.status().equals("READY")) throw notReady();
        return reading(i.id(), last.no());
    }

    private Reading reading(UUID id, int no) {
        return jdbc.sql("SELECT no, status, draft_revision, blocks::text, parsed::text FROM exam_import_reads WHERE import_id = ? AND no = ?").params(id, no).query((rs, n) ->
                new Reading(rs.getInt("no"), rs.getString("status"), rs.getInt("draft_revision"), rs.getString("blocks") == null ? List.of() : List.of(json.readValue(rs.getString("blocks"), Block[].class)),
                        rs.getString("parsed") == null ? null : json.readValue(rs.getString("parsed"), Parsed.class))).single();
    }

    private Map<UUID, DraftQuestion> present(UUID draft) {
        return drafts.questions(draft).stream().collect(Collectors.toMap(DraftQuestion::id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private List<Row> rows(UUID id) {
        return jdbc.sql("SELECT * FROM import_questions WHERE import_id = ?").param(id).query((rs, n) -> new Row(rs.getObject("question_id", UUID.class), List.of((String[]) rs.getArray("refs").getArray()),
                List.of((String[]) rs.getArray("blocks").getArray()), rs.getString("suggested"))).list();
    }

    private void save(UUID id, Row r) {
        jdbc.sql("""
                INSERT INTO import_questions (import_id, question_id, refs, blocks, suggested) VALUES (:import, :question, ARRAY(SELECT jsonb_array_elements_text(:refs::jsonb)),
                    ARRAY(SELECT jsonb_array_elements_text(:blocks::jsonb)), :suggested)
                ON CONFLICT (import_id, question_id) DO UPDATE SET refs = excluded.refs, blocks = excluded.blocks, suggested = excluded.suggested""")
                .param("import", id).param("question", r.questionId()).param("refs", json.writeValueAsString(r.refs())).param("blocks", json.writeValueAsString(r.blocks())).param("suggested", r.suggested()).update();
    }

    private static UUID named(UUID id, String name) { return UUID.nameUUIDFromBytes((id + name).getBytes(StandardCharsets.UTF_8)); }
}
