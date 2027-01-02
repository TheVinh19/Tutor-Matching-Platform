package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Drafts in sections, with texts that several questions share, up to the exam and its score. */
class LayoutPostgresTest extends ApiPostgresTest {
    static final String ONE = UUID.randomUUID().toString(), TWO = UUID.randomUUID().toString(), TEXT = UUID.randomUUID().toString();
    final UUID tutor = UUID.randomUUID(), learner = UUID.randomUUID(), plan = UUID.randomUUID();
    String draft, topic;

    void use(String subject) throws Exception {
        plan(plan, learner, tutor, subject, "CONFIRMED", null);
        topic = topic(subject, "Đại số");
        draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\"}"), "$.draft.id");
    }

    ResultActions view(String id) throws Exception { return call(get(API + "/drafts/" + id), tutor, "TUTOR", null); }

    int revision() throws Exception { return read(view(draft), "$.draft.revision"); }

    List<String> ids() throws Exception { return read(view(draft), "$.questions[*].id"); }

    /** where: more fields next to the question, such as its section. */
    String add(String type, String body, String fields, String where) throws Exception {
        List<String> before = ids();
        List<String> after = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR",
                "{\"question\":{\"topicId\":\"%s\",\"type\":\"%s\",\"content\":\"Câu %s\",\"body\":%s%s}%s}".formatted(topic, type, UUID.randomUUID(), body, fields, where))
                .andExpect(status().isCreated()), "$.questions[*].id");
        return after.stream().filter(q -> !before.contains(q)).findFirst().orElseThrow();
    }

    static String options(int n, String correct) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.add("{\"id\":\"%c\",\"text\":\"ý %d\"}".formatted('A' + i, i));
        return "{\"options\":[" + String.join(",", all) + "],\"correct\":\"" + correct + "\"}";
    }

    ResultActions layout(String sections, String stimuli) throws Exception {
        return call(put(API + "/drafts/" + draft + "/layout"), tutor, "TUTOR", "{\"revision\":%d,\"sections\":[%s],\"stimuli\":[%s]}".formatted(revision(), sections, stimuli));
    }

    static String section(String id, String title, String points) { return "{\"id\":\"%s\",\"title\":\"%s\",\"points\":%s,\"shuffle\":true}".formatted(id, title, points); }

    static String text(String section, String content) { return "{\"id\":\"%s\",\"sectionId\":\"%s\",\"format\":\"RICH\",\"content\":\"%s\"}".formatted(TEXT, section, content); }

    ResultActions order(String... items) throws Exception {
        return call(put(API + "/drafts/" + draft + "/order"), tutor, "TUTOR", "{\"revision\":" + revision() + ",\"items\":[" + String.join(",", items) + "]}");
    }

    static String at(String question, String section, String stimulus) {
        return "{\"id\":\"%s\",\"sectionId\":\"%s\",\"stimulusId\":%s}".formatted(question, section, stimulus == null ? null : "\"" + stimulus + "\"");
    }

    String assign() throws Exception {
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(UUID.randomUUID(), plan, revision())).andExpect(status().isCreated()), "$.examId");
    }

    @Test
    void sectionsAndSharedTextsGoIntoTheExamAndStayThere() throws Exception {
        use("LAY1");
        String one = add("MULTIPLE_CHOICE", options(5, "E"), "", "");
        String many = add("MULTI_SELECT", options(4, "CA"), "", "");
        layout(section(ONE, "PHẦN I", "5") + "," + section(TWO, "PHẦN II", "15"), text(TWO, "Đoạn **trích**")).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].sectionId", contains(ONE, ONE)));
        String statements = add("TRUE_FALSE", options(4, "A1B0C0D1"), "", ",\"stimulusId\":\"" + TEXT + "\"");
        String essay = add("ESSAY", "{}", ",\"maxPoints\":12", "");
        view(draft).andExpect(jsonPath("$.questions[*].id", contains(one, many, statements, essay))).andExpect(jsonPath("$.questions[1].correct").value("AC"))
                .andExpect(jsonPath("$.questions[2].sectionId").value(TWO)).andExpect(jsonPath("$.draft.layout.stimuli[0].content").value("Đoạn **trích**"));
        String exam = assign();

        layout(section(ONE, "Khác", "20"), "").andExpect(status().isOk()).andExpect(jsonPath("$.questions[*].id", contains(one, many, statements, essay)))
                .andExpect(jsonPath("$.questions[2].stimulusId").value(nullValue())).andExpect(jsonPath("$.questions[3].sectionId").value(ONE));
        assertEquals(List.of("Đoạn **trích**|RICH", "|PLAIN"), jdbc.sql("SELECT passage || '|' || passage_format FROM exam_questions WHERE exam_id = ?::uuid AND position > 2 ORDER BY position")
                .param(exam).query(String.class).list());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exam_questions WHERE exam_id = ?::uuid AND source_question_id IS NULL").param(exam).query(Integer.class).single());

        // 5 points for two questions, 3 for the statements, 12 for the essay: 2.5 + 0 + 1.5 + 12 of 20.
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].options", hasSize(5)));
        call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", """
                {"answers":[{"position":1,"choice":"E","version":0},{"position":2,"choice":"A","version":0},{"position":3,"choice":"A1B0C0D0","version":0},
                {"position":4,"text":"Bài viết","version":0}]}""").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(nullValue()))
                .andExpect(jsonPath("$.attempt.correctCount").value(1)).andExpect(jsonPath("$.attempt.total").value(3)).andExpect(jsonPath("$.items[3].outcome").value("WAITING"));
        String grade = API + "/exams/" + exam + "/questions/4/grade";
        call(put(grade), tutor, "TUTOR", "{\"points\":12.01}").andExpect(status().isBadRequest());
        call(put(grade), tutor, "TUTOR", "{\"points\":12}").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(8.0))
                .andExpect(jsonPath("$.items[*].outcome", contains("RIGHT", "WRONG", "PARTIAL", "RIGHT"))).andExpect(jsonPath("$.items[2].points").value(1.5))
                .andExpect(jsonPath("$.items[2].maxPoints").value(3.0)).andExpect(jsonPath("$.items[2].correct").value(false));

        // The version saved when the exam was given brings back the sections and the text.
        call(post(API + "/drafts/" + draft + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision() + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.layout.sections[*].title", contains("PHẦN I", "PHẦN II"))).andExpect(jsonPath("$.questions[2].stimulusId").value(TEXT))
                .andExpect(jsonPath("$.questions[3].sectionId").value(TWO)).andExpect(jsonPath("$.questions[0].options", hasSize(5)));

        // A new draft from the exam has all of it; a question taken alone brings its text along, once.
        String copy = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromExamId\":\"" + exam + "\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.draft.layout.sections[1].points").value(15.0)).andExpect(jsonPath("$.questions[2].stimulusId").value(TEXT)), "$.draft.id");
        String from = read(view(copy), "$.questions[2].id");
        draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\"}"), "$.draft.id");
        for (String id : List.of(from, statements)) {
            call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"fromQuestionIds\":[\"" + id + "\"]}").andExpect(status().isCreated());
        }
        view(draft).andExpect(jsonPath("$.questions", hasSize(2))).andExpect(jsonPath("$.draft.layout.stimuli", hasSize(1)))
                .andExpect(jsonPath("$.draft.layout.stimuli[0].content").value("Đoạn **trích**")).andExpect(jsonPath("$.questions[1].stimulusId").isNotEmpty());
    }

    @Test
    void aTextNoQuestionUsesStaysInTheDraft() throws Exception {
        use("LAY9");
        add("MULTIPLE_CHOICE", options(4, "A"), "", "");
        layout(section(ONE, "I", "10"), text(ONE, "KIN-NGU-LIEU")).andExpect(status().isOk());
        String exam = assign();
        String seen = body(call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.stimuli", hasSize(0))).andExpect(jsonPath("$.sections[0].title").value("I")));
        assertFalse(seen.contains("KIN-"));
        view(draft).andExpect(jsonPath("$.draft.layout.stimuli", hasSize(1)));
    }

    /** Requests that would all do something for the tutor whose draft it is. */
    @Test
    void nobodyElseChangesTheDraft() throws Exception {
        use("LAY10");
        String q = add("MULTIPLE_CHOICE", options(4, "A"), "", ""), path = API + "/drafts/" + draft;
        int revision = revision();
        Supplier<List<String>> rows = () -> jdbc.sql("SELECT to_jsonb(d)::text FROM exam_drafts d WHERE id = :id UNION ALL SELECT to_jsonb(q)::text FROM draft_questions q WHERE draft_id = :id UNION ALL SELECT to_jsonb(v)::text FROM draft_versions v WHERE draft_id = :id")
                .param("id", UUID.fromString(draft)).query(String.class).list();
        List<String> before = rows.get();
        record Who(UUID id, String role, int status) {}
        for (Who who : List.of(new Who(UUID.randomUUID(), "TUTOR", 404), new Who(learner, "LEARNER", 403), new Who(tutor, "LEARNER", 403), new Who(UUID.randomUUID(), "SUPPORT", 403), new Who(admin, "ADMIN", 403))) {
            for (MockHttpServletRequestBuilder r : List.of(
                    put(path + "/layout").content("{\"revision\":%d,\"sections\":[%s],\"stimuli\":[]}".formatted(revision, section(ONE, "I", "10"))),
                    put(path + "/order").content("{\"revision\":%d,\"questionIds\":[\"%s\"]}".formatted(revision, q)),
                    post(path + "/questions/bulk").content("{\"revision\":%d,\"action\":\"DELETE\",\"ids\":[\"%s\"]}".formatted(revision, q)),
                    patch(path + "/questions/" + q).content("{\"version\":%d,\"type\":\"ESSAY\",\"body\":{}}".formatted(revision)),
                    post(path + "/questions/" + q + "/suggest-to-bank").content("{}"), post(path + "/versions").content("{}"),
                    post(path + "/assign").content("{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}".formatted(UUID.randomUUID(), plan, revision)))) {
                call(r.contentType(MediaType.APPLICATION_JSON), who.id(), who.role(), null).andExpect(status().is(who.status()));
            }
        }
        assertEquals(before, rows.get());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exams WHERE plan_id = ?").param(plan).query(Integer.class).single());
    }

    @Test
    void questionsWithTheSameTextStayTogether() throws Exception {
        use("LAY2");
        String a = add("MULTIPLE_CHOICE", options(4, "A"), "", ""), b = add("MULTIPLE_CHOICE", options(4, "A"), "", ""), c = add("MULTIPLE_CHOICE", options(4, "A"), "", "");
        layout(section(ONE, "I", "5") + "," + section(TWO, "II", "5"), text(ONE, "Đoạn")).andExpect(status().isOk());
        order(at(a, ONE, TEXT), at(b, ONE, null), at(c, ONE, TEXT)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STIMULUS_SPLIT"));
        order(at(a, ONE, TEXT), at(c, TWO, TEXT), at(b, TWO, null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STIMULUS_SPLIT"));
        order(at(a, ONE, null), at(b, UUID.randomUUID().toString(), null), at(c, ONE, null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LAYOUT"));
        order(at(b, ONE, null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ORDER"));
        order(at(c, TWO, TEXT), at(a, TWO, TEXT), at(b, ONE, null)).andExpect(status().isOk()).andExpect(jsonPath("$.questions[*].id", contains(b, c, a)))
                .andExpect(jsonPath("$.draft.layout.stimuli[0].sectionId").value(TWO));
        // A tab from before sections sends ids alone.
        call(put(API + "/drafts/" + draft + "/order"), tutor, "TUTOR", "{\"revision\":%d,\"questionIds\":[\"%s\",\"%s\",\"%s\"]}".formatted(revision(), b, a, c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].id", contains(b, a, c))).andExpect(jsonPath("$.questions[*].sectionId", contains(ONE, TWO, TWO)));
        // A question put between two that share a text goes behind them.
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"position\":3}").andExpect(status().isCreated()).andExpect(jsonPath("$.questions[1].id").value(a))
                .andExpect(jsonPath("$.questions[2].id").value(c));
        layout(section(ONE, "I", "5"), text(TWO, "x")).andExpect(status().isBadRequest());
        layout("", "").andExpect(status().isBadRequest());
    }

    @Test
    void aBodyThatMakesNoSenseIsRefused() throws Exception {
        use("LAY3");
        String id = add("MULTIPLE_CHOICE", options(4, "A"), "", "");
        String path = API + "/drafts/" + draft + "/questions/" + id;
        for (String wrong : List.of(options(11, "A"), options(4, "E"), options(4, "AB"), "{\"options\":[]}", "{\"options\":[{\"id\":\"A\",\"text\":\"x\"},{\"id\":\"A\",\"text\":\"y\"}]}",
                "{\"options\":[{\"id\":\"a\",\"text\":\"x\"}]}")) {
            call(patch(path), tutor, "TUTOR", "{\"version\":%d,\"body\":%s}".formatted(revision(), wrong)).andExpect(status().isBadRequest());
        }
        // Changing the type takes the new body along.
        call(patch(path), tutor, "TUTOR", "{\"version\":%d,\"type\":\"SHORT_ANSWER\",\"body\":{\"options\":[{\"id\":\"A\",\"text\":\"x\"}],\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"3,5\"}]}}"
                .formatted(revision())).andExpect(status().isOk()).andExpect(jsonPath("$.question.type").value("SHORT_ANSWER")).andExpect(jsonPath("$.question.options", hasSize(0)))
                .andExpect(jsonPath("$.question.body.accepted[0].value").value("3,5"));
        call(patch(path), tutor, "TUTOR", "{\"version\":%d,\"options\":[\"1\",\"2\",\"3\",\"4\"]}".formatted(revision())).andExpect(status().isBadRequest());
    }
}
