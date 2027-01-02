package vn.giasu.ai.control;

import static vn.giasu.ai.control.MockQuestions.MARK;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Remarks and explanations of the mock provider, put together from the numbers and the question it was sent. */
final class MockReport {
    private static final double STRONG = 70;

    private MockReport() {}

    static String write(JsonNode data) {
        List<Map<String, Object>> strengths = new ArrayList<>(), weaknesses = new ArrayList<>();
        for (JsonNode t : data.path("topics")) {
            String trend = t.path("trend").stringValue();
            JsonNode last = t.path("results").path(t.path("results").size() - 1);
            if (trend.equals("NOT_ENOUGH_DATA") || last.isNull()) continue;
            boolean strong = !trend.equals("DECLINED") && last.path("percent").doubleValue() >= STRONG;
            String change = switch (trend) { case "IMPROVED" -> ", tiến bộ so với bài đầu"; case "DECLINED" -> ", giảm so với bài đầu"; default -> ""; };
            List<String> evidence = new ArrayList<>(List.of(t.path("code").stringValue()));
            data.path("wrongQuestions").valueStream().filter(q -> !strong && q.path("topic").equals(t.path("code"))).limit(3).forEach(q -> evidence.add(q.path("code").stringValue()));
            (strong ? strengths : weaknesses).add(Map.of("topic", t.path("code").stringValue(), "evidence", evidence, "text", MARK + t.path("name").stringValue() + ": "
                    + (last.path("correct").isNumber() ? "đúng " + last.path("correct").intValue() + "/" + last.path("total").intValue() + " câu" : "đạt " + last.path("percent").doubleValue() + "% điểm")
                    + " ở bài gần nhất" + change + "."));
        }
        List<String> advice = weaknesses.isEmpty() ? List.of(MARK + "Giữ nhịp ôn hiện tại và thử bài khó hơn.") : List.of(MARK + "Ôn lại các chủ đề cần cải thiện rồi làm một bài ngắn.");
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "strengths", strengths, "weaknesses", weaknesses, "advice", advice,
                "summary", MARK + "Học sinh có " + strengths.size() + " chủ đề làm tốt và " + weaknesses.size() + " chủ đề cần ôn thêm."));
    }

    /** It cannot tell what the learner did, so it only repeats a line of the work and says what is usual. */
    static String analyse(JsonNode data) {
        JsonNode q = data.path("question");
        String working = data.path("working").asString("");
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE",
                "observed", working.isBlank() ? List.of() : List.of(MARK + "Bạn viết: " + working.lines().filter(l -> !l.isBlank()).findFirst().orElse("")),
                "possible", List.of(MARK + "Bạn nhầm một bước biến đổi hoặc đọc sót điều kiện của đề."), "ask", working.isBlank() ? "Bạn viết lại các bước đã làm nhé." : "",
                "steps", List.of(MARK + "Đọc kỹ đề và ghi lại dữ kiện.", "Đáp án đúng là " + q.path("correct").asString("") + "."), "review", List.of(MARK + "Xem lại lý thuyết của chủ đề này.")));
    }

    static String explain(JsonNode data, String message) {
        JsonNode q = data.path("question");
        String right = q.path("options").path(q.path("correct").asInt(0)).asString("");
        String text = message.isEmpty() ? "Đáp án đúng là " + right + ". " + q.path("explanation").asString("") : "Về câu bạn hỏi: xem lại lời giải. " + q.path("explanation").asString("");
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "text", MARK + text));
    }
}
