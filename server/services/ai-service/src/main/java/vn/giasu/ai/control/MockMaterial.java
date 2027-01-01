package vn.giasu.ai.control;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sample teaching material: it has the shape that was asked for and says that it is a sample. */
final class MockMaterial {
    private static final String MARK = MockQuestions.MARK;

    private MockMaterial() {}

    /** incomplete: without one of the things asked for. */
    static String write(JsonNode data, boolean incomplete) {
        String topic = data.path("topic").asString("").isBlank() ? "tài liệu đã chọn" : data.path("topic").stringValue();
        String source = data.path("source").asString("");
        Map<String, Object> answer = switch (data.path("kind").asString("")) {
            case "THEORY" -> Map.of("parts", List.of(Map.of("name", "Khái niệm", "content", MARK + "Khái niệm chính của " + topic + "."),
                    Map.of("name", "Công thức cần nhớ", "content", MARK + "Ví dụ cách viết công thức: $(a + b)^2 = a^2 + 2ab + b^2$.")),
                    "examples", incomplete ? "" : MARK + "Tính $(x + 1)^2$. Lời giải: $x^2 + 2x + 1$.");
            case "LESSON" -> lesson(topic, data.path("minutes").intValue(), incomplete);
            case "EXERCISES" -> Map.of("questions", questions(data, topic, incomplete));
            case "SUMMARY" -> Map.of("text", incomplete ? "" : MARK + "Tóm tắt: " + cut(source));
            default -> Map.of("text", incomplete ? "" : MARK + "Bản viết lại: " + cut(source));
        };
        Map<String, Object> all = new java.util.HashMap<>(answer);
        all.put("refusal", "NONE");
        return JsonMapper.shared().writeValueAsString(all);
    }

    private static Map<String, Object> lesson(String topic, int minutes, boolean incomplete) {
        int start = Math.max(1, minutes / 6), end = Math.max(1, minutes / 6);
        return Map.of("goals", List.of("Hiểu " + topic, "Làm được bài cơ bản"), "preparation", MARK + "Phiếu bài tập, máy tính.",
                "parts", List.of(activity("Ôn bài cũ", start), activity("Học " + topic, minutes - start - end), activity("Luyện tập và dặn dò", end)),
                "examples", MARK + "Giải phương trình $2x + 3 = 7$.", "practice", MARK + "Giải phương trình $3x - 1 = 8$.",
                "answers", incomplete ? "" : MARK + "Ví dụ: $x = 2$. Luyện tập: $x = 3$.");
    }

    private static Map<String, Object> activity(String name, int minutes) {
        return Map.of("name", name.length() > 200 ? name.substring(0, 200) : name, "minutes", minutes, "content", MARK + "Nội dung cho học sinh.", "method", MARK + "Hỏi đáp, rồi cho học sinh tự làm.");
    }

    private static List<Map<String, Object>> questions(JsonNode data, String topic, boolean incomplete) {
        List<Map<String, Object>> all = new ArrayList<>();
        String form = data.path("form").asString("OPEN");
        int[] counts = {data.path("easy").intValue(), data.path("medium").intValue(), data.path("hard").intValue()};
        for (int d = 1; d <= 3; d++) {
            for (int i = 0; i < counts[d - 1]; i++) {
                int a = all.size() + 2, b = a * d + 1;
                boolean choice = form.equals("MULTIPLE_CHOICE") || form.equals("MIXED") && all.size() % 2 == 0;
                all.add(Map.of("type", choice ? "MULTIPLE_CHOICE" : "OPEN", "content", MARK + "Câu về " + topic + ": tính $" + a + " \\times " + b + "$.",
                        "options", choice ? List.of("$" + (a * b + 1) + "$", "$" + a * b + "$", "$" + (a + b) + "$", "$" + (a * b + a + b) + "$") : List.of(),
                        "correct", choice ? 1 : -1, "explanation", "$" + a + " \\times " + b + " = " + a * b + "$.", "difficulty", d));
            }
        }
        if (incomplete) all.removeLast();
        return all;
    }

    /** Ends before a formula that the cut would tear apart. */
    private static String cut(String text) {
        String s = text.length() > 600 ? text.substring(0, 600) : text;
        return s.chars().filter(c -> c == '$').count() % 2 == 0 ? s : s.substring(0, s.lastIndexOf('$')) + "…";
    }
}
