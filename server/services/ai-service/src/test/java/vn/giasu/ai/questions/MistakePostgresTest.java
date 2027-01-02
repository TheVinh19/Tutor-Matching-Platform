package vn.giasu.ai.questions;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import vn.giasu.ai.AiPostgresTest;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.control.MockAi;

/** What AI says about one mistake, and the five questions like it. */
class MistakePostgresTest extends AiPostgresTest {
    private static final String ITEM = "{\"type\":\"MULTIPLE_CHOICE\",\"content\":\"Rút gọn $\\\\sqrt{48}$\",\"options\":[\"$4\\\\sqrt{3}$\",\"$3\\\\sqrt{4}$\",\"$16\\\\sqrt{3}$\",\"$48$\"],\"correct\":\"$4\\\\sqrt{3}$\",\"explanation\":\"$48 = 16 \\\\cdot 3$\"}";
    private final AtomicInteger number = new AtomicInteger();
    private final List<Prompt> seen = Collections.synchronizedList(new ArrayList<>());
    private final UUID learner = UUID.randomUUID();
    @Autowired MockAi mock;

    private void provider(Function<Prompt, Reply> answers) {
        doAnswer(i -> {
            seen.add(i.getArgument(0));
            return answers.apply(i.getArgument(0));
        }).when(model).complete(any(), any());
    }

    private List<AiStep> steps() { return seen.stream().map(Prompt::step).toList(); }

    private ResultActions analyse(String more) throws Exception {
        return call(post("/api/v1/ai/internal/mistakes/analyse"), UUID.randomUUID(), "SERVICE", """
                {"operationId":"%s","userId":"%s","role":"LEARNER","subject":"TOAN","level":"THCS","grade":9,"question":%s,"answer":"$3\\\\sqrt{4}$"%s}""".formatted(UUID.randomUUID(), learner, ITEM, more));
    }

    private ResultActions similar(String subject, String topic, String avoid) throws Exception {
        return call(post("/api/v1/ai/internal/mistakes/similar"), UUID.randomUUID(), "SERVICE", """
                {"operationId":"%s","userId":"%s","role":"LEARNER","subject":"%s","level":"THCS","grade":9,"topic":"%s","question":%s,"difficulty":[1,1,2,2,3],"avoid":[%s]}"""
                .formatted(UUID.randomUUID(), learner, subject, topic, ITEM, avoid));
    }

    // ---- What went wrong ----

    /** Without the learner's own work nobody can say what they did, whatever the model claims. */
    @Test
    void withoutTheWorkNothingIsClaimed() throws Exception {
        provider(p -> reply("{\"refusal\":\"NONE\",\"observed\":[\"Bạn đã lấy căn của 4\"],\"possible\":[\"Nhầm vị trí hai thừa số\"],\"ask\":\"\",\"steps\":[\"Tách 48\"],\"review\":[\"Căn bậc hai\"]}"));
        analyse("").andExpect(status().isOk()).andExpect(jsonPath("$.observed", hasSize(0))).andExpect(jsonPath("$.possible", contains("Bạn đã lấy căn của 4", "Nhầm vị trí hai thừa số")))
                .andExpect(jsonPath("$.ask").isNotEmpty()).andExpect(jsonPath("$.steps", contains("Tách 48"))).andExpect(jsonPath("$.review", contains("Căn bậc hai")));
        analyse(",\"working\":\"48 = 4 . 12 nên bằng 3 căn 4\"").andExpect(jsonPath("$.observed", contains("Bạn đã lấy căn của 4"))).andExpect(jsonPath("$.possible", hasSize(1)));
        assertTrue(seen.getLast().user().contains("48 = 4 . 12"));
        assertEquals(List.of(AiStep.MISTAKE_ANALYSE, AiStep.MISTAKE_ANALYSE), steps());
        assertEquals(2, used("EXPLAIN"));
    }

    /** What a learner writes may hold names the masking does not know. */
    @Test
    void theLogHoldsNumbersOnly() throws Exception {
        provider(mock::reply);
        analyse(",\"working\":\"Bạn Khuê chỉ em\",\"message\":\"Sai ở đâu?\"").andExpect(status().isOk()).andExpect(jsonPath("$.simulated").value(true));
        similar("TOAN", "Căn bậc hai", "").andExpect(status().isOk());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM ai_logs WHERE prompt_masked <> '' OR response IS NOT NULL").query(Integer.class).single());
        assertTrue(jdbc.sql("SELECT count(*) FROM ai_logs WHERE tokens_in > 0").query(Integer.class).single() >= 3);
        assertFalse(seen.getFirst().user().contains(learner.toString()));
    }

