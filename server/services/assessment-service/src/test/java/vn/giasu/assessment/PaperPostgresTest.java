package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** An exam taken on pictures of its pages with an answer sheet beside them. */
class PaperPostgresTest extends TakenExamsPostgresTest {
    private static final String FILES = "/api/v1/coursework/files/";

    private String file(UUID owner, String mime, String sha) {
        return jdbc.sql("INSERT INTO files (owner_id, client_id, name, mime, size, sha256, data) VALUES (?, gen_random_uuid(), 'trang', ?, 1, ?, '\\x00') RETURNING id::text")
                .params(owner, mime, sha).query(String.class).single();
    }
    private String picture() { return file(tutor, "image/jpeg", UUID.randomUUID().toString()); }

    private int opens(String file, UUID who, String role) throws Exception { return call(get(FILES + file), who, role, null).andReturn().getResponse().getStatus(); }

    private String draft(String subject) throws Exception {
        return read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"" + subject + "\",\"levelCode\":\"THCS\",\"title\":\"Đề giấy\"}").andExpect(status().isCreated()), "$.draft.id");
    }
    private ResultActions view(String draft) throws Exception { return call(get(API + "/drafts/" + draft), tutor, "TUTOR", null); }
    private int revision(String draft) throws Exception { return read(view(draft), "$.draft.revision"); }

    private ResultActions pages(String draft, String... pages) throws Exception {
        return call(put(API + "/drafts/" + draft + "/paper"), tutor, "TUTOR", "{\"revision\":%d,\"pages\":[%s]}".formatted(revision(draft),
                Arrays.stream(pages).map(p -> p.contains("<") ? "{\"fileId\":\"%s\",\"replaces\":\"%s\"}".formatted((Object[]) p.split("<")) : "{\"fileId\":\"" + p + "\"}").collect(Collectors.joining(","))));
    }
    private ResultActions sheet(String draft, String rows) throws Exception {
        return call(post(API + "/drafts/" + draft + "/answer-sheet"), tutor, "TUTOR", "{\"revision\":%d,\"rows\":[%s]}".formatted(revision(draft), rows));
    }
    private String row(String type, int count, double points, int page) {
        return "{\"type\":\"%s\",\"count\":%d,\"points\":%s,\"page\":%d,\"topicId\":\"%s\"}".formatted(type, count, points, page, topics.get("Đại số"));
    }
    private ResultActions checked(String draft) throws Exception { return call(post(API + "/drafts/" + draft + "/paper/check"), tutor, "TUTOR", "{\"revision\":" + revision(draft) + "}"); }
    private ResultActions change(String draft, int index, String fields) throws Exception {
        ResultActions now = view(draft);
        return call(patch(API + "/drafts/" + draft + "/questions/" + read(now, "$.questions[" + index + "].id")), tutor, "TUTOR",
                "{\"version\":%d,%s}".formatted((int) read(now, "$.questions[" + index + "].version"), fields));
    }
    /** Changes parts of the body as the page does: it sends the whole body back. */
    private ResultActions body(String draft, int index, String sql) throws Exception {
        String id = read(view(draft), "$.questions[" + index + "].id");
        return change(draft, index, "\"body\":" + jdbc.sql("SELECT (body || '" + sql + "'::jsonb)::text FROM draft_questions WHERE id = ?::uuid").param(id).query(String.class).single());
    }
    private ResultActions region(String draft, int index, String file) throws Exception {
        return call(put(API + "/drafts/" + draft + "/questions/" + read(view(draft), "$.questions[" + index + "].id") + "/region"), tutor, "TUTOR",
                "{\"revision\":%d,\"fileId\":%s,\"box\":[0.1,0.2,0.8,0.1]}".formatted(revision(draft), file == null ? "null" : "\"" + file + "\""));
    }
    private ResultActions assign(String draft, boolean shuffle) throws Exception {
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":%b}"
                .formatted(UUID.randomUUID(), plan, revision(draft), shuffle));
    }
    private ResultActions validation(String draft) throws Exception { return call(get(API + "/drafts/" + draft + "/validation"), tutor, "TUTOR", null); }

    /** Two pages, three questions on the first and two on the second, with their keys. */
    private String ready(String subject, String one, String two) throws Exception {
        String d = draft(subject);
        pages(d, one, two).andExpect(status().isOk());
        sheet(d, row("MULTIPLE_CHOICE", 3, 1, 1) + "," + row("TRUE_FALSE", 1, 4, 2) + "," + row("SHORT_ANSWER", 1, 3, 2)).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) body(d, i, "{\"correct\":\"" + "BCA".charAt(i) + "\"}").andExpect(status().isOk());
        body(d, 3, "{\"correct\":\"A1B0C0D1\"}").andExpect(status().isOk());
        body(d, 4, "{\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"2,5\"}]}").andExpect(status().isOk());
        return d;
    }

    @Test
    void theSheetFollowsThePages() throws Exception {
        use("PP1", "Đại số");
        String one = picture(), two = picture(), d = ready("PP1", one, two);
        view(d).andExpect(jsonPath("$.draft.paper.pages[*].fileId", contains(one, two))).andExpect(jsonPath("$.draft.layout.sections[*].points", contains(nullValue(), nullValue(), nullValue())))
                .andExpect(jsonPath("$.questions[*].body.paper.no", contains(1, 2, 3, 4, 5))).andExpect(jsonPath("$.questions[*].body.paper.page", contains(1, 1, 1, 2, 2)))
                .andExpect(jsonPath("$.questions[3].body.paper.fileId").value(two)).andExpect(jsonPath("$.questions[0].maxPoints").value(1.0))
                .andExpect(jsonPath("$.questions[0].body.options", hasSize(4))).andExpect(jsonPath("$.questions[0].body.fixedOrder").value(true));
        // A part may begin with 1 again, as in the national exam, and may have more options.
        sheet(d, "{\"type\":\"MULTI_SELECT\",\"count\":2,\"options\":5,\"points\":0.5,\"page\":2,\"first\":1,\"title\":\"Phần cuối\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[5].body.paper.no").value(1)).andExpect(jsonPath("$.questions[5].body.options", hasSize(5))).andExpect(jsonPath("$.draft.layout.sections[3].title").value("Phần cuối"));
        sheet(d, row("MULTIPLE_CHOICE", 1, 1, 3)).andExpect(status().isBadRequest());
        sheet(d, row("MULTIPLE_CHOICE", 50, 1, 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_FULL"));

        // The page of a question is one of the exam; which file that is, the server knows.
        body(d, 0, "{\"paper\":{\"fileId\":\"" + UUID.randomUUID() + "\",\"page\":2,\"no\":9}}").andExpect(status().isOk())
                .andExpect(jsonPath("$.question.body.paper.fileId").value(two)).andExpect(jsonPath("$.question.body.paper.no").value(9));
        body(d, 0, "{\"paper\":{\"page\":3,\"no\":9}}").andExpect(status().isBadRequest());
        body(d, 0, "{\"paper\":null}").andExpect(status().isOk()).andExpect(jsonPath("$.question.body.paper.no").value(9));

        // Turning the pages around moves the questions along; a page that has questions does not go away.
        pages(d, two, one).andExpect(status().isOk()).andExpect(jsonPath("$.questions[1].body.paper.page").value(2)).andExpect(jsonPath("$.questions[3].body.paper.page").value(1));
        pages(d, two).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAGE_IN_USE"));
        pages(d).andExpect(status().isConflict());
        call(post(API + "/drafts/" + d + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        String drawn = picture();
        pages(d, two, drawn + "<" + one).andExpect(status().isOk()).andExpect(jsonPath("$.questions[1].body.paper.fileId").value(drawn));
        checked(d).andExpect(status().isOk());
        call(post(API + "/drafts/" + d + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision(d) + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.paper.pages[*].fileId", contains(two, one))).andExpect(jsonPath("$.draft.paper.checkedAt").value(nullValue()));
        assertEquals(200, opens(drawn, tutor, "TUTOR")); // a saved version still has it
    }

    @Test
    void bothWaysOfTakingAnExamGiveTheSameScore() throws Exception {
        use("PP2", "Đại số");
        String one = picture(), two = picture(), d = ready("PP2", one, two);
        validation(d).andExpect(jsonPath("$.ready").value(false)).andExpect(jsonPath("$.issues[*].code", contains("PAPER_NOT_CHECKED", "REGION_MISSING")));
        assign(d, false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.details[*].code", hasItem("PAPER_NOT_CHECKED")));
        checked(d).andExpect(status().isOk()).andExpect(jsonPath("$.draft.paper.checkedAt").isNotEmpty());
        validation(d).andExpect(jsonPath("$.ready").value(true)).andExpect(jsonPath("$.issues", hasSize(1))).andExpect(jsonPath("$.issues[0].message").value("5 câu chưa khoanh vùng, học sinh sẽ không luyện lại riêng được"));
        assign(d, true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAPER_FIXED"));
        String paper = read(assign(d, false).andExpect(status().isCreated()), "$.examId");

        String typed = draft("PP2");
        for (String q : List.of(choice("B"), choice("C"), choice("A"), "\"type\":\"TRUE_FALSE\",\"maxPoints\":4,\"body\":{\"correct\":\"A1B0C0D1\"," + options("a", "b", "c", "d") + "}",
                "\"type\":\"SHORT_ANSWER\",\"maxPoints\":3,\"body\":{\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"2,5\"}]}")) {
            call(post(API + "/drafts/" + typed + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"%s\",\"difficulty\":1,\"content\":\"Câu %s\",%s}}".formatted(topics.get("Đại số"), UUID.randomUUID(), q)).andExpect(status().isCreated());
        }
        String section = UUID.randomUUID().toString();
        call(put(API + "/drafts/" + typed + "/layout"), tutor, "TUTOR", "{\"revision\":%d,\"sections\":[{\"id\":\"%s\"}],\"stimuli\":[]}".formatted(revision(typed), section)).andExpect(status().isOk());
        String usual = read(assign(typed, false).andExpect(status().isCreated()), "$.examId");

        assertEquals(404, opens(one, learner, "LEARNER")); // not begun
        for (String exam : List.of(paper, usual)) {
            ResultActions begun = call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
            if (exam.equals(paper)) {
                begun.andExpect(jsonPath("$.pages", contains(one, two))).andExpect(jsonPath("$.items[*].paper.no", contains(1, 2, 3, 4, 5))).andExpect(jsonPath("$.items[3].paper.page").value(2));
                assertEquals(List.of(200, 200), List.of(opens(one, learner, "LEARNER"), opens(two, learner, "LEARNER")));
            } else {
                begun.andExpect(jsonPath("$.pages", hasSize(0))).andExpect(jsonPath("$.items[0].paper").value(nullValue()));
            }
            call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", """
                    {"answers":[{"position":1,"choice":"B"},{"position":2,"choice":"D"},{"position":3,"choice":"A"},{"position":4,"choice":"A1B0C1D1"},{"position":5,"choice":"2.5"}]}""").andExpect(status().isOk())
                    .andExpect(jsonPath("$.attempt.score").value(7.0)).andExpect(jsonPath("$.pages", hasSize(exam.equals(paper) ? 2 : 0)));
        }
        call(patch(API + "/exams/" + paper), tutor, "TUTOR", "{\"answersReleased\":false}").andExpect(status().isOk());
        call(get(API + "/exams/" + paper + "/result"), learner, "LEARNER", null).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.pages", hasSize(0)));
        // The same place on the pages of another exam is another question.
        String other = ready("PP2", picture(), picture());
        assertEquals(10, jdbc.sql("SELECT count(DISTINCT question_key(type, content, body, '')) FROM draft_questions WHERE draft_id IN (?::uuid, ?::uuid)").params(d, other).query(Integer.class).single());
        // A copy is taken on the same pages.
        call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromExamId\":\"" + paper + "\"}").andExpect(status().isCreated()).andExpect(jsonPath("$.draft.paper.pages", hasSize(2))).andExpect(jsonPath("$.questions", hasSize(5)));
    }

    private static String options(String... texts) {
        return "\"options\":[" + Arrays.stream(texts).map(t -> "{\"id\":\"%c\",\"text\":\"%s\"}".formatted(Character.toUpperCase(t.charAt(0)), t)).collect(Collectors.joining(",")) + "]";
    }
    private static String choice(String right) { return "\"maxPoints\":1,\"body\":{\"correct\":\"" + right + "\"," + options("a", "b", "c", "d") + "}"; }

    @Test
    void theSourceOfAnExamIsNeverAPage() throws Exception {
        use("PP3", "Đại số");
        String sha = UUID.randomUUID().toString(), source = file(tutor, "image/jpeg", sha), twin = file(tutor, "image/png", sha), good = picture(), d = draft("PP3");
        jdbc.sql("UPDATE files SET source_at = app_now() WHERE id = ?::uuid").param(source).update();
        pages(d, source).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOURCE_FILE"));
        pages(d, good, twin).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOURCE_FILE"));
        pages(d, file(tutor, "application/pdf", "x")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE"));
        pages(d, file(UUID.randomUUID(), "image/jpeg", "y")).andExpect(status().isNotFound());
        pages(d, good, good).andExpect(status().isBadRequest());
        pages(d, good).andExpect(status().isOk());
        sheet(d, row("MULTIPLE_CHOICE", 1, 1, 1)).andExpect(status().isOk());
        region(d, 0, twin).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOURCE_FILE"));
        body(d, 0, "{\"correct\":\"A\"}").andExpect(status().isOk());
        checked(d);
        String exam = read(assign(d, false).andExpect(status().isCreated()), "$.examId");
        for (ResultActions r : List.of(call(get(API + "/exams/" + exam), learner, "LEARNER", null), call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null),
                call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", "{\"answers\":[]}"), call(get(API + "/exams/" + exam + "/result"), learner, "LEARNER", null))) {
            assertFalse(body(r.andExpect(status().isOk())).contains(source));
        }
        assertEquals(List.of(404, 404), List.of(opens(source, learner, "LEARNER"), opens(twin, learner, "LEARNER")));
        call(get(API + "/drafts/" + d), learner, "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void onlyASheetQuestionGoesWithPages() throws Exception {
        use("PP4", "Đại số");
        String d = ready("PP4", picture(), picture()), typed = draft("PP4");
        String question = read(call(post(API + "/drafts/" + typed + "/questions"), tutor, "TUTOR", "{\"question\":{\"content\":\"Gõ tay\"}}").andExpect(status().isCreated()), "$.questions[0].id");
        for (String json : List.of("{}", "{\"fromQuestionIds\":[\"" + question + "\"]}", "{\"question\":{\"content\":\"x\"}}")) {
            call(post(API + "/drafts/" + d + "/questions"), tutor, "TUTOR", json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAPER_FIXED"));
        }
        String first = read(view(d), "$.questions[0].id");
        call(post(API + "/drafts/" + d + "/questions/bulk"), tutor, "TUTOR", "{\"revision\":%d,\"action\":\"DUPLICATE\",\"ids\":[\"%s\"]}".formatted(revision(d), first)).andExpect(status().isBadRequest());
        call(post(API + "/drafts/" + d + "/ai-tasks"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"action\":\"GENERATE\"}".formatted(UUID.randomUUID())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAPER_FIXED"));
        pages(typed, picture()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAPER_NEEDS_EMPTY"));
        sheet(typed, row("MULTIPLE_CHOICE", 1, 1, 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_PAPER"));
        checked(typed).andExpect(status().isConflict());
        // Undoing a delete puts a question of the sheet back.
        String body = jdbc.sql("SELECT body::text FROM draft_questions WHERE id = ?::uuid").param(first).query(String.class).single();
        call(post(API + "/drafts/" + d + "/questions/bulk"), tutor, "TUTOR", "{\"revision\":%d,\"action\":\"DELETE\",\"ids\":[\"%s\"]}".formatted(revision(d), first)).andExpect(status().isOk());
        call(post(API + "/drafts/" + d + "/questions"), tutor, "TUTOR", "{\"position\":1,\"sectionId\":\"" + read(view(d), "$.questions[0].sectionId") + "\",\"question\":{\"maxPoints\":1,\"body\":" + body + "}}").andExpect(status().isCreated()).andExpect(jsonPath("$.questions[0].body.paper.no").value(1));

        UUID other = UUID.randomUUID();
        for (var r : List.of(put(API + "/drafts/" + d + "/paper"), post(API + "/drafts/" + d + "/paper/check"), post(API + "/drafts/" + d + "/answer-sheet"), put(API + "/drafts/" + d + "/questions/" + first + "/region"))) {
            call(r, other, "TUTOR", "{\"revision\":1,\"pages\":[],\"rows\":[" + row("ESSAY", 1, 1, 1) + "]}").andExpect(status().isNotFound());
        }
    }

    @Test
    void aFramedQuestionCanBeUsedByItself() throws Exception {
        use("PP5", "Đại số");
        String one = picture(), two = picture(), d = ready("PP5", one, two), cut = picture(), elsewhere = draft("PP5");
        checked(d);
        region(d, 0, cut).andExpect(status().isOk()).andExpect(jsonPath("$.question.content").value("![Câu 1](file:" + cut + ")")).andExpect(jsonPath("$.question.body.format").value("RICH"))
                .andExpect(jsonPath("$.question.body.paper.box", contains(0.1, 0.2, 0.8, 0.1)));
        view(d).andExpect(jsonPath("$.draft.paper.checkedAt").isNotEmpty());
        validation(d).andExpect(jsonPath("$.issues[*].message", contains("4 câu chưa khoanh vùng, học sinh sẽ không luyện lại riêng được")));
        List<String> ids = read(view(d), "$.questions[*].id");
        call(post(API + "/drafts/" + elsewhere + "/questions"), tutor, "TUTOR", "{\"fromQuestionIds\":[\"" + ids.get(1) + "\"]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REGION_MISSING"));
        call(post(API + "/drafts/" + elsewhere + "/questions"), tutor, "TUTOR", "{\"fromQuestionIds\":[\"" + ids.get(0) + "\"]}").andExpect(status().isCreated());
        call(put(API + "/drafts/" + elsewhere + "/layout"), tutor, "TUTOR", "{\"revision\":%d,\"sections\":[{\"id\":\"%s\"}],\"stimuli\":[]}".formatted(revision(elsewhere), UUID.randomUUID())).andExpect(status().isOk());
        call(get(API + "/drafts/" + elsewhere + "/validation?shuffle=true"), tutor, "TUTOR", null).andExpect(jsonPath("$.ready").value(true));
        String exam = read(assign(elsewhere, true).andExpect(status().isCreated()), "$.examId");
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(jsonPath("$.pages", hasSize(0))).andExpect(jsonPath("$.items[0].paper").value(nullValue()));
        assertEquals(List.of(200, 404), List.of(opens(cut, learner, "LEARNER"), opens(one, learner, "LEARNER"))); // never the page: it has the other questions
        assertEquals("ABCD", jdbc.sql("SELECT i.option_order FROM attempt_items i JOIN attempts a ON a.id = i.attempt_id WHERE a.exam_id = ?::uuid").param(exam).query(String.class).single());

        // A page drawn again may hide what the old cut still shows.
        pages(d, picture() + "<" + one, two).andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].content").value("")).andExpect(jsonPath("$.questions[0].body.paper.box", hasSize(4)))
                .andExpect(jsonPath("$.draft.paper.checkedAt").value(nullValue()));
        region(d, 0, cut).andExpect(status().isOk());
        region(d, 0, null).andExpect(status().isOk()).andExpect(jsonPath("$.question.content").value(""));
    }

    @Test
    void aSourceSharedWithLearnersIsTold() throws Exception {
        use("PP6", "Đại số");
        String sha = UUID.randomUUID().toString(), source = file(tutor, "application/pdf", sha), twin = file(tutor, "application/pdf", sha), d = draft("PP6");
        UUID read = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.sql("INSERT INTO exam_imports (id, tutor_id, client_request_id, draft_id, kind) VALUES (?, ?, gen_random_uuid(), ?::uuid, 'PAGES')").params(read, tutor, d).update();
        jdbc.sql("INSERT INTO file_uses (kind, ref_id, file_id, position) VALUES ('IMPORT', ?, ?::uuid, 0), ('VERSION', ?, ?::uuid, 0)").params(read, source, version, twin).update();
        validation(d).andExpect(jsonPath("$.issues[*].code", not(hasItem("SOURCE_SHARED"))));
        UUID item = UUID.randomUUID();
        jdbc.sql("INSERT INTO library_items (id, tutor_id, kind, title) VALUES (?, ?, 'DOC', 'Đề')").params(item, tutor).update();
        jdbc.sql("INSERT INTO item_versions (id, item_id, no) VALUES (?, ?, 1)").params(version, item).update();
        jdbc.sql("""
                INSERT INTO material_shares (id, batch_id, item_id, version_id, tutor_id, learner_id, scope, course_id, mode, can_download, released_at)
                VALUES (gen_random_uuid(), gen_random_uuid(), ?, ?, ?, ?, 'COURSE', ?, 'NOW', true, app_now())""").params(item, version, tutor, learner, plan).update();
        validation(d).andExpect(jsonPath("$.issues[?(@.code == 'SOURCE_SHARED')].level", contains("WARNING")));
        pages(d, picture()).andExpect(status().isConflict()); // what is read from the file would come between the questions of the sheet
        assertTrue(jdbc.sql("UPDATE material_shares SET revoked_at = app_now() WHERE version_id = ?").param(version).update() > 0);
        validation(d).andExpect(jsonPath("$.issues[*].code", not(hasItem("SOURCE_SHARED"))));
    }
}
