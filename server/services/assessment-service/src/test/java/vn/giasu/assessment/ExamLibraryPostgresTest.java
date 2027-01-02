package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.DemoJob;

/** The tutor's own exams and questions, in the folders of the library. */
class ExamLibraryPostgresTest extends TakenExamsPostgresTest {
    private static final String QUESTIONS = API + "/questions", DRAFTS = API + "/drafts", FOLDERS = "/api/v1/coursework/library/folders";
    @Autowired List<DemoJob> jobs;
    @Autowired PlatformTransactionManager transactions;

    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }

    private String folder(String name, String parent) throws Exception {
        return read(as(post(FOLDERS), "{\"id\":\"%s\",\"name\":\"%s\",\"parentId\":%s}".formatted(UUID.randomUUID(), name, parent == null ? "null" : "\"" + parent + "\"")).andExpect(status().isCreated()), "$.id");
    }
    private ResultActions mine(String query) throws Exception { return as(get(QUESTIONS + "/mine?" + query), null).andExpect(status().isOk()); }
    private ResultActions exams(String query) throws Exception { return as(get(DRAFTS + "?" + query), null).andExpect(status().isOk()); }

    /** more: further fields, each with a comma before it. */
    private ResultActions write(String subject, String topic, int difficulty, String content, String more) throws Exception {
        return as(post(QUESTIONS), "{\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"topicId\":\"%s\",\"difficulty\":%d,\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"%s}"
                .formatted(subject, topics.get(topic), difficulty, content, more));
    }
    private String question(String subject, String content) throws Exception { return read(write(subject, "Đại số", 1, content, "").andExpect(status().isCreated()), "$.id"); }

    private String draft(String subject, String... contents) throws Exception {
        String id = read(as(post(DRAFTS), "{\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"title\":\"Đề mẫu\"}".formatted(subject)).andExpect(status().isCreated()), "$.draft.id");
        for (String c : contents) add(id, c, "A");
        return id;
    }
    private String add(String draft, String content, String correct) throws Exception {
        List<String> ids = read(as(post(DRAFTS + "/" + draft + "/questions"), "{\"question\":{\"topicId\":\"%s\",\"difficulty\":1,\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"%s\"}}"
                .formatted(topics.get("Đại số"), content, correct)).andExpect(status().isCreated()), "$.questions[*].id");
        return ids.getLast();
    }
    private ResultActions view(String draft) throws Exception { return as(get(DRAFTS + "/" + draft), null); }
    private int revision(String draft) throws Exception { return read(view(draft), "$.draft.revision"); }
    private ResultActions keep(String draft, List<String> ids, String more) throws Exception {
        return as(post(QUESTIONS + "/from-draft"), "{\"draftId\":\"%s\",\"questionIds\":[%s]%s}".formatted(draft, String.join(",", ids.stream().map(i -> "\"" + i + "\"").toList()), more));
    }
    private ResultActions assign(String draft, UUID plan, UUID request, int revision) throws Exception {
        return as(post(DRAFTS + "/" + draft + "/assign"), "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}".formatted(request, plan, revision));
    }
    private void purgeDue() { jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("LibraryJobs")).forEach(DemoJob::runDue); }

    @Test
    void everyQuestionOfManyIsFoundOnce() throws Exception {
        use("EL1", "Đại số", "Hình học");
        jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, body, origin, status, owner_tutor_id, created_by, created_at)
                SELECT gen_random_uuid(), 'EL1', 'THCS', CASE WHEN n <= 30 THEN 9 END, ?::uuid, 'Đại số', n % 3 + 1, 'Câu số ' || n || ' của kho', classic_body('1', '2', '3', '4', 'A'), 'TUTOR', 'APPROVED', ?, ?,
                    app_now() - make_interval(days => 300 - n / 10) FROM generate_series(1, 230) n""").params(topics.get("Đại số"), tutor, tutor).update();
        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 5; page++) seen.addAll(read(mine("size=50&page=" + page).andExpect(jsonPath("$.total").value(230)), "$.items[*].id"));
        assertEquals(230, seen.size());
        assertEquals(230, new HashSet<>(seen).size());
        mine("q=CÂU SỐ 1 của").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].content").value("Câu số 1 của kho"));
        mine("grade=9").andExpect(jsonPath("$.total").value(30));
        mine("difficulty=1&grade=9").andExpect(jsonPath("$.total").value(10));
        mine("topicId=" + topics.get("Hình học")).andExpect(jsonPath("$.total").value(0));
        mine("subject=EL1&level=THCS&topicId=" + topics.get("Đại số")).andExpect(jsonPath("$.total").value(230));
        mine("subject=KHAC").andExpect(jsonPath("$.total").value(0));
        as(get(QUESTIONS + "/mine?folderId=abc"), null).andExpect(status().isBadRequest());

        String folder = folder("Đại số 9", null), id = seen.getLast();
        as(patch(QUESTIONS + "/" + id), "{\"folderId\":\"%s\",\"tags\":[\"Ôn thi\",\"ôn thi\"],\"starred\":true}".formatted(folder)).andExpect(status().isOk()).andExpect(jsonPath("$.folderId").value(folder))
                .andExpect(jsonPath("$.tags", contains("ôn thi"))).andExpect(jsonPath("$.version").value(1));
        for (String one : List.of("folderId=" + folder, "tag=Ôn thi", "q=ôn thi", "starred=true")) mine(one).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(id));
        mine("folderId=top").andExpect(jsonPath("$.total").value(229));
        as(patch(QUESTIONS + "/" + id), "{\"folderId\":\"top\"}").andExpect(jsonPath("$.folderId").value(nullValue())).andExpect(jsonPath("$.starred").value(true));
        as(patch(QUESTIONS + "/" + id), "{\"folderId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isNotFound());
    }

    /** A question that is put into a folder while it goes into the bin goes with it. */
    @Test
    void nothingStaysBehindInAFolderInTheBin() throws Exception {
        use("ELX", "Đại số");
        String folder = folder("Sắp xóa", null), question = question("ELX", "Vào thư mục");
        CompletableFuture<Integer> trashed = new TransactionTemplate(transactions).execute(tx -> {
            jdbc.sql("SELECT id FROM library_folders WHERE id = ?::uuid FOR SHARE").param(folder).query(UUID.class).single();
            jdbc.sql("UPDATE questions SET folder_id = ?::uuid WHERE id = ?::uuid").params(folder, question).update();
            CompletableFuture<Integer> waits = CompletableFuture.supplyAsync(() -> {
                try {
                    return as(delete(FOLDERS + "/" + folder), null).andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            try {
                waits.get(1, TimeUnit.SECONDS); // it must wait for the lock of this transaction
                throw new AssertionError("did not wait");
            } catch (TimeoutException e) {
                return waits;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertEquals(204, trashed.get(10, TimeUnit.SECONDS));
        assertEquals(folder, jdbc.sql("SELECT deleted_with::text FROM questions WHERE id = ?::uuid").param(question).query(String.class).optional().orElse(null));
    }

    @Test
    void examsAreFoundByWhatIsInThem() throws Exception {
        use("EL2", "Đại số", "Hình học");
        String a = draft("EL2", "Giải phương trình một"), b = draft("EL2"), folder = folder("Đề lớp 9", null);
        as(patch(DRAFTS + "/" + b), "{\"revision\":%d,\"grade\":9,\"title\":\"Đề hình\"}".formatted(revision(b))).andExpect(status().isOk());
        int before = revision(a);
        as(patch(DRAFTS + "/" + a), "{\"folderId\":\"%s\",\"tags\":[\"Học kỳ 1\"],\"starred\":true}".formatted(folder)).andExpect(status().isOk());
        assertEquals(before, revision(a)); // putting it somewhere changes nothing in the exam
        for (String one : List.of("folderId=" + folder, "tag=học kỳ 1", "q=HỌC KỲ 1", "starred=true", "topicId=" + topics.get("Đại số"), "difficulty=1", "subject=EL2&q=đề mẫu")) {
            exams(one).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(a));
        }
        for (String one : List.of("folderId=top", "grade=9", "q=đề hình")) exams(one).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(b));
        exams("difficulty=2").andExpect(jsonPath("$.total").value(0));
        as(get(FOLDERS), null).andExpect(jsonPath("$[0].exams").value(1)).andExpect(jsonPath("$[0].questions").value(0)).andExpect(jsonPath("$[0].items").value(0));
        as(patch(DRAFTS + "/" + a), "{\"title\":\"Không có số bản\"}").andExpect(status().isBadRequest());
        String copy = read(as(post(DRAFTS + "/" + a + "/copy"), null).andExpect(status().isCreated()).andExpect(jsonPath("$.questions", hasSize(1))), "$.draft.id");
        exams("folderId=" + folder).andExpect(jsonPath("$.items[*].id", containsInAnyOrder(a, copy)));
    }

    @Test
    void threeDuplicatesAreSettledInThreeWays() throws Exception {
        use("EL3", "Đại số");
        for (String c : List.of("Câu một", "Câu hai", "Câu ba")) question("EL3", c);
        String d = draft("EL3");
        List<String> ids = List.of(add(d, "Câu một", "B"), add(d, "Câu  hai ", "B"), add(d, "Câu ba", "B"), add(d, "Câu bốn", "B"));
        keep(d, ids, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATES")).andExpect(jsonPath("$.details", hasSize(3)))
                .andExpect(jsonPath("$.details[0].questionId").value(ids.getFirst())).andExpect(jsonPath("$.details[0].existing.body.correct").value("A"));
        mine("").andExpect(jsonPath("$.total").value(3)); // nothing was saved yet
        keep(d, ids, ",\"decisions\":{\"%s\":\"KEEP_OLD\",\"%s\":\"KEEP_BOTH\"}".formatted(ids.get(0), ids.get(1))).andExpect(status().isConflict()).andExpect(jsonPath("$.details", hasSize(1)));
        keep(d, ids, ",\"decisions\":{\"%s\":\"KEEP_OLD\",\"%s\":\"KEEP_BOTH\",\"%s\":\"REPLACE\"}".formatted(ids.get(0), ids.get(1), ids.get(2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved[*].outcome", contains("KEPT", "ADDED", "REPLACED", "ADDED")));
        mine("").andExpect(jsonPath("$.total").value(5));
        mine("q=câu một").andExpect(jsonPath("$.items[*].body.correct", contains("A")));
        mine("q=hai").andExpect(jsonPath("$.items[*].body.correct", containsInAnyOrder("A", "B")));
        String three = read(mine("q=câu ba").andExpect(jsonPath("$.items[*].body.correct", contains("B"))).andExpect(jsonPath("$.items[0].version").value(2)), "$.items[0].id");
        as(get(QUESTIONS + "/" + three + "/versions"), null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].question.body.correct").value("A"));
        // The reply was lost: what is there from this exam already is not asked about again.
        keep(d, List.of(ids.get(3)), "").andExpect(status().isOk()).andExpect(jsonPath("$.saved[0].outcome").value("KEPT"));

        // Two of the same exam are as alike as any; one that is only close is added with a word about it.
        String e = draft("EL3");
        List<String> twins = List.of(add(e, "Cho tam giác ABC vuông tại A có AB bằng 3 và AC bằng 4 tính BC", "A"), add(e, "Cho tam giác ABC vuông tại A có AB bằng 3 và AC bằng 4 tính BC", "B"));
        keep(e, twins, "").andExpect(status().isConflict()).andExpect(jsonPath("$.details", hasSize(1))).andExpect(jsonPath("$.details[0].sameAs").value(twins.getFirst()));
        keep(e, twins, ",\"decisions\":{\"%s\":\"KEEP_OLD\"}".formatted(twins.getLast())).andExpect(status().isOk());
        keep(e, List.of(add(e, "Cho tam giác ABC vuông tại A có AB bằng 6 và AC bằng 4 tính BC", "A")), "").andExpect(status().isOk()).andExpect(jsonPath("$.saved[0].outcome").value("ADDED"))
                .andExpect(jsonPath("$.similar", hasSize(1)));
    }

    @Test
    void onlyAFinishedQuestionIsKept() throws Exception {
        use("EL4", "Đại số");
        String d = draft("EL4", "Đủ");
        List<String> ids = read(as(post(DRAFTS + "/" + d + "/questions"), "{\"question\":{\"content\":\"Chưa có đáp án\"}}"), "$.questions[*].id");
        keep(d, ids, "").andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("QUESTION_NOT_READY")).andExpect(jsonPath("$.details[0].questionId").value(ids.get(1)));
        mine("").andExpect(jsonPath("$.total").value(0));
        write("EL4", "Đại số", 1, "Công thức $\\\\frac{1$", "").andExpect(status().isUnprocessableContent());
        String page = UUID.randomUUID().toString(), paper = UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO exam_drafts (id, tutor_id, title, kind, subject_code, level_code, duration_minutes) VALUES (?::uuid, ?, 'Giấy', 'PERIODIC', 'EL4', 'THCS', 45)").params(paper, tutor).update();
        jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, topic_id, content, body, version, origin, last_changed_by) VALUES (?::uuid, ?::uuid, 1, ?::uuid, '',
                    classic_body('', '', '', '', 'A') || jsonb_build_object('fixedOrder', true, 'paper', jsonb_build_object('fileId', gen_random_uuid(), 'page', 1, 'no', 1)), 1, 'MANUAL', 'TUTOR')""")
                .params(page, paper, topics.get("Đại số")).update();
        keep(paper, List.of(page), "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REGION_MISSING"));
    }

    @Test
    void aTextThatQuestionsShareGoesAlong() throws Exception {
        use("EL5", "Đại số");
        String d = draft("EL5", "Ý chính của đoạn là gì"), section = UUID.randomUUID().toString(), text = UUID.randomUUID().toString(), q = read(view(d), "$.questions[0].id");
        as(put(DRAFTS + "/" + d + "/layout"), "{\"revision\":%d,\"sections\":[{\"id\":\"%s\",\"points\":10}],\"stimuli\":[{\"id\":\"%s\",\"sectionId\":\"%s\",\"content\":\"Đoạn văn chung\"}]}"
                .formatted(revision(d), section, text, section)).andExpect(status().isOk());
        as(put(DRAFTS + "/" + d + "/order"), "{\"revision\":%d,\"items\":[{\"id\":\"%s\",\"sectionId\":\"%s\",\"stimulusId\":\"%s\"}]}".formatted(revision(d), q, section, text)).andExpect(status().isOk());
        String kept = read(keep(d, List.of(q), "").andExpect(status().isOk()), "$.saved[0].id");
        mine("").andExpect(jsonPath("$.items[0].passage").value("Đoạn văn chung"));
        String other = draft("EL5");
        as(post(DRAFTS + "/" + other + "/questions"), "{\"fromQuestionIds\":[\"" + kept + "\"]}").andExpect(status().isCreated()).andExpect(jsonPath("$.draft.layout.stimuli[0].content").value("Đoạn văn chung"));
    }

    @Test
    void aFolderTakesItsExamsAndQuestionsAlong() throws Exception {
        use("EL6", "Đại số");
        String a = folder("A", null), b = folder("B", a), q = question("EL6", "Trong B"), before = question("EL6", "Xóa trước"), d = draft("EL6", "Câu của đề");
        for (String id : List.of(q, before)) as(patch(QUESTIONS + "/" + id), "{\"folderId\":\"" + b + "\"}").andExpect(status().isOk());
        as(patch(DRAFTS + "/" + d), "{\"folderId\":\"" + b + "\"}").andExpect(status().isOk());
        as(delete(QUESTIONS + "/" + before), null).andExpect(status().isNoContent());
        as(delete(FOLDERS + "/" + a), null).andExpect(status().isNoContent());
        mine("").andExpect(jsonPath("$.total").value(0));
        exams("").andExpect(jsonPath("$.total").value(0));
        mine("trash=true").andExpect(jsonPath("$.items[*].id", contains(before)));
        exams("trash=true").andExpect(jsonPath("$.total").value(0));
        // What is in the bin cannot be changed, given or used.
        as(post(DRAFTS + "/" + d + "/questions"), "{\"question\":{}}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_IN_TRASH"));
        assign(d, plan, UUID.randomUUID(), revision(d)).andExpect(status().isConflict());
        String other = draft("EL6");
        as(post(DRAFTS + "/" + other + "/questions"), "{\"fromQuestionIds\":[\"" + q + "\"]}").andExpect(status().isNotFound());
        as(get(QUESTIONS + "/bank?subject=EL6&level=THCS"), null).andExpect(jsonPath("$.total").value(0));
        as(patch(QUESTIONS + "/" + q), "{\"starred\":true}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUESTION_IN_TRASH"));

        as(post(FOLDERS + "/" + a + "/restore"), null).andExpect(status().isOk());
        mine("folderId=" + b).andExpect(jsonPath("$.items[*].id", contains(q)));
        exams("folderId=" + b).andExpect(jsonPath("$.items[*].id", contains(d)));
        as(post(DRAFTS + "/" + d + "/purge"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_IN_TRASH"));
        as(delete(FOLDERS + "/" + b), null).andExpect(status().isNoContent());
        as(post(QUESTIONS + "/" + before + "/restore"), null).andExpect(status().isOk()).andExpect(jsonPath("$.folderId").value(nullValue())); // its place is in the bin
        as(post(FOLDERS + "/" + b + "/purge"), null).andExpect(status().isNoContent());
        view(d).andExpect(status().isNotFound());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exam_drafts WHERE id = ?::uuid").param(d).query(Integer.class).single());
        as(post(QUESTIONS + "/" + q + "/restore"), null).andExpect(status().isNotFound());
    }

    @Test
    void anExamGivenBeforeKeepsEverything() throws Exception {
        use("EL7", "Đại số");
        String q = question("EL7", "Câu gốc"), d = draft("EL7");
        as(post(DRAFTS + "/" + d + "/questions"), "{\"fromQuestionIds\":[\"" + q + "\"]}").andExpect(status().isCreated());
        String exam = read(assign(d, plan, UUID.randomUUID(), revision(d)).andExpect(status().isCreated()), "$.examId");
        as(get(DRAFTS + "/" + d + "/uses"), null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].examId").value(exam)).andExpect(jsonPath("$[0].planId").value(plan.toString()))
                .andExpect(jsonPath("$[0].versionNo").value(1)).andExpect(jsonPath("$[0].assignedAt").isNotEmpty());
        as(get(QUESTIONS + "/" + q + "/uses"), null).andExpect(jsonPath("$[0].examId").value(exam));
        mine("").andExpect(jsonPath("$.items[0].exams").value(1)).andExpect(jsonPath("$.items[0].attempts").value(0));

        as(patch(QUESTIONS + "/" + q), "{\"version\":1,\"content\":\"Câu đã sửa\"}").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        as(patch(QUESTIONS + "/" + q), "{\"version\":1,\"content\":\"Từ tab cũ\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUESTION_CHANGED"));
        as(patch(QUESTIONS + "/" + q), "{\"version\":1,\"content\":\"Câu đã sửa\"}").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2)); // sent again
        as(patch(QUESTIONS + "/" + q), "{\"version\":2,\"content\":\"\"}").andExpect(status().isUnprocessableContent());
        as(post(QUESTIONS + "/" + q + "/versions/1/restore"), "{\"version\":2}").andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Câu gốc")).andExpect(jsonPath("$.version").value(3));
        as(get(QUESTIONS + "/" + q + "/versions"), null).andExpect(jsonPath("$[*].question.content", contains("Câu đã sửa", "Câu gốc")));

        for (String path : List.of(DRAFTS + "/" + d, QUESTIONS + "/" + q)) {
            as(delete(path), null).andExpect(status().isNoContent());
            as(post(path + "/purge"), null).andExpect(status().isNoContent());
            as(post(path + "/restore"), null).andExpect(status().isNotFound());
        }
        view(d).andExpect(status().isNotFound());
        exams("trash=true").andExpect(jsonPath("$.total").value(0));
        take(1, exam);
        call(get(API + "/exams/" + exam + "/result"), learner, "LEARNER", null).andExpect(jsonPath("$.items[0].content").value("Câu gốc")).andExpect(jsonPath("$.attempt.score").value(10.0));
    }

    @Test
    void theBinIsEmptiedAfter30Days() throws Exception {
        use("EL8", "Đại số");
        String old = question("EL8", "Cũ"), young = question("EL8", "Mới"), d = draft("EL8", "Câu");
        for (String path : List.of(QUESTIONS + "/" + old, QUESTIONS + "/" + young, DRAFTS + "/" + d)) as(delete(path), null).andExpect(status().isNoContent());
        jdbc.sql("UPDATE questions SET deleted_at = app_now() - interval '30 days' WHERE id = ?::uuid").param(old).update();
        jdbc.sql("UPDATE exam_drafts SET deleted_at = app_now() - interval '30 days' WHERE id = ?::uuid").param(d).update();
        purgeDue();
        mine("trash=true").andExpect(jsonPath("$.items[*].id", contains(young)));
        view(d).andExpect(status().isNotFound());
    }

    @Test
    void howOftenAQuestionWasRight() throws Exception {
        use("EL9", "Đại số");
        String q = question("EL9", "Câu hay dùng"), d = draft("EL9");
        as(post(DRAFTS + "/" + d + "/questions"), "{\"fromQuestionIds\":[\"" + q + "\"]}").andExpect(status().isCreated());
        for (int i = 0; i < 5; i++) take(i < 3 ? 1 : 0, read(assign(d, plan, UUID.randomUUID(), revision(d)).andExpect(status().isCreated()), "$.examId"));
        mine("").andExpect(jsonPath("$.items[0].exams").value(5)).andExpect(jsonPath("$.items[0].attempts").value(5)).andExpect(jsonPath("$.items[0].right").value(3));
    }

    @Test
    void anExamIsFilledFromASetOfQuestions() throws Exception {
        use("ELF", "Đại số", "Hình học");
        String a = folder("Bộ câu", null), b = folder("Trong", a);
        for (int i = 0; i < 4; i++) write("ELF", i < 3 ? "Đại số" : "Hình học", i < 2 ? 1 : 2, "Câu trong bộ " + i, ",\"folderId\":\"%s\",\"tags\":[\"Đợt 1\"]".formatted(i % 2 == 0 ? a : b)).andExpect(status().isCreated());
        question("ELF", "Câu ngoài bộ");
        question("ELF", "Câu ngoài bộ"); // twice the same: an exam gets it once
        String d = draft("ELF"), cells = "[{\"topicId\":\"%s\",\"difficulty\":1,\"count\":%d},{\"topicId\":\"%s\",\"difficulty\":2,\"count\":%d}]";
        as(post(DRAFTS + "/" + d + "/fill"), ("{\"revision\":1,\"folderId\":\"%s\",\"cells\":" + cells + "}").formatted(a, topics.get("Đại số"), 3, topics.get("Hình học"), 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_QUESTIONS")).andExpect(jsonPath("$.details", hasSize(1))).andExpect(jsonPath("$.details[0].wanted").value(3)).andExpect(jsonPath("$.details[0].available").value(2));
        view(d).andExpect(jsonPath("$.questions", hasSize(0)));
        as(post(DRAFTS + "/" + d + "/fill"), ("{\"revision\":1,\"tag\":\"đợt 1\",\"cells\":" + cells + "}").formatted(topics.get("Đại số"), 2, topics.get("Hình học"), 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].topic", contains("Đại số", "Đại số", "Hình học")));
        // Without a set: everything the tutor may use, except what the exam has.
        as(post(DRAFTS + "/" + d + "/fill"), ("{\"revision\":%d,\"cells\":" + cells + "}").formatted(revision(d), topics.get("Đại số"), 2, topics.get("Đại số"), 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details[0].available").value(1));
        as(post(DRAFTS + "/" + d + "/fill"), ("{\"revision\":%d,\"cells\":" + cells + "}").formatted(revision(d), topics.get("Đại số"), 1, topics.get("Đại số"), 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions", hasSize(5)));
    }

    /** Each class is a request of its own: one that was done stays done, and the others meet the exam as it is by then. */
    @Test
    void twoClassesGetTheSameExamOrTheTutorChooses() throws Exception {
        use("ELG", "Đại số");
        UUID second = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID();
        plan(second, UUID.randomUUID(), tutor, "ELG", "DRAFT", null);
        String d = draft("ELG", "Bản đầu");
        int given = revision(d);
        String exam = read(assign(d, plan, a, given).andExpect(status().isCreated()), "$.examId");
        assign(d, second, b, given).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_NOT_ACTIVE"));
        plan(second, UUID.randomUUID(), tutor, "ELG", "CONFIRMED", null);
        as(patch(DRAFTS + "/" + d + "/questions/" + read(view(d), "$.questions[0].id")), "{\"version\":%d,\"content\":\"Bản sau\"}".formatted((int) read(view(d), "$.questions[0].version"))).andExpect(status().isOk());
        assign(d, plan, a, given).andExpect(status().isCreated()).andExpect(jsonPath("$.examId").value(exam));
        assign(d, second, b, given).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
        // One way: what the first class got.
        int no = read(as(get(DRAFTS + "/" + d + "/uses"), null), "$[0].versionNo");
        as(post(DRAFTS + "/" + d + "/versions/" + no + "/restore"), "{\"revision\":" + revision(d) + "}").andExpect(status().isOk());
        String same = read(assign(d, second, UUID.randomUUID(), revision(d)).andExpect(status().isCreated()), "$.examId");
        assertEquals("Bản đầu", jdbc.sql("SELECT content FROM exam_questions WHERE exam_id = ?::uuid").param(same).query(String.class).single());
        // The other way: what the draft says now.
        as(patch(DRAFTS + "/" + d + "/questions/" + read(view(d), "$.questions[0].id")), "{\"version\":%d,\"content\":\"Bản mới\"}".formatted((int) read(view(d), "$.questions[0].version"))).andExpect(status().isOk());
        String next = read(assign(d, second, UUID.randomUUID(), revision(d)).andExpect(status().isCreated()), "$.examId");
        assertEquals("Bản mới", jdbc.sql("SELECT content FROM exam_questions WHERE exam_id = ?::uuid").param(next).query(String.class).single());
        as(get(DRAFTS + "/" + d + "/uses"), null).andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void everyKindOfQuestionAndNobodyElse() throws Exception {
        use("ELH", "Đại số");
        String essay = read(as(post(QUESTIONS), """
                {"subjectCode":"ELH","levelCode":"THCS","topicId":"%s","difficulty":2,"type":"ESSAY","content":"Chứng minh rằng","body":{"format":"RICH","rubric":[{"id":"a","name":"Ý một","points":1.5},{"id":"b","name":"Ý hai","points":0.5}]}}"""
                .formatted(topics.get("Đại số"))).andExpect(status().isCreated()).andExpect(jsonPath("$.type").value("ESSAY")), "$.id");
        String d = draft("ELH");
        as(post(DRAFTS + "/" + d + "/questions"), "{\"fromQuestionIds\":[\"" + essay + "\"]}").andExpect(status().isCreated()).andExpect(jsonPath("$.questions[0].maxPoints").value(2.0));
        String copy = read(as(post(QUESTIONS + "/" + essay + "/copy"), null).andExpect(status().isCreated()), "$.id");
        mine("").andExpect(jsonPath("$.total").value(2));

        UUID other = UUID.randomUUID();
        String q = QUESTIONS + "/" + copy, x = DRAFTS + "/" + d;
        for (MockHttpServletRequestBuilder r : List.of(delete(q), post(q + "/copy"), post(q + "/restore"), post(q + "/purge"), get(q + "/versions"), get(q + "/uses"),
                delete(x), post(x + "/copy"), post(x + "/restore"), post(x + "/purge"), get(x + "/uses"))) {
            call(r, other, "TUTOR", null).andExpect(status().isNotFound());
        }
        call(patch(q), other, "TUTOR", "{\"starred\":true}").andExpect(status().isNotFound());
        call(patch(x), other, "TUTOR", "{\"starred\":true}").andExpect(status().isNotFound());
        call(post(q + "/versions/1/restore"), other, "TUTOR", "{\"version\":1}").andExpect(status().isNotFound());
        call(post(x + "/fill"), other, "TUTOR", "{\"revision\":1,\"cells\":[{\"topicId\":\"%s\",\"difficulty\":1,\"count\":1}]}".formatted(topics.get("Đại số"))).andExpect(status().isNotFound());
        call(post(QUESTIONS + "/from-draft"), other, "TUTOR", "{\"draftId\":\"%s\",\"questionIds\":[\"%s\"]}".formatted(d, UUID.randomUUID())).andExpect(status().isNotFound());
        call(get(QUESTIONS + "/mine"), other, "TUTOR", null).andExpect(jsonPath("$.total").value(0));
        call(get(QUESTIONS + "/mine"), other, "LEARNER", null).andExpect(status().isForbidden());
        // A question of the shared bank belongs to no tutor.
        importCsv(csv("ELH", 1).replace("Hình học", "Đại số")).andExpect(status().isOk());
        String shared = jdbc.sql("SELECT id::text FROM questions WHERE subject_code = 'ELH' AND owner_tutor_id IS NULL").query(String.class).single();
        as(delete(QUESTIONS + "/" + shared), null).andExpect(status().isNotFound());
        as(patch(QUESTIONS + "/" + shared), "{\"version\":1,\"content\":\"Của tôi\"}").andExpect(status().isNotFound());
        mine("").andExpect(jsonPath("$.items[*].id", not(contains(shared))));
    }
}
