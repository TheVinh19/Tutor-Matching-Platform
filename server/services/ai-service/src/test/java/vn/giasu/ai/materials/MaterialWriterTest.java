package vn.giasu.ai.materials;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.ai.AiPostgresTest;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.MockAi;

/** TL-04: a draft has everything that was asked for, or the tutor gets the use back; and nothing of it reaches the log. */
class MaterialWriterTest extends AiPostgresTest {
    @Autowired MockAi mock;
    final UUID tutor = UUID.randomUUID();
    final List<Prompt> seen = new ArrayList<>();

    void provider(Function<Prompt, Reply> answers) {
        doAnswer(i -> {
            seen.add(i.getArgument(0));
            return answers.apply(i.getArgument(0));
        }).when(model).complete(any(), any());
    }

    ResultActions write(String kind, String more) throws Exception {
        return call(post("/api/v1/ai/internal/materials/write"), UUID.randomUUID(), "SERVICE", """
                {"operationId":"%s","userId":"%s","role":"TUTOR","kind":"%s","subject":"TOAN","level":"THCS"%s}""".formatted(UUID.randomUUID(), tutor, kind, more));
    }

    static String lesson(String content, int... minutes) {
        List<String> parts = new ArrayList<>();
        for (int m : minutes) parts.add("{\"name\":\"Phần\",\"minutes\":" + m + ",\"content\":\"" + content + "\",\"method\":\"Hỏi đáp\"}");
        return "{\"refusal\":\"NONE\",\"goals\":[\"Hiểu bài\"],\"preparation\":\"Phiếu\",\"parts\":[" + String.join(",", parts) + "],\"examples\":\"Ví dụ\",\"practice\":\"Luyện\",\"answers\":\"Đáp án\"}";
    }

    @Test
    void theMockWritesEveryKind() throws Exception {
        provider(mock::reply);
        write("THEORY", ",\"topic\":\"Hằng đẳng thức\"").andExpect(status().isOk()).andExpect(jsonPath("$.parts", hasSize(2))).andExpect(jsonPath("$.examples").isNotEmpty())
                .andExpect(jsonPath("$.simulated").value(true));
        for (int minutes : new int[]{15, 90, 120}) {
            List<Integer> parts = read(write("LESSON", ",\"topic\":\"Hàm số\",\"minutes\":" + minutes).andExpect(status().isOk()), "$.parts[*].minutes");
            assertEquals(minutes, parts.stream().mapToInt(x -> x).sum());
        }
        write("EXERCISES", ",\"topic\":\"Phép nhân\",\"form\":\"MIXED\",\"easy\":2,\"medium\":1,\"hard\":1").andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(4)))
                .andExpect(jsonPath("$.questions[0].correct").value("B")).andExpect(jsonPath("$.questions[1].type").value("OPEN")).andExpect(jsonPath("$.questions[1].options", hasSize(0)))
                .andExpect(jsonPath("$.questions[?(@.difficulty == 1)]", hasSize(2)));
        write("SUMMARY", ",\"source\":\"Nội dung dài\"").andExpect(status().isOk()).andExpect(jsonPath("$.text").value(containsString("Nội dung dài")));
        write("REWRITE", ",\"source\":\"Bài cũ\",\"extra\":\"Dễ hơn\"").andExpect(status().isOk()).andExpect(jsonPath("$.text").value(containsString("Bài cũ")));
    }

    @Test
    void whatIsMissingInTheRequestIsSaidBeforeAUseIsTaken() throws Exception {
        provider(mock::reply);
        for (String[] r : new String[][]{{"SUMMARY", ""}, {"REWRITE", ",\"source\":\" \""}, {"THEORY", ""}, {"LESSON", ",\"topic\":\"Hàm số\""}, {"EXERCISES", ",\"topic\":\"Hàm số\",\"form\":\"OPEN\""},
                {"EXERCISES", ",\"topic\":\"Hàm số\",\"form\":\"OPEN\",\"easy\":20,\"hard\":1"}, {"EXERCISES", ",\"topic\":\"Hàm số\",\"form\":\"MIXED\",\"easy\":1"}}) {
            write(r[0], r[1]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MATERIAL_INVALID"));
        }
        assertTrue(seen.isEmpty());
    }

    @Test
    void anAnswerThatMissesSomethingCostsNoUse() throws Exception {
        int before = used("MATERIAL");
        for (String bad : List.of(lesson("Giải $x = 2", 60), lesson("Nội dung", 40), lesson("Nội dung", 67), lesson("", 60), lesson("Nội dung", 60).replace("Đáp án", ""), "{\"refusal\":\"NONE\"}", "{\"parts\":")) {
            provider(p -> reply(bad));
            write("LESSON", ",\"topic\":\"Hàm số\",\"minutes\":60").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT"));
        }
        provider(mock::reply);
        write("EXERCISES", ",\"topic\":\"Hàm số\",\"form\":\"OPEN\",\"easy\":3,\"extra\":\"#mock-thieu-cau\"").andExpect(status().isServiceUnavailable());
        String open = "{\"type\":\"OPEN\",\"content\":\"Câu\",\"options\":[],\"correct\":-1,\"explanation\":\"Giải\",\"difficulty\":1}";
        provider(p -> reply("{\"refusal\":\"NONE\",\"questions\":[" + open + "," + open + "]}"));
        write("EXERCISES", ",\"topic\":\"Hàm số\",\"form\":\"MIXED\",\"easy\":2").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT"));
        assertEquals(before, used("MATERIAL"));
        provider(p -> reply(lesson("Nội dung", 30, 36))); // ten percent is close enough
        write("LESSON", ",\"topic\":\"Hàm số\",\"minutes\":60").andExpect(status().isOk());
        assertEquals(before + 1, used("MATERIAL"));
    }

    @Test
    void theLogHasNumbersOnly() throws Exception {
        String mark = "DAUVET" + UUID.randomUUID().toString().substring(0, 8);
        provider(mock::reply);
        write("SUMMARY", ",\"source\":\"" + mark + " gọi 0912345678\",\"extra\":\"" + mark + "\"").andExpect(status().isOk());
        assertTrue(seen.getLast().user().contains(mark));
        assertFalse(seen.getLast().user().contains("0912345678"));
        provider(p -> reply("{\"refusal\": \"" + mark + "\", " + mark));
        write("SUMMARY", ",\"source\":\"" + mark + "\"").andExpect(status().isServiceUnavailable());
        provider(p -> { throw new IllegalStateException("400 Bad Request: " + mark); });
        write("SUMMARY", ",\"source\":\"" + mark + "\"").andExpect(status().isServiceUnavailable());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM ai_logs l WHERE l::text LIKE ?").param("%" + mark + "%").query(Integer.class).single());
        assertEquals(4, jdbc.sql("SELECT count(*) FROM ai_logs WHERE user_id = ? AND feature = 'MATERIAL' AND prompt_masked = '' AND response IS NULL").param(tutor).query(Integer.class).single());
        admin(get("/api/v1/ai/admin/logs?feature=MATERIAL&size=50"), null).andExpect(status().isOk()).andExpect(jsonPath("$.items").isNotEmpty())
                .andExpect(r -> assertFalse(r.getResponse().getContentAsString().contains(mark)));
    }

    @Test
    void onlyTheServiceMayAsk() throws Exception {
        call(post("/api/v1/ai/internal/materials/write"), tutor, "TUTOR", "{}").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(not("x")));
    }
}