    @Test
    void aBrokenAnalysisIsAskedForOnceMoreAndThenGivenBack() throws Exception {
        provider(p -> reply("{\"refusal\":\"NONE\",\"observed\":["));
        analyse("").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT"));
        assertEquals(2, seen.size());
        assertEquals(0, used("EXPLAIN"));
        provider(p -> reply("{\"refusal\":\"OUT_OF_SCOPE\"}"));
        analyse(",\"message\":\"Kể chuyện cười\"").andExpect(status().isUnprocessableContent());
        assertEquals(0, used("EXPLAIN"));
    }

    // ---- Questions like it ----

    private String written(Prompt p, int correct) {
        List<String> all = new ArrayList<>();
        for (JsonNode c : p.data().path("questions")) {
            for (int i = 0; i < c.path("count").intValue(); i++) {
                all.add("{\"content\":\"Câu " + number.incrementAndGet() + "\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":" + correct + ",\"explanation\":\"Vì vậy\",\"topic\":\"t1\",\"difficulty\":" + c.path("difficulty").intValue() + "}");
            }
        }
        return "{\"refusal\":\"NONE\",\"questions\":[" + String.join(",", all) + "]}";
    }

    private static String solved(Prompt p, int correct) {
        return "{\"refusal\":\"NONE\",\"answers\":[" + String.join(",", p.data().path("questions").valueStream().map(q -> "{\"ref\":" + q.path("ref") + ",\"correct\":" + correct + "}").toList()) + "]}";
    }

    @Test
    void fiveAreWrittenAndSolvedInOneGo() throws Exception {
        provider(p -> reply(p.step() == AiStep.QUESTION_SOLVE ? solved(p, 2) : written(p, 2)));
        similar("TOAN", "Căn bậc hai", "\"Câu đã luyện\"").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5))).andExpect(jsonPath("$.missing").value(0))
                .andExpect(jsonPath("$.items[*].difficulty", contains(1, 1, 2, 2, 3))).andExpect(jsonPath("$.items[0].correct").value("C"));
        assertEquals(List.of(AiStep.SIMILAR_WRITE, AiStep.QUESTION_SOLVE), steps());
        assertTrue(seen.getFirst().user().contains("sqrt{48}") && seen.getFirst().user().contains("Câu đã luyện"));
        assertEquals(1, used("PRACTICE"));
    }

    /** A question whose answer does not hold is asked for once more, never a third time. */
    @Test
    void whatCannotBeSolvedIsLeftOut() throws Exception {
        provider(p -> reply(p.step() == AiStep.QUESTION_SOLVE ? solved(p, 1).replaceFirst("\"correct\":1", "\"correct\":2") : written(p, 2)));
        similar("TOAN", "Căn bậc hai", "").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.missing").value(3));
        assertEquals(4, seen.size());
        assertEquals(1, used("PRACTICE"));
        seen.clear();
        provider(p -> reply(p.step() == AiStep.QUESTION_SOLVE ? solved(p, -1) : written(p, 2)));
        similar("TOAN", "Căn bậc hai", "").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.missing").value(5));
        assertEquals(1, used("PRACTICE")); // nothing of use: it goes back
    }

    @Test
    void whenAiCannotBeReachedItSaysSo() throws Exception {
        provider(p -> { throw new IllegalStateException("down"); });
        similar("TOAN", "Căn bậc hai", "").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        assertEquals(0, used("PRACTICE"));
    }

    /** The mock writes what it has a pattern for and nothing else: no sums for a lesson in literature. */
    @Test
    void theMockStaysWithTheSubject() throws Exception {
        provider(mock::reply);
        similar("TOAN", "Căn bậc hai", "").andExpect(jsonPath("$.items", hasSize(5))).andExpect(jsonPath("$.items[0].content").value(containsString("sqrt")));
        similar("ANH", "Thì hiện tại đơn", "").andExpect(jsonPath("$.items", hasSize(5))).andExpect(jsonPath("$.items[0].content").value(containsString("______"))).andExpect(jsonPath("$.items[0].content").value(not(containsString("cửa hàng"))));
        similar("VAN", "Đọc hiểu", "").andExpect(status().isOk()).andExpect(jsonPath("$.missing").value(5));
        similar("TOAN", "Chủ đề không có mẫu", "").andExpect(status().isOk()).andExpect(jsonPath("$.missing").value(5));
    }

    @Test
    void onlyServicesMayAskAndOnlyWithinTheLimits() throws Exception {
        for (String path : List.of("analyse", "similar")) call(post("/api/v1/ai/internal/mistakes/" + path), learner, "LEARNER", "{}").andExpect(status().isForbidden());
        similar("TOAN", "Căn", "\"" + "a".repeat(501) + "\"").andExpect(status().isBadRequest());
        analyse(",\"working\":\"" + "a".repeat(4001) + "\"").andExpect(status().isBadRequest());
    }
}
