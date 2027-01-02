package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** From a file to a draft the tutor checked, and reading the file again without losing that work. */
class ImportPostgresTest extends CourseworkPostgresTest {
    private static final String IMPORTS = API + "/imports";

    @Autowired TransactionTemplate tx;
    private final UUID tutor = UUID.randomUUID();
    private String file, id, draft;

    private static byte[] sample(String name) throws IOException {
        try (InputStream in = ImportPostgresTest.class.getResourceAsStream("/imports/" + name + ".docx")) { return in.readAllBytes(); }
    }

    private ResultActions create(UUID who, UUID request, String file, String kind, String blocks) throws Exception {
        return call(post(IMPORTS), who, "TUTOR", "{\"clientRequestId\":\"%s\",\"fileIds\":[\"%s\"],\"kind\":\"%s\",\"subject\":\"IMP\",\"level\":\"THCS\",\"blocks\":%s}".formatted(request, file, kind, blocks));
    }

    private ResultActions view() throws Exception { return call(get(IMPORTS + "/" + id), tutor, "TUTOR", null); }

    private ResultActions done() throws Exception {
        for (int i = 0; i < 200 && read(view(), "$.read.status").equals("READING"); i++) Thread.sleep(50);
        return view();
    }

    private ResultActions word(String name) throws Exception {
        file = read(upload(tutor, "TUTOR", UUID.randomUUID(), name + ".docx", sample(name)).andExpect(status().isCreated()), "$.id");
        return started(create(tutor, UUID.randomUUID(), file, "DOCX", "null"));
    }

    private ResultActions started(ResultActions r) throws Exception {
        r.andExpect(status().isCreated());
        id = read(r, "$.id");
        draft = read(r, "$.draftId");
        return done();
    }

