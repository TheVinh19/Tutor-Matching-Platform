package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** An exam for paper: what the learner's copy must not hold, and that a code on paper is the one on screen. */
class ExportPostgresTest extends TakenExamsPostgresTest {
    private int revision;

    private String draft(String... questions) throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Đề để in\"}"), "$.draft.id");
        for (String q : questions) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"" + topics.get("Đại số") + "\",\"difficulty\":1,\"explanation\":\"KIN-LOI-GIAI\"," + q + "}}")
                    .andExpect(status().isCreated()), "$.draft.revision");
        }
        return draft;
    }

    private static String choice(int i) { return "\"content\":\"Câu gốc %d\",\"options\":[\"đúng\",\"hai\",\"ba\",\"bốn\"],\"correct\":\"A\"".formatted(i); }

    private String assign(String draft, String more) throws Exception {
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d%s}".formatted(UUID.randomUUID(), plan, revision, more))
                .andExpect(status().isCreated()), "$.examId");
    }

    private ResultActions export(String of, String query, UUID who, String role) throws Exception { return call(get(API + of + "/export?" + query), who, role, null); }

    @Test
    void theCopyForLearnersHoldsNoAnswer() throws Exception {
        use("EX1", "Đại số");
        String draft = draft(choice(1),
                "\"type\":\"TRUE_FALSE\",\"content\":\"Xét\",\"body\":{\"options\":[{\"id\":\"A\",\"text\":\"một\"},{\"id\":\"B\",\"text\":\"hai\"}],\"correct\":\"A1B0\"}",
                "\"type\":\"SHORT_ANSWER\",\"content\":\"Thủ đô\",\"body\":{\"accepted\":[{\"kind\":\"TEXT\",\"value\":\"KIN-DAP-AN\"}]}",
                "\"type\":\"ESSAY\",\"maxPoints\":4,\"content\":\"Bài\",\"body\":{\"rubric\":[{\"id\":\"1\",\"name\":\"KIN-TIEU-CHI\",\"points\":4}]}");
        String exam = assign(draft, ",\"shuffleOptions\":false");
        for (String of : List.of("/drafts/" + draft, "/exams/" + exam)) {
            String copy = export(of, "kind=STUDENT", tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Đề để in"))
                    .andExpect(jsonPath("$.questions[*].maxPoints", contains(2.0, 2.0, 2.0, 4.0))).andExpect(jsonPath("$.questions[*].position", contains(1, 2, 3, 4)))
                    .andExpect(jsonPath("$.questions[0].options", contains("đúng", "hai", "ba", "bốn"))).andReturn().getResponse().getContentAsString();
            for (String secret : List.of("KIN-", "\"key\"", "correct", "accepted", "explanation", "rubric", "A1B0")) assertFalse(copy.contains(secret), of + " " + secret);
            export(of, "kind=KEY", tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].key.correct").value("A")).andExpect(jsonPath("$.questions[1].key.correct").value("A1B0"))
                    .andExpect(jsonPath("$.questions[2].key.accepted[0].value").value("KIN-DAP-AN")).andExpect(jsonPath("$.questions[3].key.rubric[0].name").value("KIN-TIEU-CHI"))
                    .andExpect(jsonPath("$.questions[0].key.explanation").value("KIN-LOI-GIAI"));
            export(of, "kind=STUDENT", UUID.randomUUID(), "TUTOR").andExpect(status().isNotFound());
            export(of, "kind=KEY", learner, "LEARNER").andExpect(status().isForbidden());
            export(of, "kind=ALL", tutor, "TUTOR").andExpect(status().isBadRequest());
        }
    }

    @Test
    void aCodeOnPaperIsTheOneOnScreen() throws Exception {
        use("EX2", "Đại số");
        String exam = assign(draft(IntStream.range(0, 8).mapToObj(ExportPostgresTest::choice).toArray(String[]::new)), ",\"shuffleOptions\":true,\"variants\":2");
        ResultActions attempt = call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        String code = read(attempt, "$.variantCode");
        ResultActions paper = export("/exams/" + exam, "kind=KEY&code=" + code, tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.codes", contains("101", "102")));
        assertEquals(this.<List<String>>read(attempt, "$.items[*].content"), this.<List<String>>read(paper, "$.questions[*].content"));
        assertEquals(this.<List<List<String>>>read(attempt, "$.items[*].options"), this.<List<List<String>>>read(paper, "$.questions[*].options"));
        for (int i = 0; i < 8; i++) {
            List<String> options = read(paper, "$.questions[" + i + "].options");
            assertEquals("đúng", options.get(this.<String>read(paper, "$.questions[" + i + "].key.correct").charAt(0) - 'A'));
        }
        // Without a code the exam is in the order the tutor wrote it.
        export("/exams/" + exam, "kind=STUDENT", tutor, "TUTOR").andExpect(jsonPath("$.code").doesNotExist()).andExpect(jsonPath("$.questions[0].content").value("Câu gốc 0")).andExpect(jsonPath("$.questions", hasSize(8)));
        export("/exams/" + exam, "kind=STUDENT&code=105", tutor, "TUTOR").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_NOT_FOUND"));
    }
}
