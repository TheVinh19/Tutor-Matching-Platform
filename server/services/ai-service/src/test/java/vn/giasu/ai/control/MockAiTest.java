package vn.giasu.ai.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;

class MockAiTest {
    static final JsonMapper JSON = JsonMapper.shared();
    final MockAi mock = new MockAi();

    static Prompt chat(String text) { return new Prompt(AiStep.CHAT, null, text, null, null); }

    static Prompt generate(String subject, String topic, int difficulty, int count, String message, String... avoid) {
        JsonNode data = JSON.valueToTree(Map.of("subject", subject, "topics", List.of(Map.of("code", "t1", "name", topic)),
                "questions", List.of(Map.of("topic", "t1", "difficulty", difficulty, "count", count)), "avoid", avoid));
        return new Prompt(AiStep.QUESTION_GENERATE, "luật", data + "\n<<<" + message + ">>>", Map.of(), data);
    }

    static JsonNode questions(Reply r) { return JSON.readTree(r.text()).path("questions"); }

    @Test
    void answersChatFromItsSource() {
        JsonNode data = JSON.valueToTree(Map.of("sources", List.of(Map.of("ref", "s1", "title", "Tiêu đề", "text", "Dòng 1"), Map.of("ref", "s2", "title", "", "text", "x"))));
        Reply r = mock.reply(new Prompt(AiStep.CHAT, "luật", data + "\n\n<<<gì?>>>", Map.of(), data));
        assertEquals("Dòng 1", JSON.readTree(r.text()).path("answer").asString());
        assertEquals("s1", JSON.readTree(r.text()).path("sources").path(0).asString());
        assertEquals(Stop.DONE, r.stop());
        assertTrue(r.tokensIn() > 0 && r.tokensOut() > 0);
        assertEquals(MockAi.REPLY, mock.reply(chat("hi")).text());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            TOAN | Căn bậc hai
            TOAN | Hệ phương trình bậc nhất hai ẩn
            TOAN | Phương trình bậc hai
            TOAN | Hệ thức lượng và đường tròn
            TOAN | Hàm số bậc nhất
            TOAN | Tam giác và tứ giác
            TOAN | Thống kê và xác suất
            TOAN | Phân số và số thập phân
            TOAN | Đo lường
            TOAN | Lượng giác
            TOAN | Đạo hàm và ứng dụng
            TOAN | Nguyên hàm và tích phân
            TOAN | Hình học không gian
            TOAN | Mũ và lôgarit
            TOAN | Chủ đề lạ
            ANH  | Ngữ pháp
            SU   | Kháng chiến chống Pháp
            """)
    void writesTheQuestionsAskedForWithFourDifferentOptions(String subject, String topic) {
        for (int difficulty = 1; difficulty <= 3; difficulty++) {
            JsonNode all = questions(mock.reply(generate(subject, topic, difficulty, 10, "đề ôn tập")));
            assertEquals(10, all.size());
            for (JsonNode q : all) {
                assertTrue(q.path("content").stringValue().startsWith("[Mock] "), q.toString());
                assertEquals(4, q.path("options").valueStream().map(JsonNode::stringValue).distinct().count(), q.toString());
                assertTrue(q.path("correct").intValue() >= 0 && q.path("correct").intValue() <= 3, q.toString());
                assertTrue(q.path("explanation").stringValue().length() > 5, q.toString());
                assertEquals("t1", q.path("topic").stringValue());
                assertEquals(difficulty, q.path("difficulty").intValue());
            }
            assertTrue(all.valueStream().map(q -> q.path("content").stringValue()).distinct().count() >= 8, "too many repeated questions: " + topic);
        }
    }

    @Test
    void doesNotRepeatWhatItIsToldToAvoid() {
        for (int i = 0; i < 20; i++) { // 24 different questions on this topic, so repeating is likely
            String[] first = questions(mock.reply(generate("TOAN", "Lượng giác", 1, 6, ""))).valueStream().map(q -> q.path("content").stringValue()).toArray(String[]::new);
            JsonNode more = questions(mock.reply(generate("TOAN", "Lượng giác", 1, 5, "", first)));
            assertTrue(more.valueStream().noneMatch(q -> List.of(first).contains(q.path("content").stringValue())), more.toString());
        }
    }

    @Test
    void theRightAnswerIsNotAlwaysInTheSamePlace() {
        assertTrue(questions(mock.reply(generate("TOAN", "Căn bậc hai", 1, 40, ""))).valueStream().map(q -> q.path("correct").intValue()).distinct().count() > 2);
    }

    @Test
    void aWordInTheMessageShowsHowAFailureLooks() {
        assertEquals(9, questions(mock.reply(generate("TOAN", "Căn bậc hai", 1, 10, "#mock-thieu-cau"))).size());
        assertThrows(RuntimeException.class, () -> JSON.readTree(mock.reply(generate("TOAN", "Căn bậc hai", 1, 10, "#mock-sai-dinh-dang")).text()));
        assertThrows(IllegalStateException.class, () -> mock.reply(generate("TOAN", "Căn bậc hai", 1, 10, "#mock-qua-gio")));
        JsonNode refused = JSON.readTree(mock.reply(generate("TOAN", "Căn bậc hai", 1, 10, "#mock-ngoai-pham-vi")).text());
        assertEquals("OUT_OF_SCOPE", refused.path("refusal").stringValue());
        assertEquals(0, refused.path("questions").size());
    }
}