    /** Lines on the first page, under each other. An empty one leaves its place free. */
    private String lines(String... texts) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            if (!texts[i].isEmpty()) all.add("{\"id\":\"b%d\",\"no\":%d,\"page\":{\"fileId\":\"%s\",\"index\":0},\"box\":[0.1,%s,0.8,0.03],\"kind\":\"TEXT\",\"text\":\"%s\",\"marks\":[]}"
                    .formatted(all.size() + 1, all.size() + 1, file, 0.04 * i, json(texts[i])));
        }
        return "[" + String.join(",", all) + "]";
    }

    private static String q(int no, String text) { return "Câu " + no + ". " + text + " A. một B. hai C. ba D. bốn"; }

    private ResultActions pages(String... texts) throws Exception {
        file = file(tutor, "TUTOR");
        return started(create(tutor, UUID.randomUUID(), file, "PAGES", lines(texts)));
    }

    private ResultActions again(String... texts) throws Exception { return call(post(IMPORTS + "/" + id + "/retry"), tutor, "TUTOR", "{\"blocks\":" + lines(texts) + "}").andExpect(status().isOk()); }

    private ResultActions draft() throws Exception { return call(get(API + "/drafts/" + draft), tutor, "TUTOR", null); }
    private int revision() throws Exception { return read(draft(), "$.draft.revision"); }
    private List<String> contents() throws Exception { return read(draft(), "$.questions[*].content"); }
    private String at(int position) throws Exception { return read(draft(), "$.questions[" + (position - 1) + "].id"); }
    private ResultActions change(String question, String fields) throws Exception {
        int version = jdbc.sql("SELECT version FROM draft_questions WHERE id = ?::uuid").param(question).query(Integer.class).single();
        return call(patch(API + "/drafts/" + draft + "/questions/" + question), tutor, "TUTOR", "{\"version\":" + version + "," + fields + "}");
    }
    private ResultActions send(String path, String fields) throws Exception { return call(post(path), tutor, "TUTOR", "{\"revision\":" + revision() + (fields.isEmpty() ? "" : "," + fields) + "}"); }

    // ---- reading ----

    @Test
    void aWordFileBecomesADraftToBeRead() throws Exception {
        UUID request = UUID.randomUUID();
        file = read(upload(tutor, "TUTOR", UUID.randomUUID(), "Đề cuối kỳ.docx", sample("ba-phan")), "$.id");
        started(create(tutor, request, file, "DOCX", "null")).andExpect(jsonPath("$.read.status").value("READY")).andExpect(jsonPath("$.appliedNo").value(1)).andExpect(jsonPath("$.pending").value(false))
                .andExpect(jsonPath("$.files[0].name").value("Đề cuối kỳ.docx")).andExpect(jsonPath("$.questions[0].blocks").isNotEmpty());
        draft().andExpect(jsonPath("$.draft.title").value("Đề cuối kỳ")).andExpect(jsonPath("$.draft.layout.sections[*].points", contains(3.0, 4.0, 3.0)))
                .andExpect(jsonPath("$.draft.layout.sections[0].title").value("Trắc nghiệm nhiều lựa chọn")).andExpect(jsonPath("$.questions[0].reviewed").value(false)).andExpect(jsonPath("$.questions[0].origin").value("IMPORT"));
        create(tutor, request, file, "DOCX", "null").andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM exam_drafts WHERE tutor_id = ?").param(tutor).query(Integer.class).single());

        // The same number of another tutor is another import, and nobody else sees this one.
        UUID other = UUID.randomUUID();
        String theirs = read(upload(other, "TUTOR", UUID.randomUUID(), "a.docx", sample("ba-phan")), "$.id");
        assertNotEquals(id, ApiPostgresTest.<String>read(create(other, request, theirs, "DOCX", "null").andExpect(status().isCreated()), "$.id"));
        create(other, UUID.randomUUID(), file, "DOCX", "null").andExpect(status().isNotFound());
        call(get(IMPORTS + "/" + id), other, "TUTOR", null).andExpect(status().isNotFound());
        call(get(IMPORTS + "/" + id + "/changes"), other, "TUTOR", null).andExpect(status().isNotFound());
        call(get(CW + "/files/" + file), other, "TUTOR", null).andExpect(status().isNotFound());
        call(get(IMPORTS + "/" + id), tutor, "LEARNER", null).andExpect(status().isForbidden());
        for (String path : List.of("/retry", "/apply", "/confirm-emphasis", "/keys")) {
            call(post(IMPORTS + "/" + id + path), other, "TUTOR", "{\"revision\":1,\"readNo\":1,\"accept\":[],\"questionIds\":[\"" + at(1) + "\"]}").andExpect(status().isNotFound());
        }
        call(post(API + "/drafts/" + draft + "/questions/" + at(1) + "/split"), other, "TUTOR", "{\"revision\":1,\"blockId\":\"p1\"}").andExpect(status().isNotFound());
        call(post(API + "/drafts/" + draft + "/questions/" + at(1) + "/merge"), other, "TUTOR", "{\"revision\":1}").andExpect(status().isNotFound());
        call(get(IMPORTS + "?draftId=" + draft), tutor, "TUTOR", null).andExpect(jsonPath("$[0].id").value(id));
        call(get(IMPORTS + "?draftId=" + draft), other, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void picturesBecomeFilesOfTheTutor() throws Exception {
        word("bang-va-anh").andExpect(jsonPath("$.read.status").value("READY"));
        List<String> pictures = jdbc.sql("SELECT DISTINCT substring(content FROM '\\(file:([0-9a-f-]{36})\\)') FROM draft_questions WHERE draft_id = ?::uuid AND content LIKE '%(file:%'").param(draft).query(String.class).list();
        assertTrue(!pictures.isEmpty());
        for (String p : pictures) call(get(CW + "/files/" + p), tutor, "TUTOR", null).andExpect(status().isOk());
        int files = jdbc.sql("SELECT count(*) FROM files WHERE owner_id = ?").param(tutor).query(Integer.class).single();
        call(post(IMPORTS + "/" + id + "/retry"), tutor, "TUTOR", "{}").andExpect(status().isOk());
        done().andExpect(jsonPath("$.appliedNo").value(2));
        assertEquals(files, jdbc.sql("SELECT count(*) FROM files WHERE owner_id = ?").param(tutor).query(Integer.class).single());
    }

    @Test
    void aFileWithoutQuestionsSaysSoAndCanBeReadAgain() throws Exception {
        pages("Chỉ có một đoạn văn").andExpect(jsonPath("$.read.status").value("FAILED")).andExpect(jsonPath("$.read.errorCode").value("NO_QUESTIONS")).andExpect(jsonPath("$.appliedNo").value(nullValue()));
        again(q(1, "x?"), q(2, "y?"));
        done().andExpect(jsonPath("$.appliedNo").value(2));
        assertEquals(List.of("x?", "y?"), contents());
        again(q(1, "x?"), q(2, "y?"));
        done().andExpect(jsonPath("$.appliedNo").value(3)).andExpect(jsonPath("$.questions", hasSize(2)));
        assertEquals(List.of("x?", "y?"), contents());
    }

    @Test
    void whatTheBrowserSendsIsChecked() throws Exception {
        file = file(tutor, "TUTOR");
        create(tutor, UUID.randomUUID(), file, "PAGES", "null").andExpect(status().isBadRequest());
        create(tutor, UUID.randomUUID(), file, "DOCX", "null").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMPORT_FILES"));
        create(tutor, UUID.randomUUID(), file, "PAGES", lines(q(1, "x?")).replace(file, UUID.randomUUID().toString())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_BLOCKS"));
        create(tutor, UUID.randomUUID(), file, "PAGES", lines(q(1, "x?")).replace("0.03", "7")).andExpect(status().isBadRequest());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exam_drafts WHERE tutor_id = ?").param(tutor).query(Integer.class).single());
    }

    // ---- reading again ----

    @Test
    void whatTheTutorDidStaysWhenTheFileIsReadAgain() throws Exception {
        pages("", q(1, "một?"), q(2, "hai?"), q(3, "ba?"), q(4, "bốn?"), q(5, "năm?"));
        String third = at(3);
        change(third, "\"content\":\"Câu ba của tôi\"").andExpect(status().isOk());
        send(API + "/drafts/" + draft + "/questions/bulk", "\"ids\":[\"" + at(5) + "\"],\"action\":\"DELETE\"").andExpect(status().isOk());
        // One more question above the others, the numbers all move on.
        again(q(1, "không?"), q(2, "một?"), q(3, "hai?"), q(4, "ba đọc lại?"), q(5, "bốn khác?"), q(6, "năm?"));
        done().andExpect(jsonPath("$.appliedNo").value(1)).andExpect(jsonPath("$.pending").value(true));
        ResultActions changes = call(get(IMPORTS + "/" + id + "/changes"), tutor, "TUTOR", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].change", contains("ADDED", "CHANGED", "CHANGED", "DELETED"))).andExpect(jsonPath("$.items[*].chosen", contains(true, false, true, false)));
        List<String> chosen = read(changes, "$.items[?(@.chosen == true)].key");
        String accept = "\"accept\":[\"" + String.join("\",\"", chosen) + "\"]";
        call(post(IMPORTS + "/" + id + "/apply"), tutor, "TUTOR", "{\"revision\":1,\"readNo\":2," + accept + "}").andExpect(status().isConflict());
        send(IMPORTS + "/" + id + "/apply", "\"readNo\":1," + accept).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_OUTDATED"));
        send(IMPORTS + "/" + id + "/apply", "\"readNo\":2," + accept).andExpect(status().isOk()).andExpect(jsonPath("$.pending").value(false));
        assertEquals(List.of("không?", "một?", "hai?", "Câu ba của tôi", "bốn khác?"), contents());
        assertEquals(third, at(4));
        assertEquals("BEFORE_IMPORT", jdbc.sql("SELECT reason FROM draft_versions WHERE draft_id = ?::uuid ORDER BY no DESC LIMIT 1").param(draft).query(String.class).single());

        // The places moved with the questions: reading the same again finds only what the tutor did.
        again(q(1, "không?"), q(2, "một?"), q(3, "hai?"), q(4, "ba đọc lại?"), q(5, "bốn khác?"), q(6, "năm?"));
        done();
        call(get(IMPORTS + "/" + id + "/changes"), tutor, "TUTOR", null).andExpect(jsonPath("$.items[*].change", contains("DELETED")));
    }

    /** Another order is the tutor's work too, also when nothing else differs or a question comes in between. */
    @Test
    void theOrderOfTheTutorStays() throws Exception {
        pages("", q(1, "một?"), q(2, "hai?"), q(3, "ba?"));
        call(put(API + "/drafts/" + draft + "/order"), tutor, "TUTOR", "{\"revision\":%d,\"questionIds\":[\"%s\",\"%s\",\"%s\"]}".formatted(revision(), at(3), at(1), at(2))).andExpect(status().isOk());
        assertEquals(List.of("ba?", "một?", "hai?"), contents());
        again("", q(1, "một?"), q(2, "hai?"), q(3, "ba?"));
        done();
        assertEquals(List.of("ba?", "một?", "hai?"), contents());

        again("", q(1, "một?"), q(2, "hai?"), q(3, "ba?"), q(4, "bốn?"), q(5, "năm?"));
        done();
        ResultActions changes = call(get(IMPORTS + "/" + id + "/changes"), tutor, "TUTOR", null);
        List<String> added = read(changes, "$.items[*].key");
        if (!added.isEmpty()) send(IMPORTS + "/" + id + "/apply", "\"readNo\":3,\"accept\":[\"" + String.join("\",\"", added) + "\"]").andExpect(status().isOk());
        assertEquals(List.of("ba?", "bốn?", "năm?", "một?", "hai?"), contents());
    }

    /** On pages a new question may get the name that one of the last reading had. */
    @Test
    void aQuestionThatCameAndOneThatWentUnderTheSameName() throws Exception {
        pages(q(1, "một?"), q(2, "hai?"));
        change(at(1), "\"content\":\"Của tôi\"").andExpect(status().isOk());
        again("", "", "", "", "", "", "", "", q(1, "khác?"));
        done().andExpect(jsonPath("$.pending").value(true));
        ResultActions changes = call(get(IMPORTS + "/" + id + "/changes"), tutor, "TUTOR", null).andExpect(jsonPath("$.items[*].change", contains("ADDED", "REMOVED", "REMOVED")));
        List<String> keys = read(changes, "$.items[*].key");
        assertEquals(3, new HashSet<>(keys).size());
        send(IMPORTS + "/" + id + "/apply", "\"readNo\":2,\"accept\":[\"" + String.join("\",\"", keys) + "\"]").andExpect(status().isOk());
        assertEquals(List.of("khác?"), contents());
    }

    @Test
    void onlyTheLastReadingCountsAndADraftChangedMeanwhileIsNotTouched() throws Exception {
        pages(q(1, "một?"));
        CompletableFuture<Void> first = new CompletableFuture<>();
        tx.executeWithoutResult(t -> { // nothing can finish while the draft is held
            jdbc.sql("SELECT 1 FROM exam_drafts WHERE id = ?::uuid FOR UPDATE").param(draft).query(Integer.class).single();
            CompletableFuture.runAsync(() -> {
                try {
                    again(q(1, "cũ?"));
                    again(q(1, "mới?"));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).join();
            first.complete(null);
        });
        done().andExpect(jsonPath("$.read.no").value(3)).andExpect(jsonPath("$.appliedNo").value(3));
        assertEquals(List.of("mới?"), contents());
        assertEquals("SUPERSEDED", jdbc.sql("SELECT error_code FROM exam_import_reads WHERE import_id = ?::uuid AND no = 2").param(id).query(String.class).single());

        tx.executeWithoutResult(t -> {
            jdbc.sql("UPDATE exam_drafts SET revision = revision + 1 WHERE id = ?::uuid").param(draft).update();
            CompletableFuture.runAsync(() -> {
                try {
                    again(q(1, "mới hơn?"));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).join();
        });
        done().andExpect(jsonPath("$.pending").value(true));
        assertEquals(List.of("mới?"), contents());
    }

    @Test
    void aReadingThatNeverEndsIsGivenUp() throws Exception {
        pages(q(1, "một?"));
        jdbc.sql("UPDATE exam_import_reads SET status = 'READING', started_at = clock_timestamp() - interval '6 minutes' WHERE import_id = ?::uuid").param(id).update();
        view().andExpect(jsonPath("$.read.status").value("FAILED")).andExpect(jsonPath("$.read.errorCode").value("READ_TIMEOUT"));
    }

    // ---- problems ----

    @Test
    void noWayAroundAProblem() throws Exception {
        pages(q(1, "một?"), "Đáp án: A", q(2, "hai?"));
        String good = at(1), bad = at(2);
        draft().andExpect(jsonPath("$.questions[0].problems", hasSize(0))).andExpect(jsonPath("$.questions[1].problems", contains("ANSWER_MISSING")));
        send(API + "/drafts/" + draft + "/questions/bulk", "\"ids\":[\"%s\",\"%s\"],\"action\":\"MARK_READ\"".formatted(good, bad)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HAS_PROBLEMS"))
                .andExpect(jsonPath("$.details[0].questionId").value(bad));
        draft().andExpect(jsonPath("$.questions[*].reviewed", contains(false, false)));
        change(bad, "\"reviewed\":true").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HAS_PROBLEMS"));
        call(get(API + "/drafts/" + draft + "/validation"), tutor, "TUTOR", null).andExpect(jsonPath("$.issues[*].code", hasItem("UNRESOLVED")));

        String copy = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromDraftId\":\"" + draft + "\"}").andExpect(status().isCreated()), "$.draft.id");
        call(get(API + "/drafts/" + copy), tutor, "TUTOR", null).andExpect(jsonPath("$.questions[1].problems", contains("ANSWER_MISSING"))).andExpect(jsonPath("$.questions[1].reviewed").value(false));

        change(bad, "\"correct\":\"C\",\"reviewed\":true").andExpect(status().isOk()).andExpect(jsonPath("$.question.problems", hasSize(0))).andExpect(jsonPath("$.question.reviewed").value(true));
        send(API + "/drafts/" + draft + "/questions/bulk", "\"ids\":[\"" + good + "\"],\"action\":\"MARK_READ\"").andExpect(status().isOk());
        draft().andExpect(jsonPath("$.questions[*].reviewed", contains(true, true)));
    }

    @Test
    void emphasisIsConfirmedOnlyWhereNothingElseIsOpen() throws Exception {
        word("dam-va-bang").andExpect(jsonPath("$.read.status").value("READY"));
        List<String> unsure = read(draft(), "$.questions[?(@.problems == ['ANSWER_UNCERTAIN'])].id");
        List<String> other = read(draft(), "$.questions[?(!(@.problems == ['ANSWER_UNCERTAIN']))].id");
        if (!other.isEmpty()) send(IMPORTS + "/" + id + "/confirm-emphasis", "\"questionIds\":[\"" + other.getFirst() + "\"]").andExpect(status().isConflict());
        if (unsure.isEmpty()) return;
        send(IMPORTS + "/" + id + "/confirm-emphasis", "\"questionIds\":[\"" + unsure.getFirst() + "\"]").andExpect(status().isOk());
        String suggested = jdbc.sql("SELECT suggested FROM import_questions WHERE question_id = ?::uuid").param(unsure.getFirst()).query(String.class).single();
        draft().andExpect(jsonPath("$.questions[?(@.id == '" + unsure.getFirst() + "')].correct", contains(suggested)))
                .andExpect(jsonPath("$.questions[?(@.id == '" + unsure.getFirst() + "')].problems.length()", contains(0)));
    }

    @Test
    void aTableThatCountsDifferentlyIsPutRight() throws Exception {
        pages(q(1, "một?"), q(2, "hai?"), q(3, "ba?"), "BẢNG ĐÁP ÁN", "2.A 3.B 4.C");
        change(at(3), "\"correct\":\"D\"").andExpect(status().isOk());
        send(IMPORTS + "/" + id + "/keys", "\"offset\":1").andExpect(status().isOk()).andExpect(jsonPath("$.keyTable.keys[0].question").isNotEmpty());
        draft().andExpect(jsonPath("$.questions[*].correct", contains("A", "B", "D"))).andExpect(jsonPath("$.questions[0].problems", hasSize(0))).andExpect(jsonPath("$.questions[0].reviewed").value(false));
    }

    // ---- apart and together ----

    @Test
    void aQuestionIsTakenApartAndPutTogether() throws Exception {
        pages("Câu 1. Đọc rồi trả lời.", "Tính 1 + 1.", "A. 1 B. 2 C. 3 D. 4", q(2, "hai?"));
        String first = at(1);
        send(API + "/drafts/" + draft + "/questions/" + first + "/split", "\"blockId\":\"b1\"").andExpect(status().isBadRequest());
        send(API + "/drafts/" + draft + "/questions/" + first + "/split", "\"blockId\":\"b2\"").andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(3)));
        draft().andExpect(jsonPath("$.questions[*].content", contains("Đọc rồi trả lời.", "Tính 1 + 1.", "hai?"))).andExpect(jsonPath("$.questions[1].options", hasSize(4))).andExpect(jsonPath("$.questions[0].type").value("ESSAY"));
        send(API + "/drafts/" + draft + "/questions/" + first + "/merge", "").andExpect(status().isOk());
        draft().andExpect(jsonPath("$.questions", hasSize(2))).andExpect(jsonPath("$.questions[0].options", hasSize(4))).andExpect(jsonPath("$.questions[0].type").value("MULTIPLE_CHOICE"));
        send(API + "/drafts/" + draft + "/questions/" + at(2) + "/merge", "").andExpect(status().isBadRequest());
        call(post(API + "/drafts/" + draft + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision() + "}").andExpect(status().isOk());
        assertEquals(2, contents().size());
    }
}
